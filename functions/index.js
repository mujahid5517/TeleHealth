'use strict';

/**
 * TeleHealth Cloud Functions.
 *
 * All server-side writes use the Admin SDK, so they intentionally bypass the
 * client security rules. Sensitive operations (meeting room generation, doctor
 * verification) live here instead of in the app. No secrets are stored in code:
 * configuration is read from environment variables at runtime.
 */

const crypto = require('crypto');
const admin = require('firebase-admin');
const functions = require('firebase-functions');

// Initialize the Admin SDK exactly once, including during local emulation.
if (admin.apps.length === 0) {
  admin.initializeApp();
}

// Deploy-time configuration. firebase.json may override this per function.
const REGION = process.env.FUNCTIONS_REGION || 'us-central1';
functions.setGlobalOptions({ region: REGION });

const COLLECTIONS = Object.freeze({
  users: 'users',
  doctors: 'doctors',
  availability: 'availability',
  appointments: 'appointments',
  conversations: 'conversations',
  messages: 'messages',
  notifications: 'notifications',
  fcmTokens: 'fcm_tokens',
  emergencyAlerts: 'emergency_alerts'
});

const ALLOWED_ERROR_CODES = new Set([
  'cancelled', 'unknown', 'invalid-argument', 'deadline-exceeded', 'not-found',
  'already-exists', 'permission-denied', 'resource-exhausted', 'failed-precondition',
  'aborted', 'out-of-range', 'unimplemented', 'internal', 'unavailable', 'data-loss',
  'unauthenticated'
]);

const ID_PATTERN = /^[A-Za-z0-9_-]{1,128}$/;
const CANCELLED_ERROR_CODES = new Set([
  'messaging/invalid-registration-token',
  'messaging/registration-token-not-registered'
]);

function db() {
  return admin.firestore();
}

function now() {
  // Models.kt stores epoch milliseconds, not Firestore Timestamps.
  return Date.now();
}

function sanitizeText(value, maxLength, fallback) {
  if (typeof value !== 'string') return fallback;
  const cleaned = value
    .replace(/[\u0000-\u001f\u007f]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, maxLength);
  return cleaned || fallback;
}

function safeUrl(value) {
  if (typeof value !== 'string') return '';
  // Only absolute HTTPS links are forwarded to devices.
  return /^https:\/\//i.test(value) ? value.slice(0, 512) : '';
}

function validateId(value, label) {
  if (typeof value !== 'string' || !ID_PATTERN.test(value)) {
    throw new functions.https.HttpsError('invalid-argument', `Invalid ${label}.`);
  }
  return value;
}

function toHttpsError(error, fallbackCode, fallbackMessage) {
  if (error instanceof functions.https.HttpsError) return error;
  const code = error && ALLOWED_ERROR_CODES.has(error.code) ? error.code : fallbackCode;
  // Do not echo backend error messages: they can contain user data.
  return new functions.https.HttpsError(code, fallbackMessage);
}

async function requireAdmin(uid) {
  const snapshot = await db().collection(COLLECTIONS.users).doc(uid).get();
  if (!snapshot.exists || snapshot.data().role !== 'admin') {
    throw new functions.https.HttpsError('permission-denied', 'Administrator access required.');
  }
}

function isDoctorRole(role) {
  // Mirrors Config.isDoctorRole() in the Android app.
  return role === 'doctor' || role === 'admin';
}

async function writeNotification(userId, fields) {
  const ref = db()
    .collection(COLLECTIONS.users)
    .doc(userId)
    .collection(COLLECTIONS.notifications)
    .doc();
  await ref.set({
    id: ref.id,
    userId: userId,
    type: fields.type,
    title: sanitizeText(fields.title, 200, 'TeleHealth'),
    body: sanitizeText(fields.body, 1000, 'You have a new update.'),
    route: fields.route || '',
    referenceId: fields.referenceId || '',
    read: false,
    createdAt: now()
  });
  return ref.id;
}

async function tokensFor(userId) {
  const snapshot = await db()
    .collection(COLLECTIONS.users)
    .doc(userId)
    .collection(COLLECTIONS.fcmTokens)
    .get();
  return snapshot.docs
    .map((doc) => doc.id)
    .filter((token) => typeof token === 'string' && token.length > 0)
    .slice(0, 500); // FCM multicast limit.
}

/**
 * Sends a data + notification message. FcmService reads `type`, `route`,
 * `title` and `body` from the data payload even when the app is in foreground.
 */
