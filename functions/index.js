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
const { firebaseProjectId, initialSuperAdminUid } = require('./bootstrap-config');

// Initialize the Admin SDK exactly once, including during local emulation.
if (admin.apps.length === 0) {
  admin.initializeApp({ projectId: firebaseProjectId });
}
if (admin.app().options.projectId !== firebaseProjectId) {
  throw new Error('Firebase Admin SDK project does not match the configured TeleHealth project.');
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
  adminAudit: 'admin_audit_logs',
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

function requireAdmin(context) {
  const uid = context.auth && context.auth.uid;
  if (!uid) {
    console.warn(JSON.stringify({ event: 'admin_authorization', result: 'denied', code: 'unauthenticated' }));
    throw new functions.https.HttpsError('unauthenticated', 'Sign in to continue.');
  }
  if (context.auth.token.admin !== true) {
    console.warn(JSON.stringify({ event: 'admin_authorization', uid: uid, result: 'denied', code: 'admin_claim_missing' }));
    throw new functions.https.HttpsError('permission-denied', 'Administrator access required.');
  }
  console.info(JSON.stringify({ event: 'admin_authorization', uid: uid, result: 'allowed', adminClaim: true }));
  return uid;
}

/**
 * Repairs only the signed-in caller's profile. This endpoint never grants Auth
 * claims or elevates a Firestore role: ADMIN repair requires both the trusted
 * claim and the configured Super Admin UID. Doctors missing a paired profile
 * are always restored as PENDING unless an existing secure doctor document
 * already records a consistent approval.
 */
exports.recoverMyAccountProfile = functions.https.onCall(async (_data, context) => {
  let diagnosticUid = 'unavailable';
  let recoveryStage = 'call_auth_check';
  try {
    const uid = context.auth && context.auth.uid;
    diagnosticUid = uid || diagnosticUid;
    if (!uid) throw new functions.https.HttpsError('unauthenticated', 'Sign in to repair this account profile.');
    const hasAdminClaim = context.auth.token.admin === true;
    console.info(JSON.stringify({ event: 'account_profile_recovery', stage: 'auth_claim_check', uid: uid, signedIn: true, adminClaim: hasAdminClaim }));
    if (hasAdminClaim && uid !== initialSuperAdminUid) {
      throw new functions.https.HttpsError('permission-denied', 'Administrator profile recovery is restricted to the configured Super Admin.');
    }

    recoveryStage = 'auth_user_lookup';
    const authUser = await admin.auth().getUser(uid);
    const userRef = db().collection(COLLECTIONS.users).doc(uid);
    const doctorRef = db().collection(COLLECTIONS.doctors).doc(uid);
    const timestamp = now();
    recoveryStage = 'firestore_profile_lookup_and_repair';
    const recovered = await db().runTransaction(async (transaction) => {
      const emailKey = typeof authUser.email === 'string' ? authUser.email.trim().toLowerCase() : '';
      const [userSnapshot, doctorSnapshot, legacyUsers, legacyDoctors, emailUsers, emailDoctors] = await Promise.all([
        transaction.get(userRef), transaction.get(doctorRef),
        transaction.get(db().collection(COLLECTIONS.users).where('uid', '==', uid).limit(3)),
        transaction.get(db().collection(COLLECTIONS.doctors).where('uid', '==', uid).limit(3)),
        emailKey ? transaction.get(db().collection(COLLECTIONS.users).where('email', '==', emailKey).limit(3)) : Promise.resolve({ docs: [] }),
        emailKey ? transaction.get(db().collection(COLLECTIONS.doctors).where('email', '==', emailKey).limit(3)) : Promise.resolve({ docs: [] })
      ]);
      if (legacyUsers.docs.some((doc) => doc.id !== uid) ||
          legacyDoctors.docs.some((doc) => doc.id !== uid) ||
          emailUsers.docs.some((doc) => doc.id !== uid) ||
          emailDoctors.docs.some((doc) => doc.id !== uid)) {
        throw new functions.https.HttpsError(
          'failed-precondition',
          'A profile with this UID exists under a different document ID. Contact support to migrate it safely.'
        );
      }
      const user = userSnapshot.exists ? userSnapshot.data() : {};
      const doctor = doctorSnapshot.exists ? doctorSnapshot.data() : {};
      console.info(JSON.stringify({
        event: 'account_profile_recovery',
        stage: 'profile_document_check',
        uid: uid,
        usersCollectionExists: userSnapshot.exists,
        usersDocumentId: uid,
        doctorsCollectionExists: doctorSnapshot.exists,
        doctorsDocumentId: uid,
        matchingUidDocs: legacyUsers.size + legacyDoctors.size,
        role: typeof user.role === 'string' ? user.role.trim().toLowerCase() : 'missing'
      }));

      const identity = {
        uid: uid,
        fullName: user.fullName || doctor.name || authUser.displayName ||
          (authUser.email ? authUser.email.split('@')[0] : 'TeleHealth User'),
        email: authUser.email || user.email || '',
        phone: user.phone || authUser.phoneNumber || ''
      };

      if (hasAdminClaim) {
        if (uid !== initialSuperAdminUid) {
          throw new functions.https.HttpsError('permission-denied', 'Super Admin profile recovery is not authorized.');
        }
        transaction.set(userRef, {
          ...identity,
          role: 'admin',
          superAdmin: true,
          verified: true,
          verificationStatus: '',
          createdAt: user.createdAt || timestamp,
          updatedAt: timestamp
        }, { merge: true });
        return { role: 'admin', uid: uid, repaired: true };
      }

      const existingRole = typeof user.role === 'string' ? user.role.trim().toLowerCase() : '';
      if (existingRole === 'admin') {
        throw new functions.https.HttpsError('permission-denied', 'A Firestore administrator role without the trusted Auth claim cannot be recovered or used.');
      }

      if (userSnapshot.exists && existingRole === 'patient') {
        if (doctorSnapshot.exists) {
          throw new functions.https.HttpsError('failed-precondition', 'Patient and doctor profiles conflict.');
        }
        transaction.set(userRef, {
          ...identity, role: 'patient', createdAt: user.createdAt || timestamp, updatedAt: timestamp
        }, { merge: true });
        return { role: 'patient', uid: uid, repaired: true };
      }

      if (existingRole === 'doctor') {
        if (doctorSnapshot.exists) {
          transaction.set(doctorRef, { uid: uid }, { merge: true });
          transaction.set(userRef, { ...identity, role: 'doctor', updatedAt: timestamp }, { merge: true });
          return { role: 'doctor', uid: uid, repaired: true };
        }
        const createdAt = user.createdAt || timestamp;
        transaction.set(doctorRef, {
          uid: uid,
          name: user.fullName || identity.fullName,
          specialization: user.specialization || '',
          qualifications: user.qualifications || '',
          bio: user.bio || '',
          yearsExperience: Number(user.yearsExperience) || 0,
          experienceRange: user.experienceRange || '',
          fee: 0,
          rating: 0,
          reviewCount: 0,
          clinicId: user.clinicId || '',
          clinicName: user.clinicName || '',
          city: user.city || '',
          verified: false,
          verificationStatus: 'PENDING',
          active: false,
          availableSlots: 0,
          photoUrl: '',
          createdAt: createdAt
        }, { merge: false });
        transaction.set(userRef, {
          ...identity, role: 'doctor', verified: false,
          verificationStatus: 'PENDING', updatedAt: timestamp
        }, { merge: true });
        return { role: 'doctor', uid: uid, repaired: true };
      }

      if (!userSnapshot.exists && doctorSnapshot.exists) {
        const doctorStatus = doctor.verificationStatus === 'REJECTED' ? 'REJECTED' :
          doctor.verificationStatus === 'APPROVED' && doctor.verified === true && doctor.active === true
            ? 'APPROVED' : 'PENDING';
        if (doctorStatus !== 'APPROVED') {
          transaction.set(doctorRef, {
            uid: uid, verified: false, active: false,
            verificationStatus: doctorStatus
          }, { merge: true });
        }
        transaction.set(userRef, {
          ...identity,
          role: 'doctor',
          verified: doctorStatus === 'APPROVED',
          verificationStatus: doctorStatus,
          specialization: doctor.specialization || '',
          licenseNumber: doctor.licenseNumber || '',
          qualifications: doctor.qualifications || '',
          yearsExperience: Number(doctor.yearsExperience) || 0,
          experienceRange: doctor.experienceRange || '',
          bio: doctor.bio || '',
          clinicId: doctor.clinicId || '',
          clinicName: doctor.clinicName || '',
          createdAt: doctor.createdAt || timestamp,
          updatedAt: timestamp
        }, { merge: false });
        return { role: 'doctor', uid: uid, repaired: true };
      }

      if (userSnapshot.exists && !existingRole) {
        if (doctorSnapshot.exists) {
          const status = doctor.verificationStatus === 'REJECTED' ? 'REJECTED' :
            doctor.verificationStatus === 'APPROVED' && doctor.verified === true && doctor.active === true
              ? 'APPROVED' : 'PENDING';
          transaction.set(userRef, {
            ...identity, role: 'doctor', verified: status === 'APPROVED',
            verificationStatus: status, updatedAt: timestamp
          }, { merge: true });
          return { role: 'doctor', uid: uid, repaired: true };
        }
        transaction.set(userRef, {
          ...identity, role: 'patient', verified: false,
          createdAt: user.createdAt || timestamp, updatedAt: timestamp
        }, { merge: true });
        return { role: 'patient', uid: uid, repaired: true };
      }

      if (userSnapshot.exists) {
        throw new functions.https.HttpsError('failed-precondition', 'The existing account role is unsupported and was not changed.');
      }
      if (uid === initialSuperAdminUid) {
        throw new functions.https.HttpsError('failed-precondition', 'The configured Super Admin claim is not initialized. Run the trusted bootstrap first.');
      }

      // With no role/profile records, recovery can only restore a least-privilege
      // patient account from Firebase Auth identity. It never infers DOCTOR or ADMIN.
      transaction.create(userRef, {
        ...identity,
        role: 'patient',
        verified: false,
        verificationStatus: '',
        createdAt: timestamp,
        updatedAt: timestamp
      });
      return { role: 'patient', uid: uid, repaired: true };
    });
    console.info(JSON.stringify({ event: 'account_profile_recovery', stage: 'complete', uid: uid, role: recovered.role, repaired: recovered.repaired }));
    return recovered;
  } catch (error) {
    const safeCode = error && typeof error.code === 'string' ? error.code : 'internal';
    console.error(JSON.stringify({ event: 'account_profile_recovery', stage: recoveryStage, uid: diagnosticUid, result: 'failure', code: safeCode }));
    throw toHttpsError(error, 'internal', 'Unable to recover this account profile.');
  }
});

function isDoctorRole(role) {
  return role === 'doctor';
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
    const uid = requireAdmin(context);
    const doctorUid = validateId(data && data.doctorUid, 'doctorUid');
    return await decideDoctorApplication(doctorUid, uid, 'APPROVED', '');
  } catch (error) {
    throw toHttpsError(error, 'internal', 'Unable to update verification.');
  }
});

