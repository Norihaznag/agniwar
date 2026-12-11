# Agniwar Android 2.1

Agniwar turns an Android phone into a temporary local file-sharing server. A laptop, desktop, tablet or another phone connects through its normal browser. No desktop application, account, cloud relay or internet connection is required.

## How to connect a laptop

1. Connect the Android phone and laptop to the same ordinary Wi-Fi network.
2. Open Agniwar on Android and tap **Start sharing**.
3. The phone displays a local address, QR code and six-digit pairing code.
4. On the laptop, open the exact address shown by the phone (for example `http://192.168.1.23:38889`).
5. Enter the six-digit code shown in the Android app.
6. Use the browser page to upload files to the phone, download files prepared on the phone, and exchange live messages.

The address above is an example only. The phone detects its own IPv4 address and chooses an available Agniwar port.

## Architecture

- **Kotlin Android:** simple sharing screen, local address detection, QR generation, document picker, staging phone-selected files, copying incoming files to Android Downloads, and the foreground sharing notification/service.
- **Rust:** embedded Axum HTTP server, pairing/session checks, streaming multipart uploads, file downloads, WebSocket messaging, and event delivery to the Android screen through JNI.
- **Laptop interface:** a responsive HTML/CSS/JavaScript page embedded in the Rust library and served directly by the phone at `/`.
- **HTTP API:** `POST /api/pair`, `GET /api/files`, `POST /api/upload`, and `GET /api/download/{name}`.
- **Live messages:** authenticated WebSocket at `/ws`.
- **Default port:** TCP 38889, with a small fallback range when that port is already occupied.
- **File limits:** 20 GB per uploaded file; messages are limited to 1 MB.
- **Authentication:** a six-digit pairing code, rate-limited to eight failed attempts per client IP per minute, then an HTTP-only same-site session cookie.

## File locations

- Files selected on the phone are copied into the app's private Agniwar share folder and listed on the laptop page for download.
- Files uploaded from the laptop are first saved into the app's private receive folder. On Android 10 and newer, Agniwar then copies them to `Download/Agniwar` using MediaStore.
- On older Android versions, incoming files remain in the app's private storage because the app does not request broad storage access.

## Build

Requires JDK 17, Android SDK platform 36, NDK 27.2.12479018, Rust stable, cargo-ndk and Gradle 8.11.1.

From the repository root, test the Rust server on the host:

```bash
cd apps/android/rust
cargo test
```

Build Android native libraries:

```bash
cd apps/android/rust
cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o ../app/src/main/jniLibs build --release
```

Build the Android APK:

```bash
cd apps/android
gradle --no-daemon assembleDebug
```

Install with:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Future Android permission change

- The app currently targets Android API 36. If the target is raised to Android 17 / API 37, the app must declare and request the new `ACCESS_LOCAL_NETWORK` permission before using local-network sockets.

## Network and safety notes

- Use a trusted home or office Wi-Fi network. This is a local HTTP service, not an end-to-end encrypted internet service; do not use it on an untrusted public or guest network.
- Both devices must be allowed to communicate directly. Guest-network client isolation, some mesh configurations, VPNs and hotspot settings can block local connections.
- Keep Agniwar sharing active on the phone while transferring. The foreground notification includes a Stop action.
- Stopping the session closes the local server and invalidates its in-memory browser sessions.
- The phone and laptop must be on the same reachable LAN. Typing `localhost` on the laptop will not work; use the exact phone address shown in Agniwar.
- File transfer performance depends on Wi-Fi quality, router capacity and device storage. No speed claim is made without real-device benchmarking.

## QA still required

CI verifies Rust tests and compiles the APK/AAB, but it cannot verify real Wi-Fi behavior. Before release, test with a physical Android phone and Windows, Linux and macOS browsers:

- laptop to phone and phone to laptop;
- multiple files, large files, Unicode names and duplicate names;
- messages in both directions;
- incorrect pairing code and expired session;
- stop sharing during an active transfer;
- screen off/background behavior and the Android foreground-service timeout;
- Wi-Fi changes, guest networks and client isolation.

Native AdMob and UMP remain disabled until this complete local-sharing workflow has been validated on physical devices.
