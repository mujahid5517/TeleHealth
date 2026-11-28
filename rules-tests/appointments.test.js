/**
 * Firestore security-rule tests for the TeleHealth appointment workflow.
 *
 * Run from this folder after `npm install`:
 *   npm test
 *
 * The Firebase emulator uses the project's firestore.rules, so these checks
 * fail locally before the rules are deployed to a real Firebase project.
 */
const path = require('path');
const fs = require('fs');
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require('@firebase/rules-unit-testing');

const PROJECT_ID = 'demo-telehealth';
const RULES_PATH = path.resolve(__dirname, '..', 'firestore.rules');

const PATIENT = 'patient-001';
const DOCTOR = 'doctor-001';
const OTHER_PATIENT = 'patient-002';
const APPT_1 = 'appointment-001';
const APPT_2 = 'appointment-002';
const BOOKED_APPT = 'appointment-booked';

const now = Date.now();
const startAt = now + 60 * 60 * 1000;
const endAt = startAt + 30 * 60 * 1000;

const results = [];
function record(name, ok, detail) {
  results.push({ name, ok });
  console.log(`${ok ? 'PASS' : 'FAIL'}: ${name}${detail ? ` — ${detail}` : ''}`);
}

function appointmentData(overrides = {}) {
  return Object.assign({
    id: APPT_1,
    patientId: PATIENT,
    doctorId: DOCTOR,
    patientName: 'Pat Patient',
    doctorName: 'Doc Doctor',
    slotId: 'slot-001',
    startAt,
    endAt,
    status: 'requested',
    reason: 'Check-up',
    fee: 100,
    meetingId: null,
    createdAt: now,
    updatedAt: now,
    cancellationReason: '',
  }, overrides);
}

