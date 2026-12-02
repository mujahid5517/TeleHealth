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
const ADMIN = 'admin-001';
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
    await db.doc(`users/${ADMIN}`).set({
      uid: ADMIN, fullName: 'Platform Admin', email: 'admin@example.com', phone: '400',
      role: 'admin', verified: true, createdAt: now, updatedAt: now,
    });
    await db.doc('admin_audit_logs/audit-001').set({
      doctorUid: DOCTOR, adminUid: ADMIN, previousStatus: 'PENDING', newStatus: 'APPROVED', decidedAt: now,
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
  const adminDb = env.authenticatedContext(ADMIN, { admin: true, superAdmin: true }).firestore();
  const roleOnlyAdminDb = env.authenticatedContext(ADMIN).firestore();

  try {
    await assertSucceeds(adminDb.doc(`users/${PATIENT}`).get());
    await assertSucceeds(adminDb.doc('admin_audit_logs/audit-001').get());
    await assertFails(adminDb.doc('admin_audit_logs/audit-forged').set({ doctorUid: DOCTOR, adminUid: ADMIN }));
    record('custom-claim administrator can inspect profiles and audit logs but cannot forge audit entries', true);
  } catch (e) { record('custom-claim administrator can inspect profiles and audit logs but cannot forge audit entries', false, e.message); }

  try {
    await assertFails(roleOnlyAdminDb.doc(`users/${PATIENT}`).get());
    await assertFails(roleOnlyAdminDb.doc('admin_audit_logs/audit-001').get());
    record('Firestore role field alone does not grant administrator access', true);
  } catch (e) { record('Firestore role field alone does not grant administrator access', false, e.message); }

  try {
    await assertFails(patientDb.doc('admin_audit_logs/audit-001').get());
    await assertFails(doctorDb.doc('admin_audit_logs/audit-001').get());
    await assertFails(patientDb.doc(`users/${ADMIN}`).get());
    await assertFails(patientDb.doc(`users/${PATIENT}`).update({ role: 'admin' }));
    record('patients and doctors cannot read administrator audit logs or the admin profile', true);
  } catch (e) { record('patients and doctors cannot read administrator audit logs or the admin profile', false, e.message); }

  // Registration paths: doctor profile and common user profile are a single
  // atomic client batch, tied to the signed-in UID and initially pending.
  const newDoctorId = 'doctor-register-001';
  const newDoctorDb = env.authenticatedContext(newDoctorId).firestore();
  try {
    const batch = newDoctorDb.batch();
    batch.set(newDoctorDb.doc(`users/${newDoctorId}`), {
      uid: newDoctorId, fullName: 'New Doctor', email: 'new-doctor@example.com', phone: '+15550001111',
      role: 'doctor', verified: false, verificationStatus: 'PENDING', specialization: 'Cardiology',
      licenseNumber: 'LIC-100', qualifications: 'MD', yearsExperience: 8,
      experienceRange: '6–10 years',
      bio: 'Cardiologist', clinicId: 'City Hospital', createdAt: now, updatedAt: now,
    });
    batch.set(newDoctorDb.doc(`doctors/${newDoctorId}`), {
      uid: newDoctorId, name: 'New Doctor', specialization: 'Cardiology', qualifications: 'MD',
      yearsExperience: 8, bio: 'Cardiologist', clinicName: 'City Hospital', verified: false,
      experienceRange: '6–10 years',
      verificationStatus: 'PENDING', active: false, availableSlots: 0, createdAt: now,
    });
    await assertSucceeds(batch.commit());
    const saved = await newDoctorDb.doc(`doctors/${newDoctorId}`).get();
    record('doctor registration atomically saves UID-matched pending profiles',
      saved.id === newDoctorId && saved.data().uid === newDoctorId && saved.data().verificationStatus === 'PENDING' &&
      saved.data().experienceRange === '6–10 years');
  } catch (e) { record('doctor registration atomically saves UID-matched pending profiles', false, e.message); }

  try {
    await assertFails(newDoctorDb.doc(`users/${newDoctorId}`).update({ verificationStatus: 'APPROVED', verified: true }));
    await assertFails(newDoctorDb.doc(`doctors/${newDoctorId}`).update({ verificationStatus: 'APPROVED', verified: true, active: true }));
    await assertFails(newDoctorDb.doc(`users/${newDoctorId}`).update({ role: 'admin' }));
    record('doctor cannot self-approve or change own role to admin', true);
  } catch (e) { record('doctor cannot self-approve or change own role to admin', false, e.message); }

  try {
    const batch = newDoctorDb.batch();
    batch.set(newDoctorDb.doc('users/someone-else'), {
      uid: 'someone-else', fullName: 'Impersonator', email: 'x@example.com', phone: '123',
      role: 'admin', verified: false, createdAt: now, updatedAt: now,
    });
    await assertFails(batch.commit());
    record('new account cannot register as admin or write a different UID', true);
  } catch (e) { record('new account cannot register as admin or write a different UID', false, e.message); }

  try {
    await assertFails(patientDb.doc(`doctors/${newDoctorId}`).get());
    record('patients cannot read pending doctor profile', true);
  } catch (e) { record('patients cannot read pending doctor profile', false, e.message); }

  try {
    const newPatientId = 'patient-register-001';
    const newPatientDb = env.authenticatedContext(newPatientId).firestore();
    await assertSucceeds(newPatientDb.doc(`users/${newPatientId}`).set({
      uid: newPatientId, fullName: 'New Patient', email: 'new-patient@example.com', phone: '+15550002222',
      role: 'patient', verified: false, verificationStatus: '', yearsExperience: 0,
      specialization: '', licenseNumber: '', qualifications: '', bio: '', clinicId: '', clinicName: '',
      city: '', createdAt: now, updatedAt: now,
    }));
    record('patient self-registration remains allowed with the current profile model', true);
  } catch (e) { record('patient self-registration remains allowed with the current profile model', false, e.message); }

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