async function sendPush(userId, payload) {
  const tokens = await tokensFor(userId);
  if (tokens.length === 0) return;

  const data = {
    type: payload.type || 'updates',
    title: sanitizeText(payload.title, 200, 'TeleHealth'),
    body: sanitizeText(payload.body, 1000, 'You have a new update.'),
    route: payload.route || '',
    referenceId: payload.referenceId || ''
  };
  if (payload.locationUrl) data.locationUrl = payload.locationUrl;
  if (payload.conversationId) data.conversationId = payload.conversationId;
  if (payload.unreadCount !== undefined) data.unreadCount = String(payload.unreadCount);

  try {
    const result = await admin.messaging().sendEachForMulticast({
      tokens: tokens,
      notification: { title: data.title, body: data.body },
      data: data
    });
    const staleTokens = [];
    result.responses.forEach((response, index) => {
      if (!response.success && response.error &&
          CANCELLED_ERROR_CODES.has(response.error.code)) {
        staleTokens.push(tokens[index]);
      }
    });
    await Promise.all(staleTokens.map((token) => db()
      .collection(COLLECTIONS.users)
      .doc(userId)
      .collection(COLLECTIONS.fcmTokens)
      .doc(token)
      .delete()
      .catch(() => null)));
  } catch (error) {
    // Log only an error code, never token values or message content.
    console.error('[telehealth] push delivery failed', error && error.code ? error.code : 'unknown');
  }
}

/**
 * Doctor confirms a consultation. The meeting room id is generated here with a
 * CSPRNG and is never exposed in the callable response or in push payloads.
 */
exports.confirmAppointment = functions.https.onCall(async (data, context) => {
  try {
    const uid = context.auth && context.auth.uid;
    if (!uid) {
      throw new functions.https.HttpsError('unauthenticated', 'Sign in to continue.');
    }
    const appointmentId = validateId(data && data.appointmentId, 'appointmentId');

    const confirmed = await db().runTransaction(async (transaction) => {
      const appointmentRef = db().collection(COLLECTIONS.appointments).doc(appointmentId);
      const appointmentSnap = await transaction.get(appointmentRef);
      if (!appointmentSnap.exists) {
        throw new functions.https.HttpsError('not-found', 'Appointment not found.');
      }
      const appointment = appointmentSnap.data();
      if (appointment.doctorId !== uid) {
        throw new functions.https.HttpsError('permission-denied', 'Only the doctor can confirm.');
      }
      const doctorSnap = await transaction.get(db().collection(COLLECTIONS.doctors).doc(uid));
      if (!doctorSnap.exists || doctorSnap.data().verified !== true ||
          doctorSnap.data().active !== true) {
        throw new functions.https.HttpsError('failed-precondition', 'Doctor is not verified.');
      }
      if (appointment.status !== 'requested') {
        throw new functions.https.HttpsError('failed-precondition', 'Appointment is not requestable.');
      }

      const meetingId = crypto.randomBytes(16).toString('hex');
      transaction.update(appointmentRef, {
        status: 'confirmed',
        meetingId: meetingId,
        updatedAt: now()
      });
      return {
        patientId: appointment.patientId,
        doctorName: sanitizeText(appointment.doctorName, 120, 'Your doctor')
      };
    });

    await Promise.all([
      writeNotification(confirmed.patientId, {
        type: 'appointment',
        title: 'Appointment confirmed',
        body: `Your consultation with ${confirmed.doctorName} is confirmed.`,
        route: 'appointments',
        referenceId: appointmentId
      }),
      sendPush(confirmed.patientId, {
        type: 'appointment',
        title: 'Appointment confirmed',
        body: `Your consultation with ${confirmed.doctorName} is confirmed.`,
        route: 'appointments',
        referenceId: appointmentId
      })
    ]);

    // Deliberately omit meetingId from the response and from notifications.
    return { appointmentId: appointmentId, status: 'confirmed' };
  } catch (error) {
    throw toHttpsError(error, 'internal', 'Unable to confirm the appointment.');
  }
});

/**
 * Doctor completes a consultation. Like confirmation, this is server-only so a
 * suspended/unverified doctor cannot transition state and the patient always
 * receives an in-app notification plus push.
 */