/** Admin-only: suspend a doctor; verification is revoked immediately. */
exports.revokeDoctorVerification = functions.https.onCall(async (data, context) => {
  try {
    const uid = requireAdmin(context);
    const doctorUid = validateId(data && data.doctorUid, 'doctorUid');
    const reason = sanitizeText(data && data.reason, 1000, 'Verification revoked by an administrator.');
    return await decideDoctorApplication(doctorUid, uid, 'REJECTED', reason, true);
  } catch (error) {
    throw toHttpsError(error, 'internal', 'Unable to update verification.');
  }
});

/** Explicit application rejection. Reason is required and recorded in the audit log. */
exports.rejectDoctorApplication = functions.https.onCall(async (data, context) => {
  try {
    const uid = requireAdmin(context);
    const doctorUid = validateId(data && data.doctorUid, 'doctorUid');
    const reason = sanitizeText(data && data.reason, 1000, '');
    if (reason.length < 5) {
      throw new functions.https.HttpsError('invalid-argument', 'Provide a rejection reason of at least 5 characters.');
    }
    return await decideDoctorApplication(doctorUid, uid, 'REJECTED', reason);
  } catch (error) {
    throw toHttpsError(error, 'internal', 'Unable to reject doctor application.');
  }
});

async function decideDoctorApplication(doctorUid, adminUid, newStatus, reason, allowRevocation = false) {
  const userRef = db().collection(COLLECTIONS.users).doc(doctorUid);
  const doctorRef = db().collection(COLLECTIONS.doctors).doc(doctorUid);
  const auditRef = db().collection(COLLECTIONS.adminAudit).doc();
  let previousStatus = 'PENDING';
  const decidedAt = now();

  await db().runTransaction(async (transaction) => {
    const [userSnapshot, doctorSnapshot] = await Promise.all([
      transaction.get(userRef), transaction.get(doctorRef)
    ]);
    if (!userSnapshot.exists || !doctorSnapshot.exists) {
      throw new functions.https.HttpsError('not-found', 'Doctor application not found.');
    }
    if (userSnapshot.data().role !== 'doctor') {
      throw new functions.https.HttpsError('failed-precondition', 'User is not a doctor.');
    }
    previousStatus = doctorSnapshot.data().verificationStatus ||
      (doctorSnapshot.data().verified === true ? 'APPROVED' : 'PENDING');
    if (previousStatus !== 'PENDING' && !(allowRevocation && previousStatus === 'APPROVED')) {
      throw new functions.https.HttpsError('failed-precondition', 'Only pending applications can be reviewed.');
    }
    transaction.update(doctorRef, {
      verified: newStatus === 'APPROVED',
      verificationStatus: newStatus,
      active: newStatus === 'APPROVED'
    });
    transaction.update(userRef, {
      verified: newStatus === 'APPROVED',
      verificationStatus: newStatus,
      updatedAt: decidedAt
    });
    transaction.create(auditRef, {
      id: auditRef.id,
      doctorUid: doctorUid,
      adminUid: adminUid,
      previousStatus: previousStatus,
      newStatus: newStatus,
      decidedAt: decidedAt,
      rejectionReason: newStatus === 'REJECTED' ? reason : '',
      doctorName: sanitizeText(userSnapshot.data().fullName || doctorSnapshot.data().name, 100, 'Doctor')
    });
  });

  const approved = newStatus === 'APPROVED';
  const notification = {
    type: 'updates',
    title: approved ? 'Verification approved' : 'Application update',
    body: approved
      ? 'Your doctor application is approved. Professional features are now available.'
      : `Your doctor application was not approved. Reason: ${reason}`,
    route: 'doctor-verification',
    referenceId: doctorUid
  };
  await Promise.allSettled([
    writeNotification(doctorUid, notification),
    sendPush(doctorUid, notification)
  ]);
  return { doctorUid: doctorUid, verificationStatus: newStatus, auditId: auditRef.id };
}

