# LAZ AI — Smart Personal AI Robot Assistant

LAZ AI is a native Android personal robot assistant built with **Kotlin**, **Jetpack Compose**, **Material 3**, **Firebase AI Logic (Gemini)**, **Firebase App Check**, **Firebase Auth (Google Sign-In)**, **Cloud Firestore**, **CameraX**, and an **on-device 16kHz PCM wake-word engine ("Hey LAZ")**.

## Key Features

- **Animated LAZ Robot Face**: Dark navy/black visor with glowing cyan eyes, blue-purple borders, smooth blinking, idle glances, hand-following eye tracking, and mood states (`IDLE`, `LISTENING`, `THINKING`, `SPEAKING`, `HAPPY`, `ERROR`).
- **Normal App Mode**: Text chat + voice recognition + Text-to-Speech, quick bilingual command chips, language selector, front-camera hand tracking, synced conversation history, and settings.
- **Background Voice Assistant Mode**: Android 14+ `foregroundServiceType="microphone"` foreground service with persistent notification, Stop Assistant & Tap-to-Listen actions, and an on-device VAD + MFCC + DTW wake-word detector for **"Hey LAZ"**.
- **Bilingual Hindi, English & Hinglish**: Automatic detection of English, Devanagari Hindi, and Hinglish plus manual mode selection.
- **Phone Control Intents**: Open YouTube, Chrome, Calculator, Settings, Camera, Maps, Clock, Play Store, installed apps, Google Search, Media Volume adjustments, and Flashlight torch control (with confirmation prompts before sensitive actions).
- **Front-Camera Hand Tracking**: On-device YCbCr skin/motion tracking via CameraX `ImageAnalysis`—moves LAZ's eyes with your hand and recognizes Open Palm, Thumbs Up, and Left/Right gestures.

## Requirements & Setup

1. Open the project in **Android Studio** (AGP 9.x / JDK 11+ / Compile SDK 36).
2. Ensure `app/google-services.json` and `app/src/main/res/values/firebase_applet_config.xml` are present from Firebase provisioning.
3. No `GEMINI_API_KEY` is needed; Gemini calls route through **Firebase AI Logic** and **Firebase App Check**.

## Build an Installable APK

```bash
# Debug APK
./gradlew :app:assembleDebug
# Output: app/build/outputs/apk/debug/app-debug.apk

# Release APK (with release signing env vars configured)
./gradlew :app:assembleRelease
```
