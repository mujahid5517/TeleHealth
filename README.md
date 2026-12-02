<<<<<<< HEAD
# TeleHealth

A Firebase-backed telehealth Android app built with Kotlin and Jetpack Compose. The app supports patient and doctor workflows: discovery and appointments, secure video consultation, chat, medical records, vitals, medication reminders, a rule-based symptom checker, nearby facilities, SOS alerts, and notifications.

> **Important:** `app/google-services.json` is a local, gitignored Firebase config. An early device run with a placeholder API key failed with `API key not valid`; a later run with a real project config reached Firebase Auth, but Firestore denied profile writes and self-owned reads. That means the backend rules/functions were **not** deployed to the same project. Replace the config with your own and deploy the backend before any real flow. See [RUN_GUIDE.md](RUN_GUIDE.md).

This project is an application scaffold, not a certified medical device. The symptom checker is informational and must not be used as a diagnosis.

## Implemented features

### Patient
- Email/password registration, login, password reset, and patient/doctor role selection.
- Doctor discovery with specialization/city filtering and doctor detail screens.
- Appointment request, reschedule, and cancellation through Firestore transactions that prevent double booking.
- Video consultation launched from a doctor-confirmed appointment (Jitsi Meet SDK).
- Patient–doctor chat with deterministic conversation IDs and unread counts.
- Personal medical records (notes and PDF/image attachments), vitals, and health-history timeline.
- Medication reminders with WorkManager scheduling, daily rescheduling, periodic sync, and boot recovery.
- Rule-based symptom triage with clear non-diagnostic disclaimers.
- Nearby hospitals/clinics/pharmacies on Google Maps with Fused Location and optional geofences.
- SOS alert creation with emergency contacts, location link, notification fan-out, and optional SMS.
- In-app notification center and FCM push messages with deep links.
- Light/dark Material 3 theme with loading, empty, error, and success states.

### Doctor
- Doctor registration with `verified = false` and `active = false` until approved by an administrator.
- Availability-slot management.
- Appointment confirmation/completion through Cloud Functions that generate random meeting room IDs server-side and notify the patient.
- Chat with patients.
- Access to patient records only through explicit patient authorization or a confirmed/completed appointment.
- Cannot delete patient-owned medical records.

## Architecture

```text
app/src/main/java/com/jetbase/telehealth/
  data/         Config, models, utilities, symptom engine, repository interface and Firebase implementation
  ui/           Compose screens, reusable components, navigation host, theme
  services/     Notifications, FCM service, geofencing/location, SOS service
  reminders/    WorkManager workers and boot receiver
  health/       Health Connect manager
  MainActivity.kt, TeleHealthApp.kt, ThemeController.kt
functions/      Cloud Functions, security-rule deployment assets, demo seed script
firebase.json, firestore.rules, storage.rules, firestore.indexes.json
```

MVVM + repository is used throughout. **All Firebase Auth, Firestore, Storage, Functions, and Messaging operations are confined to `data/Repo.kt`**; UI code never imports Firebase SDKs. WorkManager and Android services call the same repository abstraction.

## Security model

- Firestore and Storage rules enforce ownership and role checks; privileged transitions run in Cloud Functions with the Admin SDK.
- Doctor verification/revocation is admin-only. Role and verification fields cannot be escalated by client updates.
- Meeting room IDs are generated with `crypto.randomBytes(16)` on the server, stored only on the appointment, and omitted from callable responses and push payloads.
- Confirm and complete transitions are server-only; a client cannot self-confirm a consultation or skip verification checks.
- Appointment writes use transactions with availability-slot conflict checks; cross-participant appointment notifications are restricted to approved titles and a referenced appointment.
- A server-side trigger is the only writer of each doctor's open-slot count, including booking/cancel/reschedule paths that clients cannot write directly.
- Medical records are owned by the patient. Doctor access requires `users/{patientId}/doctorAuthorizations/{doctorId}` or a real confirmed/completed appointment; doctors cannot delete patient records.
- Chat conversations use the deterministic ID `${patientId}_${doctorId}`, allowing participant-only rules without queries.
- No secrets are committed. `app/google-services.json` is gitignored, Maps keys come from a local Gradle property, and the Jitsi URL is a public default that can be overridden locally.