function applicationView(doctorUid, doctor, user) {
  return {
    uid: doctorUid,
    fullName: user.fullName || doctor.name || '',
    email: user.email || '',
    phoneNumber: user.phone || '',
    specialization: doctor.specialization || user.specialization || '',
    qualification: doctor.qualifications || user.qualifications || '',
    licenseNumber: user.licenseNumber || '',
    experienceRange: doctor.experienceRange || user.experienceRange || '',
    hospital: doctor.clinicName || user.clinicName || '',
    biography: doctor.bio || user.bio || '',
    licenseDocumentUrl: safeUrl(doctor.licenseDocumentUrl || ''),
    createdAt: doctor.createdAt || user.createdAt || 0,
    verificationStatus: doctor.verificationStatus || 'PENDING',
    verified: doctor.verified === true,
    active: doctor.active === true
  };
}

exports.getAdminDashboard = functions.https.onCall(async (_data, context) => {
  try {
    requireAdmin(context);
    const users = db().collection(COLLECTIONS.users);
    const doctors = db().collection(COLLECTIONS.doctors);
    const [patientCount, doctorCount, pendingCount, approvedCount, rejectedCount, recentDoctors, audits] =
      await Promise.all([
        users.where('role', '==', 'patient').count().get(),
        doctors.count().get(),
        doctors.where('verificationStatus', '==', 'PENDING').count().get(),
        doctors.where('verificationStatus', '==', 'APPROVED').count().get(),
        doctors.where('verificationStatus', '==', 'REJECTED').count().get(),
        doctors.orderBy('createdAt', 'desc').limit(8).get(),
        db().collection(COLLECTIONS.adminAudit).orderBy('decidedAt', 'desc').limit(6).get()
      ]);

    const registrations = await Promise.all(recentDoctors.docs.map(async (doctorDoc) => {
      const doctor = doctorDoc.data();
      const userSnapshot = await users.doc(doctorDoc.id).get();
      const user = userSnapshot.exists ? userSnapshot.data() : {};
      return {
        id: `registration-${doctorDoc.id}`,
        doctorUid: doctorDoc.id,
        title: 'Doctor application received',
        name: sanitizeText(user.fullName || doctor.name, 100, 'Doctor'),
        status: doctor.verificationStatus || 'PENDING',
        createdAt: doctor.createdAt || 0
      };
    }));
    const decisions = audits.docs.map((doc) => ({
      id: doc.id,
      doctorUid: doc.data().doctorUid || '',
      title: `Application ${String(doc.data().newStatus || '').toLowerCase()}`,
      name: doc.data().doctorName || 'Doctor',
      status: doc.data().newStatus || '',
      createdAt: doc.data().decidedAt || 0
    }));
    const recentActivity = [...registrations, ...decisions]
      .sort((a, b) => b.createdAt - a.createdAt)
      .slice(0, 8);

    return {
      totalPatients: patientCount.data().count,
      totalDoctors: doctorCount.data().count,
      pendingApplications: pendingCount.data().count,
      approvedDoctors: approvedCount.data().count,
      rejectedApplications: rejectedCount.data().count,
      recentActivity: recentActivity
    };
  } catch (error) {
    throw toHttpsError(error, 'internal', 'Unable to load administrator dashboard.');
  }
});

