# Agniwar Android 2.0

Agniwar is a native Android LAN file-transfer and messaging app. It does not embed or load the Agniwar website or PWA.

## Architecture

- Kotlin: Android screen, document picker, local TCP receiver, UDP device discovery, saving received files.
- Rust: native TCP sender compiled as an Android shared library and called from Kotlin through JNI.
- Discovery: UDP broadcast on port 38888.
- Transfer: direct TCP connection to the receiving device on port 38889.
- Protocol: AGNW magic, packet type, UTF-8 filename length, 64-bit payload length, filename, then payload bytes.
- No account, cloud relay, or internet service is required for same-Wi-Fi discovery and transfers.

## Build

Requires JDK 17, Android SDK platform 36, NDK 27.2.12479018, Rust stable, cargo-ndk and Gradle 8.11.1.

From apps/android run cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o app/src/main/jniLibs build --manifest-path rust/Cargo.toml --release, then gradle assembleDebug.

Install with adb install -r app/build/outputs/apk/debug/app-debug.apk.

## Current limitations / QA required

- This first native implementation supports Android-to-Android discovery, file sending, file receiving, and short text messages on the same reachable WLAN.
- Incoming files are saved in app-specific external Downloads storage. A later UX pass should expose a share/open action and use the public Downloads collection.
- The current discovery method uses IPv4 broadcast. Some guest Wi-Fi networks, AP isolation, mesh networks, VPNs, and mobile hotspots block peer-to-peer traffic.
- Rust currently handles outbound file/message framing and TCP writes. Kotlin accepts incoming connections and writes received payloads.
- Transfer speed depends on the router, Wi-Fi band, signal, and device hardware. No speed claim is made until measured on real devices.
- Test on at least two physical Android devices, including large files, Unicode filenames, interrupted transfers, and both directions, before Play publication.
- Ads are intentionally disabled in this native-engine rebuild until the core transfer UX and network behavior are verified. Native AdMob + UMP can be reintroduced without a WebView.

## Permissions

The app uses Internet/network-state and Wi-Fi multicast permissions for local-network sockets and discovery. It does not need location access or broad storage permission for the document picker.
