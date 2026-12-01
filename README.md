# Buckshot Roulette – Android port (bring-your-own-ZIP)

The APK contains **no game files**. It is a WebView shell that:
1. asks you to pick your `Buckshot_Roulette.zip`,
2. unpacks only `resources/app/*` (the web game) into the app's private storage once,
3. serves it offline from there and draws touch buttons on top.

## Build the APK
**A. GitHub (no installs):** push this folder to a new GitHub repo -> Actions tab -> "Build APK" -> Run workflow ->
download artifact `buckshot-port-debug-apk` -> unzip -> install `app-debug.apk` (allow "install unknown apps").

**B. Android Studio:** open this folder, let it sync (accept the Gradle prompt), Build > Build APK(s).
Or from a terminal with Gradle 8.9 + JDK 17 + Android SDK 34: `gradle assembleDebug`.

## Use
Open app -> Choose game ZIP -> wait for unpack -> play. Next launches skip straight to the game.
Back button or the top-right button opens a menu: hide/show touch buttons, re-import ZIP, clear cache, quit.

## Edit the buttons
`app/src/main/assets/touch-controls.js` -> `BUTTONS` array. Action types: `key`, `tap` (Scratch stage x/y),
`broadcast` (fires a "when I receive" message), `call` (any JS). Rebuild after editing.
The game is tap-driven already (taps = mouse clicks); the only keyboard input it reads is SPACE on the waiver screen.

## Notes
- A damaged ZIP still imports: intact files are kept, missing sprites become blank and missing sounds silent.
  The importer reports how many were missing. Your current ZIP is missing 57 of 139 sprites/sounds.
- Debug logs: `adb logcat -s BuckshotPort`.
- Game runtime is TurboWarp Packager (MPL-2.0) loaded from your ZIP, not bundled.
