'use strict';

/**
 * Standalone demo seed script. Run with: node functions/seed.js
 *
 * Safety rules:
 * - Requires GOOGLE_APPLICATION_CREDENTIALS (a service account JSON file).
 * - Runs against the Firestore emulator when FIRESTORE_EMULATOR_HOST is set;
 *   a real project is touched only with ALLOW_REAL_PROJECT_SEED=true.
 * - Seeds deterministic demo IDs only when the documents do not yet exist.
 * - Never creates Auth accounts, passwords, API keys, appointments, chat
 *   messages, or medical records. Demo email addresses use the reserved
 *   `.invalid` domain so they cannot be mistaken for real accounts.
 */

const admin = require('firebase-admin');

function fail(message) {
  console.error(message);
  process.exit(1);
}

if (!process.env.GOOGLE_APPLICATION_CREDENTIALS) {
  fail('GOOGLE_APPLICATION_CREDENTIALS must point to a service account JSON file.');
}

const usingEmulator = Boolean(process.env.FIRESTORE_EMULATOR_HOST);
const allowRealProject = process.env.ALLOW_REAL_PROJECT_SEED === 'true';
if (!usingEmulator && !allowRealProject) {
  fail('Refusing to seed a real project. Set FIRESTORE_EMULATOR_HOST or ALLOW_REAL_PROJECT_SEED=true.');
}

admin.initializeApp({ credential: admin.credential.applicationDefault() });
const db = admin.firestore();

// Fixed timestamp keeps repeated demo runs idempotent and diff-friendly.
const SEEDED_AT = 1700000000000;

const DEMO_DOCTORS = [
  {
    uid: 'demo-doctor-1',
    fullName: 'Dr. Amara Okafor',
    email: 'amara.okafor@demo.invalid',
    licenseNumber: 'DEMO-MD-001',
    specialization: 'General Practice',
    qualifications: 'MBBS, Family Medicine',
    bio: 'General practice and preventive care.',
    fee: 25,
    city: 'Lagos',
    clinicId: 'demo-clinic-1',
    clinicName: 'Central Care Hospital',
    latitude: 6.5244,
    longitude: 3.3792
  },
  {
    uid: 'demo-doctor-2',
    fullName: 'Dr. Noah Bennett',
    email: 'noah.bennett@demo.invalid',
    licenseNumber: 'DEMO-MD-002',
    specialization: 'Cardiology',
    qualifications: 'MD, Cardiology',
    bio: 'Heart health, blood pressure and arrhythmia care.',
    fee: 40,
    city: 'Abuja',
    clinicId: 'demo-clinic-2',
    clinicName: 'Northside Heart Clinic',
    latitude: 9.0765,
    longitude: 7.3986
  },
  {
    uid: 'demo-doctor-3',
    fullName: 'Dr. Sofia Reyes',
    email: 'sofia.reyes@demo.invalid',
    licenseNumber: 'DEMO-MD-003',
    specialization: 'Dermatology',
    qualifications: 'MD, Dermatology',
    bio: 'Skin, hair and nail conditions.',
    fee: 35,
    city: 'Nairobi',
    clinicId: 'demo-clinic-3',
    clinicName: 'Riverside Medical Center',
    latitude: -1.2921,
    longitude: 36.8219
  }
];

const DEMO_CLINICS = [
  {
    id: 'demo-clinic-1', name: 'Central Care Hospital', type: 'hospital',
    address: '1 Demo Street, Lagos', phone: '+000 000 0001',
    latitude: 6.5244, longitude: 3.3792, openHours: 'Mon-Sun, 08:00-20:00'
  },
  {
    id: 'demo-clinic-2', name: 'Northside Heart Clinic', type: 'clinic',
    address: '2 Demo Street, Abuja', phone: '+000 000 0002',
    latitude: 9.0765, longitude: 7.3986, openHours: 'Mon-Fri, 09:00-18:00'
  },
  {
    id: 'demo-clinic-3', name: 'Riverside Medical Center', type: 'hospital',
    address: '3 Demo Street, Nairobi', phone: '+000 000 0003',
    latitude: -1.2921, longitude: 36.8219, openHours: 'Mon-Sat, 07:00-19:00'
  },
  {
    id: 'demo-clinic-4', name: 'Green Pharmacy', type: 'pharmacy',
    address: '4 Demo Street, Lagos', phone: '+000 000 0004',
    latitude: 6.5101, longitude: 3.3819, openHours: 'Daily, 08:00-22:00'
  },
  {
    id: 'demo-clinic-5', name: 'Hillside Family Clinic', type: 'clinic',
    address: '5 Demo Street, Abuja', phone: '+000 000 0005',
    latitude: 9.0583, longitude: 7.4864, openHours: 'Mon-Sat, 08:00-17:00'
  },
  {
    id: 'demo-clinic-6', name: 'Sunrise Pharmacy', type: 'pharmacy',
    address: '6 Demo Street, Nairobi', phone: '+000 000 0006',
    latitude: -1.2860, longitude: 36.8172, openHours: 'Daily, 07:00-23:00'
  }
];

