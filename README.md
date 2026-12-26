# AtAGlance

A Pixel-seamless Android home-screen widget combining **Google Weather / Open-Meteo**, **Outlook Calendar meeting countdowns & 1-tap Join**, an **ADHD-friendly overdue task nag pill** (with animated lava-lamp & breathing-glow styles), **Pixel Watch battery & charged/left-behind alerts**, **Sleep Quality / Sleep Apnea overnight SpO2 & awakenings recap via Health Connect**, **daily step nudges**, a **daily anchor chip**, and **1-tap `+` Brain Dump & ✦ Gemini Live** actions.

## Features

- **Pixel-Native Transparent UI (`RemoteViews`):** Crisp shadowed typography floating directly over your wallpaper, with two placement modes:
  - **Below Pixel Date** (stock Pixel Launcher — hides the duplicate date line so it blends right underneath Google's unremovable top date).
  - **Top Row** (Lawnchair, Nova, Niagara, Smart Launcher).
- **ADHD Overdue Task Nag Pill:** Shows live `overdue · today` counts in three visual modes (**Lava Blobs**, **Breathing Glow**, **Clean High-Contrast Pill**) and hides completely when you're all caught up. Tapping opens a transparent **Quick Clear** bottom sheet right above your home screen.
- **Pixel Watch Phone-Side Alerts (No Watch App Required):**
  - Tracks **Pixel Watch (`⌚`)** and **earbuds (`🎧`)** batteries separately (`⌚ 74% · 🎧 84%`).
  - Elevates a **low-battery warning** (`🪫 Pixel Watch 18% · Charge soon`) below your chosen threshold.
  - Mirrors Pixel Watch's *"Fully charged"* notification as **`⌚ Watch 100% · Put it back on`** so you don't leave it on the charger.
  - Optional **`⌚ Left Pixel Watch behind?`** alert on unexpected Bluetooth disconnect.
- **Sleep Quality & Sleep Apnea Morning Recap (Health Connect):**
  - Reads Pixel Watch / Fitbit overnight `SleepSessionRecord` (duration, awake time, number of awakenings, Deep & REM), `OxygenSaturationRecord` (**Avg & Min SpO2 %**), and `RespiratoryRateRecord` locally on-device.
  - Surfaces a morning recap card on the widget (`😴 Sleep 7h 18m · SpO2 95% (min 91%)`), automatically highlighting low overnight SpO2 dips (`< 90%`) with `⚠️`, plus a full breakdown card inside the companion app.
- **Daily Steps & Afternoon Movement Nudge (Health Connect):** Shows step progress and nudges after 2 PM if you're below 50% of your daily goal.
- **Zero-Friction Brain Dump (`+`):** 1-tap translucent sheet to capture a task for Today, Tomorrow, or Urgent without leaving your home screen.
- **Outlook Calendar + 1-Tap Join:** Reads Android's synced Outlook calendar (`CalendarContract`) and automatically extracts Teams, Zoom, Google Meet, and Webex links into a 1-tap **Join** chip. Includes an optional `NotificationListenerService` mirror for corporate Intune/MDM-restricted Outlook accounts.
- **Weather + Rain Alerts:** Works out of the box with zero-key **Open-Meteo**, or switch to **Google Maps Platform Weather API** (10,000 free calls/month) in Settings.
- **Daily Anchor Chip & Gemini Live:** Customizable daily check-off chip (e.g., `○ Meds`) and 1-tap **✦ Gemini Live** button.

## Build & Install

```bash
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Open **AtAGlance** on your Pixel, tap **Add Widget to Pixel Home Screen**, grant Health Connect, Bluetooth, Notification Mirror, Calendar, and Location permissions, ensure **Fitbit → Health Connect** sync is enabled for overnight sleep/SpO2, and flip off **Preview Demo Data** when you're ready for live data.

## Google Tasks Sign-In & Stable CI Keystore Setup

Google Play Services verifies the app's package name (`com.ataglance.widget`) and APK signing SHA-1 against an Android OAuth 2.0 Client ID in Google Cloud Console.

1. **Keep a stable SHA-1 in GitHub Actions (optional, recommended):**
   Generate a keystore once (or reuse your local `~/.android/debug.keystore`):
   ```bash
   keytool -genkey -v -keystore ataglance-debug.keystore \
     -storepass android -alias androiddebugkey -keypass android \
     -keyalg RSA -keysize 2048 -validity 10000 \
     -dname "CN=Android Debug,O=Android,C=US"
   base64 -i ataglance-debug.keystore | tr -d '\n'
   ```
   Add the base64 output as the repository secret **`ANDROID_KEYSTORE_BASE64`** (and optionally `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD` if using custom credentials). If `ANDROID_KEYSTORE_BASE64` is not set, CI falls back cleanly to Gradle's default ephemeral debug keystore.
2. **Register the SHA-1 in Google Cloud Console:**
   - Enable the **Google Tasks API**.
   - Under **Google Auth Platform → Audience**, add your Google account as a **Test user** (scope: `https://www.googleapis.com/auth/tasks`).
   - Under **Clients → Create client → Android**, enter package `com.ataglance.widget` and the **SHA-1** shown in the app's **Google Tasks Sync → OAuth App Fingerprint** card (or printed in the GitHub Actions job summary).

