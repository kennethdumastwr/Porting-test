# Logisim 2.7.1 for Android (CheerpJ launcher)

Android has no Swing/AWT, so the unmodified Logisim jar can't run natively. This app is a launcher:
a WebView runs the jar with [CheerpJ](https://cheerpj.com) (a WebAssembly JVM with Swing support).

- Open the app -> **Choose folder** (the folder that holds `logisim*.exe/.zip/.jar` and your `.circ` files).
- Optional: file name of the jar, and a `.circ` to open at start. Blank = auto-detect.
- `.exe`/`.zip` (jar with a launcher stub in front) are repaired to a clean jar automatically.
- Back button = settings.
- Needs internet at runtime (CheerpJ loads from cjrtnc.leaningtech.com). CheerpJ is free for personal/non-commercial use.

## Build
Push to `main`; GitHub Actions (`.github/workflows/build-apk.yml`) builds a debug APK -> Actions run -> Artifacts -> `logisim-android-apk`.