exports.completeAppointment = functions.https.onCall(async (data, context) => {
  try {
    const uid = context.auth && context.auth.uid;
    if (!uid) {
      throw new functions.https.HttpsError('unauthenticated', 'Sign in to continue.');
    }
    const appointmentId = validateId(data && data.appointmentId, 'appointmentId');

    const completed = await db().runTransaction(async (transaction) => {
      const appointmentRef = db().collection(COLLECTIONS.appointments).doc(appointmentId);
      const appointmentSnap = await transaction.get(appointmentRef);
      if (!appointmentSnap.exists) {
        throw new functions.https.HttpsError('not-found', 'Appointment not found.');
      }
      const appointment = appointmentSnap.data();
      if (appointment.doctorId !== uid) {
        throw new functions.https.HttpsError('permission-denied', 'Only the doctor can complete this consultation.');
      }
      const doctorSnap = await transaction.get(db().collection(COLLECTIONS.doctors).doc(uid));
      if (!doctorSnap.exists || doctorSnap.data().verified !== true ||
          doctorSnap.data().active !== true) {
        throw new functions.https.HttpsError('failed-precondition', 'Doctor is not verified.');
      }
      if (appointment.status !== 'confirmed') {
        throw new functions.https.HttpsError('failed-precondition', 'Appointment is not confirmed.');
      }
      if (typeof appointment.meetingId !== 'string' || appointment.meetingId.length === 0) {
        throw new functions.https.HttpsError('failed-precondition', 'No secure meeting room was created.');
      }

      transaction.update(appointmentRef, {
        status: 'completed',
        meetingId: null,
        updatedAt: now()
      });
      return {
        patientId: appointment.patientId,
        doctorName: sanitizeText(appointment.doctorName, 120, 'Your doctor')
      };
    });

    await Promise.all([
      writeNotification(completed.patientId, {
        type: 'appointment',
        title: 'Consultation completed',
        body: `Your consultation with ${completed.doctorName} is complete.`,
        route: 'appointments',
        referenceId: appointmentId
      }),
      sendPush(completed.patientId, {
        type: 'appointment',
        title: 'Consultation completed',
        body: `Your consultation with ${completed.doctorName} is complete.`,
        route: 'appointments',
        referenceId: appointmentId
      })
    ]);

    return { appointmentId: appointmentId, status: 'completed' };
  } catch (error) {
    throw toHttpsError(error, 'internal', 'Unable to complete the appointment.');
  }
});

/**
 * Keeps the doctor directory counter accurate after bookings, cancellations,
 * reschedules, and manual slot edits. Admin SDK writes bypass client rules.
 */
exports.recomputeDoctorAvailability = functions.firestore
  .document('doctors/{doctorId}/availability/{slotId}')
  .onWrite(async (change, context) => {
    try {
      const doctorRef = db().collection(COLLECTIONS.doctors).doc(context.params.doctorId);
      const doctorSnap = await doctorRef.get();
      if (!doctorSnap.exists) return;
      const openSlots = await doctorRef.collection(COLLECTIONS.availability)
        .where('available', '==', true)
        .get();
      await doctorRef.update({ availableSlots: openSlots.size });
    } catch (error) {
      console.error('[telehealth] availability sync failed',
        error && error.code ? error.code : 'unknown');
    }
  });

/** Admin-only: verify and activate a doctor profile. */
exports.setDoctorVerification = functions.https.onCall(async (data, context) => {
  try {
    const uid = context.auth && context.auth.uid;
    if (!uid) {
      throw new functions.https.HttpsError('unauthenticated', 'Sign in to continue.');
    }
    await requireAdmin(uid);
    const doctorUid = validateId(data && data.doctorUid, 'doctorUid');

    const userRef = db().collection(COLLECTIONS.users).doc(doctorUid);
    const doctorRef = db().collection(COLLECTIONS.doctors).doc(doctorUid);
    const snapshots = await Promise.all([userRef.get(), doctorRef.get()]);
    if (!snapshots[0].exists || !snapshots[1].exists) {
      throw new functions.https.HttpsError('not-found', 'Doctor not found.');
    }
    if (!isDoctorRole(snapshots[0].data().role)) {
      throw new functions.https.HttpsError('failed-precondition', 'User is not a doctor.');
    }

    const batch = db().batch();
    batch.update(doctorRef, { verified: true, active: true });
    batch.update(userRef, { verified: true, updatedAt: now() });
    await batch.commit();

    await Promise.all([
      writeNotification(doctorUid, {
        type: 'updates',
        title: 'Verification approved',
        body: 'Your doctor profile is now verified and active.',
        route: 'profile',
        referenceId: doctorUid
      }),
      sendPush(doctorUid, {
        type: 'updates',
        title: 'Verification approved',
        body: 'Your doctor profile is now verified and active.',
        route: 'profile',
        referenceId: doctorUid
      })
    ]);

    return { doctorUid: doctorUid, verified: true, active: true };
  } catch (error) {
    throw toHttpsError(error, 'internal', 'Unable to update verification.');
  }
});

