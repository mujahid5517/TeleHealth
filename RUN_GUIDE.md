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

## 6. Initialize the first Super Admin

Administrator access is authorized by the Firebase Authentication custom claim `admin: true`. Editing a Firestore role field does not grant administrator privileges. There is no public administrator registration in the Android app.

The designated initial Super Admin UID is configured in `functions/bootstrap-config.js` as `fU9MUwHcKOMbEIBtH1bYLBiiNQy1`; the target project is `telehealth-1980a`, matching `app/google-services.json`. The UID is an account identifier, not a credential. Initialize it once:

1. Register a normal account in the app or use your existing Firebase Authentication account. This implementation does not choose or promote an account automatically.
2. Confirm the account exists in Firebase Console → Authentication → Users and that its displayed UID matches the configured UID above. The setup script checks the account by UID; it does not use email to identify or promote an account.
3. Install Node.js 20 dependencies with `npm install --prefix functions`. For later deployment, install Firebase CLI, run `firebase login`, and select `telehealth-1980a` with `firebase use --add`.
4. Authenticate a trusted operator environment using Application Default Credentials (`gcloud auth application-default login`) with an identity authorized to update Firebase Auth custom claims and Firestore, or set `GOOGLE_APPLICATION_CREDENTIALS` to a protected service-account file. Never commit that file.
5. Execute the Admin SDK setup script from the project root:

```powershell
npm --prefix functions run bootstrap:admin
```

The script reserves `_system/adminBootstrap`, creates/updates the matching `users/{uid}` admin profile, grants `admin: true` plus `superAdmin: true` via Firebase Admin SDK, and verifies that Auth persisted both claims. The one-time marker cannot be reused for another UID or rerun after completion. A same-UID retry is permitted only if the process was interrupted before completion. No Android callable accepts a UID for promotion.
6. Sign out and back in (or force-refresh the ID token). Confirm the Firebase Auth user's custom claims show `admin: true`; do not treat the Firestore role field as proof of authorization. Remove any temporary credential file according to your organization's credential handling policy.
7. Deploy the current rules and functions with `firebase deploy --only firestore:rules,firestore:indexes,storage,functions`. Existing installations must deploy these rules/functions before administrator operations will work.

If the initial operator account is unavailable, do not manually alter `_system/adminBootstrap` or edit a Firestore role to promote another account. Use a controlled Firebase Admin SDK recovery procedure and preserve an audit trail.

Once signed in with the configured claim, the app force-refreshes the ID token and opens the Admin Dashboard. Doctor approvals/rejections are callable server operations, require the claim, update doctor and user status, append an audit record, and notify the doctor. Doctor applicants remain pending and unavailable until a trusted administrator approves them. The bootstrap has not yet been run against the Firebase project in this workspace.

### Authentication diagnostics

The Android client writes structured sign-in stages to the `TeleHealthAuth` Logcat tag. It records the Auth UID, token refresh/admin-claim booleans, collection/document ID and existence, role/status, and Firebase exception code. It does not log passwords, ID tokens, service credentials, or profile contents. To inspect a device after installing the current APK, use:

```powershell
adb logcat -s TeleHealthAuth
```

The account recovery screen now carries the first resolver failure and shows a diagnostic code; Retry performs a fresh token refresh and profile resolution. Profile repairs require the deployed `recoverMyAccountProfile` callable, so deploy current Functions before retrying a missing/malformed profile.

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

At the time this guide was written, compilation, JVM unit tests, lint, and debug APK assembly passed locally, the Node/JSON files passed syntax/parse checks, and the Firestore emulator checks passed in `rules-tests/`. The following were **not** verified: real Firebase project deployment, Cloud Function deployment, FCM delivery, Jitsi calls, Google Maps rendering, Health Connect sync, SMS/SOS delivery, and any production or clinical use. Use a dedicated development project before relying on any feature.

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
4. Sign out and back in (or clear app data) so listeners re-run with the deployed rules. Patient signup removes its Auth account if the user profile write fails. Doctor signup writes `users/{uid}` and `doctors/{uid}` atomically; if Firestore denies that batch, the app keeps the Auth account and offers a profile-save retry rather than hiding the partial registration.
5. After deployment, verify signup, the home screen, and a medication/vitals write on the device. Appointment listeners wait for Auth before attaching; permission errors are logged, shown as a retryable error banner, and never emitted as fake appointment data.
6. Re-run `npm test --prefix rules-tests` after any future rules edit; it covers patient/doctor registration, verification ownership, pending-profile privacy, booking, cancellation/rejection, and server-only confirmation.

### Doctor verification

Doctor registration creates private `users/{uid}` and `doctors/{uid}` profiles with `verificationStatus: PENDING`, `verified: false`, and `active: false`. The Admin Dashboard calls claim-protected Cloud Functions to approve or reject applications. Each decision updates both profiles, writes an administrator audit record, and sends an in-app/push notification when the doctor has a registered FCM token. Pending/rejected doctors remain unavailable and invisible in discovery. Deploy both the Firestore rules and Cloud Functions before testing against Firebase.