exports.listDoctorApplications = functions.https.onCall(async (data, context) => {
  try {
    requireAdmin(context);
    const status = data && data.status === 'APPROVED' ? 'APPROVED' : 'PENDING';
    const doctorSnapshots = await db().collection(COLLECTIONS.doctors)
      .where('verificationStatus', '==', status).get();
    const applications = await Promise.all(doctorSnapshots.docs.map(async (doc) => {
      const userSnapshot = await db().collection(COLLECTIONS.users).doc(doc.id).get();
      return applicationView(doc.id, doc.data(), userSnapshot.exists ? userSnapshot.data() : {});
    }));
    return applications.sort((a, b) => b.createdAt - a.createdAt).slice(0, 100);
  } catch (error) {
    throw toHttpsError(error, 'internal', 'Unable to load doctor applications.');
  }
});

exports.getDoctorApplication = functions.https.onCall(async (data, context) => {
  try {
    requireAdmin(context);
    const doctorUid = validateId(data && data.doctorUid, 'doctorUid');
    const [doctorSnapshot, userSnapshot] = await Promise.all([
      db().collection(COLLECTIONS.doctors).doc(doctorUid).get(),
      db().collection(COLLECTIONS.users).doc(doctorUid).get()
    ]);
    if (!doctorSnapshot.exists || !userSnapshot.exists) {
      throw new functions.https.HttpsError('not-found', 'Doctor application not found.');
    }
    return applicationView(doctorUid, doctorSnapshot.data(), userSnapshot.data());
  } catch (error) {
    throw toHttpsError(error, 'internal', 'Unable to load doctor application.');
  }
});

