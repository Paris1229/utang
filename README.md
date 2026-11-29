# Utang

Utang is an Android app for tracking money owed to you. Add people and debts, calculate repayment amounts from a repayment term and schedule, and record payments.

## Features

- Keep a list of people and their outstanding balances.
- Calculate simple or compound interest.
- Set a repayment term and payment frequency, including monthly and every 15 days.
- Review a debt's repayment schedule and payment history in a table.
- Choose light or night mode.
- Store debt and payment data locally on the device.

## Build the APK

The project uses Kotlin for the Android interface and C++ for native calculations.

Requirements:

- JDK 17
- Gradle 8.9
- Android SDK platform 35
- Android NDK 28.2.13676358
- CMake 3.22.1

From the project root, build the debug APK:

```shell
gradle assembleDebug
```

The APK is created at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

To install it on a connected Android device or emulator:

```shell
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The VS Code build task also starts the `Pixel_4` emulator if needed, builds the app, installs it, and launches it. Run it with **Ctrl+Shift+B**.

## GitHub Actions

The **Build Android APK** workflow runs for pushes, pull requests, and manual dispatches. After a successful run, download the `utang-debug-apk` artifact from that run's **Artifacts** section.

This workflow produces a debug APK for testing. A separately signed release build is needed for publishing to Google Play.