## Requirements

- Android Studio with Android SDK 35 and JDK 17 (the project was built with Android Studio's JBR).
- `minSdk = 26`, Kotlin 2.2.10, Gradle 9.6.0, AGP 9.5.3.
- A Firebase project with Authentication (Email/Password), Firestore, Cloud Storage, Cloud Messaging, and Cloud Functions enabled.
- A Google Maps Android API key.
- Node.js 20 and Firebase CLI for backend deployment/seed scripts.

## Quick start

1. Follow [RUN_GUIDE.md](RUN_GUIDE.md) to create the Firebase project, replace `app/google-services.json`, set the Maps key, and deploy rules/indexes/functions.
2. Open the root folder in Android Studio, let Gradle sync, then run the `app` configuration on a device or emulator.
3. Register a patient account and a doctor account. Approve the doctor through the admin-only callable (no admin UI is shipped by design).

## Verification status

The following commands were run successfully in this workspace:

| Command | Result |
| --- | --- |
| `.\gradlew.bat compileDebugKotlin --console=plain --no-daemon` | PASS |
| `.\gradlew.bat testDebugUnitTest --console=plain --no-daemon` | PASS — 38 JVM tests (37 new + template test), 0 failures |
| `.\gradlew.bat lintDebug --console=plain --no-daemon` | PASS — 0 errors (63 advisory warnings) |
| `.\gradlew.bat assembleDebug --console=plain --no-daemon` | PASS |
| `node --check functions/index.js` and `node --check functions/seed.js` | PASS |
| `firestore.indexes.json` and `firebase.json` JSON parse | PASS |
| `npm test` in `rules-tests/` (Firestore emulator) | PASS - includes registration and verification rule checks |

**Not verified:** real Firebase project deployment, Cloud Function deployment, FCM delivery, Jitsi calls, Health Connect synchronization, Maps rendering, and SMS delivery. Firestore security-rule enforcement for appointments was verified in the local emulator, not against the live project.

**Device observation (2026-11-28):** Firebase Auth initialized and an account was created, but Firestore returned `PERMISSION_DENIED` for `users/{uid}` writes and for self-owned `appointments`, `notifications`, `medications`, and `vital_readings` listeners. The checked-in rules allow those self-owned operations (the patient and doctor appointment queries are proven by `rules-tests/`), so the deployed rules on project `telehealth-1980a` are stale or default-deny. The emulator also exposed a separate local rules bug: `getAfter(path).exists` is invalid Rules syntax and broke booking transactions; it was replaced with `existsAfter(path)`. Listener failures are now non-fatal (empty data plus a retryable error banner), and doctor signup now atomically creates both UID-matched profiles while retaining the Auth account with an explicit retry if Firestore denies profile creation. A full sign-in/home flow is still unverified until the corrected rules are deployed to the same project used by `google-services.json`.

## Known limitations

- Use a real, project-matched `app/google-services.json` (gitignored) before any runtime test; a stale or placeholder config fails Firebase Auth or targets the wrong project.
- Maps will not render without a valid `mapsApiKey` supplied as a local Gradle property.
- `functions/seed.js` creates sample doctor/clinic **documents only**; it does not create Auth accounts, passwords, appointments, messages, or medical records.
- SOS requires SMS permission and device/carrier support; the built-in SMS path was not runtime-tested.
- Health Connect requires the Health Connect app and runtime permissions.
- The default Jitsi server is the public `https://meet.jit.si`; production deployments should use a private server and appropriate authentication.
- No CI pipeline or instrumented UI tests are included in this scaffold.
=======
# TeleHealth
>>>>>>> ba47f8fa87f8732ca759d03fa35f5454be70ad82
