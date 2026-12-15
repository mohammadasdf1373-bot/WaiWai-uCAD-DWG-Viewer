# WaiWai CAD

Android 10+ / arm64 DWG viewer integration project.

## Engine integration requirement

The native uCAD runtime must be placed at:

`app/src/main/jniLibs/arm64-v8a/libucadmobile.so`

The matching Java JNI bridge must be restored under its original package `com.ucad.mobile`.
The previously inspected ABI report is not a substitute for the actual binary or bridge source.
This bootstrap intentionally does not claim to render DWG until both are integrated and tested.

## Build

Run with JDK 17 and Android SDK 35:

```bash
gradle --no-daemon assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`.
