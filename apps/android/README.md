# Agniwar for Android

This first Android build is a lightweight native launcher for the existing Agniwar web transfer client. It opens the Agniwar homepage (which contains the transfer screen) in an Android Custom Tab (Chrome when available), retaining the browser's native file picker, downloads, WebRTC DataChannels and browser storage implementation.

## Build

Requires JDK 17, Android SDK platform 36, build-tools 36.0.0 and Gradle 8.11.1.

```sh
gradle assembleDebug
```

Install the test APK:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The APK is a test/debug build, not a Play Store release. A signed release build and verified Android App Link/TWA association are separate release tasks.

## Transfer model

The browser client and Android app use the same existing WebRTC transfer implementation. The signaling service coordinates discovery and connection setup; file bytes are exchanged by WebRTC. Same-Wi-Fi direct routing depends on ICE selecting local candidates and the network permitting peer-to-peer traffic.

The first build intentionally delegates web transfer UI to Chrome rather than embedding it in Android WebView, because browser downloads, file selection and File System Access support vary in WebView.