/** Admin-only: suspend a doctor; verification is revoked immediately. */
exports.revokeDoctorVerification = functions.https.onCall(async (data, context) => {
  try {
    const uid = context.auth && context.auth.uid;
    if (!uid) {
      throw new functions.https.HttpsError('unauthenticated', 'Sign in to continue.');
    }
    await requireAdmin(uid);
    const doctorUid = validateId(data && data.doctorUid, 'doctorUid');

    const userRef = db().collection(COLLECTIONS.users).doc(doctorUid);
    const doctorRef = db().collection(COLLECTIONS.doctors).doc(doctorUid);
    const snapshots = await Promise.all([userRef.get(), doctorRef.get()]);
    if (!snapshots[0].exists || !snapshots[1].exists) {
      throw new functions.https.HttpsError('not-found', 'Doctor not found.');
    }

    const batch = db().batch();
    batch.update(doctorRef, { verified: false, active: false });
    batch.update(userRef, { verified: false, updatedAt: now() });
    await batch.commit();

    await Promise.all([
      writeNotification(doctorUid, {
        type: 'updates',
        title: 'Verification revoked',
        body: 'Your doctor profile is no longer active. Contact support.',
        route: 'profile',
        referenceId: doctorUid
      }),
      sendPush(doctorUid, {
        type: 'updates',
        title: 'Verification revoked',
        body: 'Your doctor profile is no longer active. Contact support.',
        route: 'profile',
        referenceId: doctorUid
      })
    ]);

    return { doctorUid: doctorUid, verified: false, active: false };
  } catch (error) {
    throw toHttpsError(error, 'internal', 'Unable to update verification.');
  }
});

/**
 * Fans an SOS out to every admin user. The location URL is forwarded as push
 * data only; nothing about the alert (including coordinates) is logged.
 */
exports.onEmergencyAlertCreated = functions.firestore
  .document('emergency_alerts/{alertId}')
  .onCreate(async (snapshot, context) => {
    try {
      const alert = snapshot.data() || {};
      const alertId = context.params.alertId;
      const admins = await db().collection(COLLECTIONS.users)
        .where('role', '==', 'admin')
        .get();
      if (admins.empty) return;

      const locationUrl = safeUrl(alert.locationUrl);
      const name = sanitizeText(alert.userName, 80, 'A TeleHealth user');
      const body = `Emergency alert from ${name}. Open for location details.`;
      const batch = db().batch();
      const adminIds = [];
      admins.docs.forEach((doc) => {
        const notificationRef = db()
          .collection(COLLECTIONS.users)
          .doc(doc.id)
          .collection(COLLECTIONS.notifications)
          .doc();
        batch.set(notificationRef, {
          id: notificationRef.id,
          userId: doc.id,
          type: 'emergency',
          title: 'Emergency alert',
          body: sanitizeText(body, 1000, 'Emergency alert received.'),
          route: 'sos',
          referenceId: alertId,
          read: false,
          createdAt: now()
        });
        adminIds.push(doc.id);
      });
      await batch.commit();

      await Promise.all(adminIds.map((adminId) => sendPush(adminId, {
        type: 'emergency',
        title: 'Emergency alert',
        body: body,
        route: 'sos',
        referenceId: alertId,
        locationUrl: locationUrl
      })));
      console.log('[telehealth] emergency alert fanout', adminIds.length);
    } catch (error) {
      console.error('[telehealth] emergency alert fanout failed',
        error && error.code ? error.code : 'unknown');
    }
  });

/** Notifies the other chat participant with a sanitized, bounded preview. */
exports.onNewMessage = functions.firestore
  .document('conversations/{conversationId}/messages/{messageId}')
  .onCreate(async (snapshot, context) => {
    try {
      const message = snapshot.data() || {};
      const conversationId = context.params.conversationId;
      const conversationSnap = await db()
        .collection(COLLECTIONS.conversations)
        .doc(conversationId)
        .get();
      if (!conversationSnap.exists) return;

      const conversation = conversationSnap.data();
      const participants = Array.isArray(conversation.participantIds)
        ? conversation.participantIds : [];
      const senderId = message.senderId;
      const recipientId = participants.find((id) => id !== senderId);
      if (!recipientId || recipientId === senderId) return;

      const senderName = sanitizeText(message.senderName, 60, 'A TeleHealth user');
      const snippet = sanitizeText(message.text, 160, 'New message');
      const rawUnread = conversation.unreadCounts && conversation.unreadCounts[recipientId];
      const unreadCount = typeof rawUnread === 'number' && Number.isFinite(rawUnread) && rawUnread > 0
        ? Math.floor(rawUnread) : 1;

      await sendPush(recipientId, {
        type: 'message',
        title: `New message from ${senderName}`,
        body: `${snippet} (${unreadCount} unread)`,
        route: `chat/${conversationId}`,
        referenceId: conversationId,
        conversationId: conversationId,
        unreadCount: unreadCount
      });
    } catch (error) {
      console.error('[telehealth] message push failed',
        error && error.code ? error.code : 'unknown');
    }
  });