async function main() {
  const env = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules: fs.readFileSync(RULES_PATH, 'utf8'),
      host: '127.0.0.1',
      port: 8080,
    },
  });

  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.doc(`users/${PATIENT}`).set({
      uid: PATIENT, fullName: 'Pat Patient', email: 'pat@example.com', phone: '100',
      role: 'patient', verified: false, createdAt: now, updatedAt: now,
    });
    await db.doc(`users/${DOCTOR}`).set({
      uid: DOCTOR, fullName: 'Doc Doctor', email: 'doc@example.com', phone: '200',
      role: 'doctor', verified: true, specialization: 'General', createdAt: now, updatedAt: now,
    });
    await db.doc(`users/${OTHER_PATIENT}`).set({
      uid: OTHER_PATIENT, fullName: 'Other Patient', email: 'other@example.com', phone: '300',
      role: 'patient', verified: false, createdAt: now, updatedAt: now,
    });
    await db.doc(`doctors/${DOCTOR}`).set({
      uid: DOCTOR, name: 'Doc Doctor', specialization: 'General', fee: 100,
      verified: true, active: true, availableSlots: 3, createdAt: now,
    });

    for (const id of ['slot-001', 'slot-002', 'slot-003']) {
      await db.doc(`doctors/${DOCTOR}/availability/${id}`).set({
        id, doctorId: DOCTOR, startAt, endAt, available: true, appointmentId: null,
      });
    }

    await db.doc(`appointments/${APPT_1}`).set(appointmentData());
    await db.doc(`appointments/${APPT_2}`).set(appointmentData({ id: APPT_2, slotId: 'slot-003' }));
  });

  const patientDb = env.authenticatedContext(PATIENT).firestore();
  const doctorDb = env.authenticatedContext(DOCTOR).firestore();
  const otherDb = env.authenticatedContext(OTHER_PATIENT).firestore();
  const guestDb = env.unauthenticatedContext().firestore();

  try {
    await assertSucceeds(patientDb.doc(`appointments/${APPT_1}`).get());
    record('patient can read own appointment document', true);
  } catch (e) { record('patient can read own appointment document', false, e.message); }

  try {
    const snap = await assertSucceeds(patientDb.collection('appointments').where('patientId', '==', PATIENT).get());
    record('patient query filtered by patientId', snap.size === 2, `size=${snap.size}`);
  } catch (e) { record('patient query filtered by patientId', false, e.message); }

  try {
    await assertSucceeds(doctorDb.doc(`appointments/${APPT_1}`).get());
    record('doctor can read assigned appointment document', true);
  } catch (e) { record('doctor can read assigned appointment document', false, e.message); }

  try {
    const snap = await assertSucceeds(doctorDb.collection('appointments').where('doctorId', '==', DOCTOR).get());
    record('doctor query filtered by doctorId', snap.size === 2, `size=${snap.size}`);
  } catch (e) { record('doctor query filtered by doctorId', false, e.message); }

  try {
    await assertFails(otherDb.doc(`appointments/${APPT_1}`).get());
    record('unrelated patient cannot read another patient’s appointment', true);
  } catch (e) { record('unrelated patient cannot read another patient’s appointment', false, e.message); }

  try {
    const snap = await assertSucceeds(otherDb.collection('appointments').where('patientId', '==', OTHER_PATIENT).get());
    record('query for another patient returns no records', snap.size === 0, `size=${snap.size}`);
  } catch (e) { record('query for another patient returns no records', false, e.message); }

  try {
    await assertFails(guestDb.doc(`appointments/${APPT_1}`).get());
    record('unauthenticated user cannot read appointment', true);
  } catch (e) { record('unauthenticated user cannot read appointment', false, e.message); }

  try {
    await assertFails(patientDb.doc(`appointments/${APPT_1}`).update({ status: 'confirmed' }));
    record('patient cannot self-confirm appointment', true);
  } catch (e) { record('patient cannot self-confirm appointment', false, e.message); }

  try {
    await assertFails(doctorDb.doc(`appointments/${APPT_1}`).update({ status: 'confirmed' }));
    record('doctor cannot bypass server-only confirmation', true);
  } catch (e) { record('doctor cannot bypass server-only confirmation', false, e.message); }

  try {
    await assertFails(patientDb.doc(`appointments/${APPT_1}`).update({ patientId: OTHER_PATIENT }));
    record('patient cannot change ownership field', true);
  } catch (e) { record('patient cannot change ownership field', false, e.message); }

  try {
    await assertSucceeds(patientDb.runTransaction(async (tx) => {
      tx.set(patientDb.doc(`appointments/${BOOKED_APPT}`), appointmentData({
        id: BOOKED_APPT, slotId: 'slot-002',
      }));
      tx.update(patientDb.doc(`doctors/${DOCTOR}/availability/slot-002`), {
        available: false, appointmentId: BOOKED_APPT,
      });
    }));
    record('patient booking transaction succeeds', true);
  } catch (e) { record('patient booking transaction succeeds', false, e.message); }

  try {
    await assertSucceeds(patientDb.doc(`appointments/${APPT_1}`).update({
      status: 'cancelled', cancellationReason: 'Not feeling well', updatedAt: Date.now(),
    }));
    record('patient can cancel eligible appointment', true);
  } catch (e) { record('patient can cancel eligible appointment', false, e.message); }

  try {
    await assertSucceeds(doctorDb.doc(`appointments/${APPT_2}`).update({
      status: 'cancelled', cancellationReason: 'Declined', updatedAt: Date.now(),
    }));
    record('doctor can reject/cancel assigned appointment', true);
  } catch (e) { record('doctor can reject/cancel assigned appointment', false, e.message); }

  try {
    // Cloud Functions use the Admin SDK and bypass client rules.
    await env.withSecurityRulesDisabled(async (ctx) => {
      await ctx.firestore().doc(`appointments/${BOOKED_APPT}`).update({
        status: 'confirmed', meetingId: 'server-room-id', updatedAt: Date.now(),
      });
    });
    const snap = await assertSucceeds(patientDb.doc(`appointments/${BOOKED_APPT}`).get());
    record('patient sees server-confirmed status update', snap.data().status === 'confirmed');
  } catch (e) { record('patient sees server-confirmed status update', false, e.message); }

  await env.cleanup();

  const failed = results.filter((r) => !r.ok);
  console.log(`\n${results.length - failed.length}/${results.length} checks passed`);
  if (failed.length) process.exitCode = 1;
}

main().catch((e) => {
  console.error('TEST HARNESS ERROR', e);
  process.exitCode = 1;
});
