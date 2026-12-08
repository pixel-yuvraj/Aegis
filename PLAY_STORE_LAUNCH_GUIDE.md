# Google Play Console Launch & Submission Guide for Aegis

This guide contains exact copy-paste information for filling out the Google Play Console submission forms (**App Access**, **Data Safety**, **Privacy Policy**, and **Account Deletion**) meeting all 2026 Google Play Developer Program Policies.

---

## 1. Live Privacy Policy & Terms URLs (Hosted on Your Relay Server)

Your Aegis Ktor relay server is successfully deployed on Render and automatically serves the required compliance pages:
- **Privacy Policy URL:** `https://aegis-relay-xiu7.onrender.com/privacy`
- **Terms & Conditions URL:** `https://aegis-relay-xiu7.onrender.com/terms`

*(Copy and paste these exact HTTPS links directly into the Google Play Console).*

---

## 2. In-App Prominent Disclosure & Consent

Google Play policy mandates that users are shown a prominent disclosure and consent before account registration:
- **In-App Location:** [AuthScreens.kt](file:///C:/Users/Lenovo/AndroidStudioProjects/Aegis/shared/src/commonMain/kotlin/com/aegis/app/ui/screens/AuthScreens.kt) (`RegisterScreen`)
- **Displayed Notice:** `"By continuing, you agree to Aegis's Terms & Privacy Policy"` where both **Terms** and **Privacy Policy** are clickable links opening the live web pages (`https://aegis-relay-xiu7.onrender.com/terms` and `https://aegis-relay-xiu7.onrender.com/privacy`).

---

## 3. App Access (Reviewer Demo Credentials)

Google Play reviewers require working login credentials to test your app during automated and manual review.

**Where in Play Console:** *Policy > App Content > App Access*

- **Option Selected:** *All or some functionality is restricted*
- **Add Credentials:**
  - **Instruction Name:** `Reviewer Access`
  - **Username / Phone:** `9999999999` (or `+91 9999999999`)
  - **Password:** `AegisReviewer2026!`
  - **Any other instructions:** `Enter phone number 9999999999 and password AegisReviewer2026! on the Unlock screen. No SMS OTP is needed; this demo account is pre-provisioned on the server.`

---

## 4. Data Safety Questionnaire Answers

**Where in Play Console:** *Policy > App Content > Data Safety*

### Overview Questions:
- **Does your app collect or share any of the required user data types?** `Yes`
- **Is all of the user data collected by your app encrypted in transit?** `Yes`
- **Do you provide a way for users to request that their data be deleted?** `Yes`

### Data Types Selected:

#### 1. Personal Info -> Phone Number
- **Collected?** `Yes`
- **Shared?** `No` (0 third-party sharing)
- **Is this data processed ephemerally?** `No`
- **Is this data required or optional?** `Required`
- **Purposes:** `Account management`

#### 2. Messages -> Other In-App Messages
- **Collected?** `Yes` (Stored encrypted at rest on relay server until delivered)
- **Shared?** `No` (0 third-party sharing)
- **Is this data processed ephemerally?** `No`
- **Is this data required or optional?** `Required`
- **Purposes:** `App functionality`

---

## 5. Account Deletion Disclosure

**Where in Play Console:** *Policy > App Content > Account Deletion*

- **Does your app allow users to create an account?** `Yes`
- **Can users request account deletion within the app?** `Yes` (Users can delete their account permanently under `Settings > Sign Out / Delete Account`).
- **Account Deletion Request URL:** `https://aegis-relay-xiu7.onrender.com/privacy`

---

## 6. Building and Uploading the Release App Bundle (`.aab`)

To build the optimized production Android App Bundle for Google Play Store upload:

```bash
./gradlew :androidApp:bundleRelease
```

- **Output File Path:**
  `androidApp/build/outputs/bundle/release/androidApp-release.aab`
