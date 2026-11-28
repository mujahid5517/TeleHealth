# Run guide

This guide covers local build verification, Firebase setup, backend deployment, demo seeding, and the known runtime limitations of this checkout.

## 1. Local prerequisites

Install:

- Android Studio with Android SDK Platform 35 and SDK Tools.
- JDK 17 (Android Studio's embedded JBR is fine).
- Node.js 20 and npm.
- Firebase CLI: `npm install -g firebase-tools`.
- Optional: a Google Cloud service-account JSON for seeding scripts.

The app targets `minSdk = 26`. `local.properties` must point `sdk.dir` at your Android SDK; Android Studio normally creates this automatically.

## 2. Android build verification

From the project root on Windows:

```powershell
.\gradlew.bat compileDebugKotlin --console=plain --no-daemon
.\gradlew.bat testDebugUnitTest --console=plain --no-daemon
.\gradlew.bat lintDebug --console=plain --no-daemon
.\gradlew.bat assembleDebug --console=plain --no-daemon
```

Expected in this checkout:

- Compile: PASS.
- Unit tests: 38 JVM tests, 0 failures.
- Lint: PASS with 0 errors and advisory warnings only.
- Debug APK: generated at `app/build/outputs/apk/debug/app-debug.apk`.

These commands do **not** verify Firebase runtime behavior.

## 3. Firebase project setup

1. Create or select a Firebase project at <https://console.firebase.google.com>.
2. Add an Android app with package name `com.jetbase.telehealth`.
3. Download the generated `google-services.json` and replace `app/google-services.json`.
   - Do not ship a placeholder config: an invalid API key blocks Auth before any Firestore call.
   - The file is gitignored, so your real config will not be committed accidentally.
4. In Firebase console, enable:
   - **Authentication → Sign-in method → Email/Password**.
   - **Cloud Firestore** (create a database; Production mode is fine because rules are deployed separately).
   - **Cloud Storage**.
   - **Cloud Messaging** (FCM).
   - **Cloud Functions** (a Blaze plan may be required).
5. Enable the **Maps SDK for Android** in Google Cloud, create an Android API key, and restrict it to this package name and your debug/release SHA-1 certificates.

## 4. Local configuration properties

Project `gradle.properties` intentionally contains:

```properties
mapsApiKey=
jitsiServerUrl=https://meet.jit.si
```

Set your Maps key in your user-level Gradle properties, not in the repository:

Windows: `%USERPROFILE%\.gradle\gradle.properties`

```properties
mapsApiKey=YOUR_ANDROID_MAPS_API_KEY
# Optional; omit to use the public Jitsi server.
jitsiServerUrl=https://meet.example.com
```

Then sync Gradle in Android Studio. If `mapsApiKey` remains empty, the app builds but Google Maps cannot render tiles.

## 5. Deploy backend rules, indexes, and functions

`firebase.json` points at the checked-in rules and functions source.

```powershell
npm install -g firebase-tools
firebase login
firebase use --add
```

Select the same Firebase project used for `google-services.json`.

Install function dependencies:

```powershell
npm install --prefix functions
```

Verify the appointment rules locally before deploying (14 checks in the Firestore emulator):

```powershell
npm install --prefix rules-tests
npm test --prefix rules-tests
```

Deploy:

```powershell
firebase deploy --only firestore:rules,firestore:indexes,storage,functions
```

Notes:

- Firestore index creation can take several minutes.
- Functions default to `us-central1`.
- `setDoctorVerification`, `revokeDoctorVerification`, `confirmAppointment`, and `completeAppointment` are callable HTTPS functions; meeting-room IDs, verification changes, and completion transitions are server-controlled.
- `recomputeDoctorAvailability` is a Firestore trigger and the only writer of `doctors/{uid}.availableSlots`, keeping it accurate after slot writes, bookings, reschedules, and cancellations.
- Deployed functions use the Admin SDK and intentionally bypass client security rules.
- Never put API keys, service-account JSON, passwords, or patient data in `functions/` source.

## 6. Provision an administrator

The admin callable functions check `users/{uid}.role == 'admin'`. The app does not ship an admin UI, so provision one trusted account manually:

1. Register/sign in a normal user in the app so an Auth user exists.
2. In Firestore, open `users/{that-uid}` and set:

```json
{
  "role": "admin",
  "verified": true,
  "updatedAt": 1700000000000
}
```

Keep the existing `uid`, `fullName`, `email`, and other fields. Do not grant `admin` to test accounts in a production project.

An administrator can then approve/revoke doctors by invoking `setDoctorVerification({ doctorUid: "<uid>" })` or `revokeDoctorVerification({ doctorUid: "<uid>" })` from a trusted authenticated admin client. Self-registered doctors remain `verified = false`, `active = false`, and invisible to the patient directory until approved.

## 7. Demo seed data (optional)

`functions/seed.js` creates only deterministic demo doctor profiles and clinic documents. It creates **no Auth accounts, passwords, appointments, messages, or medical records**, and it skips documents that already exist.

Install dependencies first:

```powershell
npm install --prefix functions
```

For the Firestore emulator:

```powershell
$env:GOOGLE_APPLICATION_CREDENTIALS = "C:\path\to\service-account.json"
$env:FIRESTORE_EMULATOR_HOST = "127.0.0.1:8080"
node functions/seed.js
```

Optionally add `DEMO_SEED_PATIENT=true` to create a demo patient profile document.

For a real project, use only a disposable development project:

```powershell
Remove-Item Env:FIRESTORE_EMULATOR_HOST -ErrorAction SilentlyContinue
$env:ALLOW_REAL_PROJECT_SEED = "true"
$env:GOOGLE_APPLICATION_CREDENTIALS = "C:\path\to\service-account.json"
node functions/seed.js
```

The script refuses to write to a real project unless `ALLOW_REAL_PROJECT_SEED=true` is set.

**Emulator limitation:** this checked-in Android client does not contain Firebase `useEmulator(...)` calls. Seeding the emulator validates the seed script and backend data shape, but the Android app will still connect to the Firebase project named in `google-services.json`. To test app flows against emulators, add debug-only emulator connections locally in `TeleHealthApp.kt`; those changes are intentionally not committed.

## 8. Running the app

1. Open the project root in Android Studio and sync Gradle.
2. Select the `app` run configuration and an API 26+ device/emulator.
3. Grant runtime permissions when prompted: notifications (Android 13+), location, camera/microphone for video, and Health Connect access where used.
4. Register a patient and a doctor. Approve the doctor with the admin callable described above.
5. Doctor creates availability slots; patient requests a slot; doctor confirms the appointment; both participants can open chat and the confirmed video room.

## 9. Security/data notes

- All app-side Firebase access goes through `data/Repo.kt`; do not add Firebase SDK imports to Compose screens.
- Medical attachments must be `image/*` or `application/pdf` and max 10 MB under `users/{uid}/medical/...`.
- Patients own their records. Doctors need an explicit `doctorAuthorizations` document or a confirmed/completed appointment, and cannot delete patient records.
- Appointment and reschedule operations are transactions; do not rewrite them as plain `set()` calls.
- Provide real MIME types when attaching documents; an `application/octet-stream` fallback will be rejected by Storage rules.

## 10. Honest verification boundary

At the time this guide was written, compilation, JVM unit tests, lint, and debug APK assembly passed locally, the Node/JSON files passed syntax/parse checks, and 14 appointment security-rule checks passed in the Firestore emulator (`rules-tests/`). The following were **not** verified: real Firebase project deployment, Cloud Function deployment, FCM delivery, Jitsi calls, Google Maps rendering, Health Connect sync, SMS/SOS delivery, and any production or clinical use. Use a dedicated development project before relying on any feature.

## 11. Runtime troubleshooting: `PERMISSION_DENIED`

A device run against `telehealth-1980a` created an Auth account but then logged denials for `users/{uid}` writes and self-owned appointment, notification, medication, and vital-reading listeners. The local `firestore.rules` grant those operations to the signed-in owner: `rules-tests/` proves that both `whereEqualTo("patientId", uid)` and `whereEqualTo("doctorId", uid)` queries are allowed. The denial on the device therefore indicates stale or default-deny rules on the deployed project, not a bad query in the app.

The emulator also caught a separate local defect: `getAfter(path).exists` is not valid Firestore Rules syntax. It caused booking/cancel/reschedule transactions to fail with `PERMISSION_DENIED`. All three occurrences were replaced with the valid `existsAfter(path)` function.

1. Confirm the `project_info.project_id` in `app/google-services.json` matches the Firebase project where you deploy rules. An invalid API key in that file causes Auth to fail before any Firestore call.
2. In this folder, select that project and deploy the rules (the CLI requires an interactive Google login, which is not available in this workspace):

   ```powershell
   npx firebase-tools login
   npx firebase-tools use --add
   npx firebase-tools deploy --only firestore:rules,firestore:indexes,storage,functions
   ```

3. In the Firebase console, open **Firestore Database → Rules** and confirm **Last published** is recent and the rules contain `allow get: if isSelf(userId)` for `users/{userId}`.
4. Sign out and back in (or clear app data) so listeners re-run with the deployed rules. Failed signups no longer leave orphan Auth accounts: the app deletes the new account when its Firestore profile write fails.
5. After deployment, verify signup, the home screen, and a medication/vitals write on the device. Appointment listeners wait for Auth before attaching; permission errors are logged, shown as a retryable error banner, and never emitted as fake appointment data.
6. Re-run `npm test --prefix rules-tests` after any future rules edit; it covers patient/doctor reads, booking, cancellation/rejection, ownership protection, and server-only confirmation.
