# AquaIntel IoT v13.0 — Email & Password Login + Google Sign-In Plan

## Summary
Add native Firebase Email & Password authentication (with password visibility toggle and Forgot Password email reset) alongside the existing Credential Manager Google Sign-In flow. Users will be able to sign in directly with their Firebase IoT account from either the **Settings → Dual-Transport & Cloud Sync** card or an Obsidian Glass **Cloud Sign-In Modal** triggered from the Dashboard.

## User Review & Critical Decisions
The plan reflects your confirmed preferences:
- **Placement**: Inline Email & Password sign-in form inside the **Settings → Cloud Sync** card, plus a **Cloud Sign-In Modal** launched directly when tapping "Sign In to Cloud" on the Dashboard.
- **Co-existence with Google Sign-In**: Both **Email & Password** and **Sign in with Google** (via Jetpack Credential Manager) remain first-class sign-in options side by side.
- **Account Actions**: Includes **Sign In** and **Forgot Password** reset link only (no in-app public self-registration, keeping device access restricted to accounts you manage in Firebase Console).

> [!NOTE]
> Make sure the **Email/Password** sign-in provider remains enabled in your Firebase Console (**Authentication → Sign-in method → Email/Password**) for the project—your existing IoT account (`iottank@test.lk`) will then sign in directly and share the exact same Firestore device permissions as your ESP32.

---

## 1. Overview & Core Concept
Currently, the mobile app only exposes Google Sign-In, preventing operators from logging in with their Firebase Email & Password IoT account. Adding a unified authentication panel lets you sign in with either Email & Password or Google, reset a forgotten password via Firebase's built-in email reset flow, and immediately connect to the named Firestore database (`devices/{deviceId}/live/...`) with zero duplicate state or permission races.

---

## 2. User Experience & Visual Design
Preserves the **Obsidian Glassmorphism** theme (`#000000` OLED canvas, translucent dark-slate surfaces, `#00D4FF` cyan primary CTA, `#8B5CF6` purple accents, `#EF4444` inline validation errors, 48 dp minimum touch targets):

- **Reusable Obsidian Glass Cloud Sign-In Form**:
  - **Email Input**: Outlined dark-glass text field (`KeyboardType.Email`, `ImeAction.Next`, leading mail icon) with trimmed input validation.
  - **Password Input**: Outlined dark-glass text field (`KeyboardType.Password`, `ImeAction.Done`) with an accessible show/hide eye icon toggle (`48 dp` tap target).
  - **Forgot Password Action**: Compact right-aligned text button that validates the entered email and triggers a Firebase password reset email with clear confirmation feedback.
  - **Primary "Sign In with Email" Button**: Full-width luminous cyan button (`48 dp+` height) displaying an inline loading spinner while authenticating and disabling duplicate taps.
  - **Inline Error Banner**: Displays clear, human-readable messages for invalid credentials, malformed email, or network failures directly inside the form.
  - **"OR" Divider + "Sign in with Google" Button**: Outlined obsidian glass button preserving the full Jetpack Credential Manager Google Sign-In flow.
- **Dashboard Sign-In Modal**:
  - When signed out in Cloud Sync mode, tapping **"Sign In to Cloud"** on the Dashboard's Smart Advisor card opens a centered Obsidian Glass dialog hosting the unified Email & Password + Google Sign-In form, automatically dismissing on successful sign-in.
- **Settings Cloud Sync Card**:
  - Replaces the single Google button (when signed out) with the same unified Email & Password + Google Sign-In panel; once signed in, continues displaying the active account badge (email / display name / UID) and **Sign Out** button.

---

## 3. Key Product Decisions & Trade-Offs

| Decision | Choice | Why & Trade-Off |
| :--- | :--- | :--- |
| **Shared Auth Panel Component** | Single reusable composable used in both Settings and the Dashboard modal | Guarantees consistent validation, loading states, error handling, and Obsidian Glass styling with zero duplicated form logic. |
| **Sign In & Forgot Password Only** | Omit public "Create Account" UI | Matches IoT SCADA security expectations—accounts are controlled by you in Firebase Console rather than allowing open sign-ups. |
| **Zero Hardcoded Credentials** | User enters email/password interactively (no pre-filled secrets in app code) | Keeps passwords out of the compiled APK and repository while still letting Android Autofill/password managers save them securely on device. |
| **Safe Sign-Out & Account Switching** | Detach Firestore listeners inside `NonCancellable` before clearing Credential Manager state and calling `Firebase.auth.signOut()` | Prevents transient `PERMISSION_DENIED` races when switching between Email/Password and Google accounts. |

---

## 4. Technical Architecture & Data Strategy

### Authentication & Firestore Connection Flow

```
┌──────────────────────────────────────────────────────────────────────┐
│                      User Entry Points (UI)                          │
│  ┌──────────────────────────────┐  ┌──────────────────────────────┐  │
│  │ Dashboard Smart Advisor Card │  │ Settings -> Cloud Sync Card  │  │
│  │ ("Sign In to Cloud" -> Modal)│  │ (Inline Auth Panel)          │  │
│  └──────────────┬───────────────┘  └──────────────┬───────────────┘  │
└─────────────────┼─────────────────────────────────┼──────────────────┘
                  └───────────────┬─────────────────┘
                                  v
┌──────────────────────────────────────────────────────────────────────┐
│            Unified Obsidian Glass CloudSignInPanel                   │
│  • Email + Masked Password Input (with Eye Toggle & Validation)      │
│  • Sign In (Firebase Auth)  |  Forgot Password (Reset Email)         │
│  • Sign in with Google (Jetpack Credential Manager)                  │
└─────────────────┬─────────────────────────────────┬──────────────────┘
                  v                                 v
┌──────────────────────────────────┐  ┌────────────────────────────────┐
│ Firebase Auth Email/Password API │  │ Credential Manager + Google ID │
│ (signIn + sendPasswordResetEmail)│  │ (GetSignInWithGoogleOption)    │
└─────────────────┬────────────────┘  └────────────────┬───────────────┘
                  └───────────────┬────────────────────┘
                                  v
┌──────────────────────────────────────────────────────────────────────┐
│             Firebase.auth.authStateFlow() -> ViewModel               │
│  • Updates CloudAuthUser (uid, email, displayName)                   │
│  • Connects named Firestore DB (R.string.firestore_database_id)      │
│  • Syncs FCM token & updates live ESP32 PairingDiagnostics           │
└──────────────────────────────────────────────────────────────────────┘
```

### Security & Verification Safeguards
- **No Hardcoded Secrets**: Passwords are never stored or embedded in Kotlin source code or preferences; authentication tokens are managed exclusively by Firebase Auth's encrypted on-device storage.
- **Validated Inputs & Clean Error Boundaries**: Email format and non-empty password checks run before network calls; Firebase Auth exceptions map to clear user-facing errors without leaking raw internal stack traces, and pure coroutine cancellations are always re-thrown.
- **Scoped Firestore Access & Parity**: Once authenticated via either provider, all reads/writes continue targeting the named Firestore database (`R.string.firestore_database_id`) with existing `ownerUid` / `authorizedUids` security rules unchanged, and unit tests will verify email/password input validation and error mapping alongside full build compilation.
