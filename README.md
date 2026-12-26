# AtAGlance

A Pixel-seamless Android home-screen widget combining **Google Weather / Open-Meteo**, **Outlook Calendar meeting countdowns & 1-tap Join**, an **ADHD-friendly overdue task nag pill** (with animated lava-lamp & breathing-glow styles), a **daily anchor chip**, **Bluetooth earbuds battery**, and **1-tap `+` Brain Dump & ✦ Gemini Live** actions.

## Features

- **Pixel-Native Transparent UI (`RemoteViews`):** Crisp shadowed typography floating directly over your wallpaper, with two placement modes:
  - **Below Pixel Date** (stock Pixel Launcher — hides the duplicate date line so it blends right underneath Google's unremovable top date).
  - **Top Row** (Lawnchair, Nova, Niagara, Smart Launcher).
- **ADHD Overdue Task Nag Pill:** Shows live `overdue · today` counts in three visual modes (**Lava Blobs**, **Breathing Glow**, **Clean High-Contrast Pill**) and hides completely when you're all caught up. Tapping opens a transparent **Quick Clear** bottom sheet right above your home screen.
- **Zero-Friction Brain Dump (`+`):** 1-tap translucent sheet to capture a task for Today, Tomorrow, or Urgent without leaving your home screen.
- **Outlook Calendar + 1-Tap Join:** Reads Android's synced Outlook calendar (`CalendarContract`) and automatically extracts Teams, Zoom, Google Meet, and Webex links into a 1-tap **Join** chip. Includes an optional `NotificationListenerService` mirror for corporate Intune/MDM-restricted Outlook accounts.
- **Weather + Rain Alerts:** Works out of the box with zero-key **Open-Meteo**, or switch to **Google Maps Platform Weather API** (10,000 free calls/month) in Settings.
- **Daily Anchor Chip:** A customizable daily chip (e.g., `○ Meds`) that stays visible during its active window until tapped once for the day.
- **Bluetooth Battery & Gemini Live:** Surfaces connected earbuds/headphones battery `%` and pins a 1-tap **✦ Gemini Live** quick button.

## Build & Install

```bash
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Open **AtAGlance** on your phone, tap **Add Widget to Pixel Home Screen**, grant the permissions you want (Location, Calendar, Bluetooth, and optionally Outlook Notification Mirror), and flip off **Preview Demo Data** whenever you're ready for live data.