exports.listAdminPatients = functions.https.onCall(async (_data, context) => {
  try {
    requireAdmin(context);
    const snapshot = await db().collection(COLLECTIONS.users)
      .where('role', '==', 'patient').limit(100).get();
    return snapshot.docs.map((doc) => {
      const user = doc.data();
      return {
        uid: doc.id,
        fullName: user.fullName || '',
        email: user.email || '',
        phoneNumber: user.phone || '',
        city: user.city || '',
        createdAt: user.createdAt || 0
      };
    }).sort((a, b) => b.createdAt - a.createdAt);
  } catch (error) {
    throw toHttpsError(error, 'internal', 'Unable to load patient directory.');
  }
});

exports.listDoctorVerificationAudit = functions.https.onCall(async (data, context) => {
  try {
    requireAdmin(context);
    const doctorUid = validateId(data && data.doctorUid, 'doctorUid');
    const snapshot = await db().collection(COLLECTIONS.adminAudit)
      .where('doctorUid', '==', doctorUid).get();
    return snapshot.docs.map((doc) => doc.data()).sort((a, b) => b.decidedAt - a.decidedAt);
  } catch (error) {
    throw toHttpsError(error, 'internal', 'Unable to load verification audit history.');
  }
});

/** Notify the configured first Super Admin of each new pending doctor application. */
exports.onDoctorApplicationCreated = functions.firestore
  .document('doctors/{doctorUid}')
  .onCreate(async (snapshot, context) => {
    try {
      const doctor = snapshot.data() || {};
      if (doctor.verificationStatus !== 'PENDING') return;
      const bootstrap = await db().collection('_system').doc('adminBootstrap').get();
      if (!bootstrap.exists || !bootstrap.data().superAdminUid) return;
      const adminUid = bootstrap.data().superAdminUid;
      const notification = {
        type: 'updates',
        title: 'New doctor application',
        body: `${sanitizeText(doctor.name, 100, 'A doctor')} submitted credentials for review.`,
        route: 'admin-applications',
        referenceId: context.params.doctorUid
      };
      await Promise.allSettled([
        writeNotification(adminUid, notification),
        sendPush(adminUid, notification)
      ]);
    } catch (error) {
      console.error('[telehealth] doctor application notification failed', error && error.code ? error.code : 'unknown');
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
