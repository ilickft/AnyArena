# AnyArena

Landscape game hub for Android in the spirit of Xiaomi Game Turbo / Red Magic Game Space: a per-game launcher with display profiles, an in-game edge sidebar, live HUD gauges and Taskbar-style floating windows. Privileged work (resolution, density, Game Mode, DND, freeform) runs through a Shizuku UserService; everything is recorded before change and restorable.

## Build

Requirements: JDK 21, Android SDK (compileSdk 36).

```bash
./gradlew assembleDebug
```

The debug build is signed with `debug.keystore` in the project root (generate one with
`keytool -genkeypair -keystore debug.keystore -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"`).

Release builds read `KEYSTORE_PATH`, `STORE_PASSWORD` and `KEY_PASSWORD` (alias `upload`). The GitHub Actions workflow in `.github/workflows/release-apk.yml` creates both keystores and publishes APKs.

## Assets

- `res/raw/boot_thriller.ogg` is synthesised to match `BootTimeline` in `ui/screens/BootAnimation.kt`. If you change the animation timing, regenerate the sound to match.
- UI sounds: `sfx_tap`, `sfx_focus`, `sfx_launch`, `sfx_open`, `sfx_close` (played by `system/ArenaSfx.kt`).

## Notes

- Minimum Android 11 (API 30). No ads, no analytics, no accounts; the only network use is the optional latency probe.
- The game itself is never touched: no hooks, memory reads or input injection.