function doctorUserDoc(doctor) {
  return {
    uid: doctor.uid,
    fullName: doctor.fullName,
    email: doctor.email,
    phone: '',
    role: 'doctor',
    verified: true,
    specialization: doctor.specialization,
    licenseNumber: doctor.licenseNumber,
    qualifications: doctor.qualifications,
    bio: doctor.bio,
    clinicId: doctor.clinicId,
    city: doctor.city,
    createdAt: SEEDED_AT,
    updatedAt: SEEDED_AT
  };
}

function doctorProfileDoc(doctor) {
  return {
    uid: doctor.uid,
    name: doctor.fullName,
    specialization: doctor.specialization,
    qualifications: doctor.qualifications,
    bio: doctor.bio,
    fee: doctor.fee,
    rating: 0,
    reviewCount: 0,
    clinicId: doctor.clinicId,
    clinicName: doctor.clinicName,
    city: doctor.city,
    latitude: doctor.latitude,
    longitude: doctor.longitude,
    verified: true,
    active: true,
    availableSlots: 0,
    photoUrl: '',
    createdAt: SEEDED_AT
  };
}

function clinicDoc(clinic) {
  return {
    name: clinic.name,
    type: clinic.type,
    address: clinic.address,
    phone: clinic.phone,
    latitude: clinic.latitude,
    longitude: clinic.longitude,
    openHours: clinic.openHours
  };
}

async function seed() {
  const created = [];
  const skipped = [];
  let batch = db.batch();
  let pending = 0;

  async function addIfMissing(ref, data, label) {
    const snapshot = await ref.get();
    if (snapshot.exists) {
      skipped.push(label);
      return;
    }
    batch.set(ref, data);
    pending += 1;
    created.push(label);
    if (pending >= 400) {
      await batch.commit();
      batch = db.batch();
      pending = 0;
    }
  }

  for (const doctor of DEMO_DOCTORS) {
    await addIfMissing(db.collection('users').doc(doctor.uid), doctorUserDoc(doctor),
      `users/${doctor.uid}`);
    await addIfMissing(db.collection('doctors').doc(doctor.uid), doctorProfileDoc(doctor),
      `doctors/${doctor.uid}`);
  }

  for (const clinic of DEMO_CLINICS) {
    await addIfMissing(db.collection('clinics').doc(clinic.id), clinicDoc(clinic),
      `clinics/${clinic.id}`);
  }

  if (process.env.DEMO_SEED_PATIENT === 'true') {
    await addIfMissing(db.collection('users').doc('demo-patient-1'), {
      uid: 'demo-patient-1',
      fullName: 'Demo Patient',
      email: 'demo.patient@demo.invalid',
      phone: '',
      role: 'patient',
      verified: false,
      bio: '',
      city: 'Lagos',
      createdAt: SEEDED_AT,
      updatedAt: SEEDED_AT
    }, 'users/demo-patient-1');
  } else {
    console.log('Demo patient skipped (set DEMO_SEED_PATIENT=true to create a profile).');
  }

  if (pending > 0) await batch.commit();

  console.log(`Created ${created.length} document(s):`);
  created.forEach((label) => console.log(`  + ${label}`));
  console.log(`Skipped ${skipped.length} existing document(s):`);
  skipped.forEach((label) => console.log(`  = ${label}`));
  console.log(usingEmulator
    ? 'Seeded the Firestore emulator.'
    : 'Seeded the real project (ALLOW_REAL_PROJECT_SEED=true).');
}

seed()
  .then(() => admin.app().delete())
  .catch((error) => {
    // Never print document contents here; an error code is enough.
    console.error('Seeding failed:', error && error.code ? error.code : 'unknown error');
    process.exitCode = 1;
  });
