# CheesUs: review + Zapstore release (v1.2.0)

## Review findings (baseline v1.1.2)

- APK is 114 MB: native libs for 6 ABIs (x86, x86_64, mips, mips64, armeabi), 12 MB unshrunk dex, R8 off.
- `libvosk.so` (Vosk 0.3.47) has 4 KB ELF alignment: voice recognition will not load on 16 KB page devices (Android 15+). Vosk 0.3.75 is 16 KB aligned on arm64.
- Microphone keeps recording while the app is in the background (SpeechService only stopped in onDestroy). Privacy issue.
- `POST_NOTIFICATIONS` is requested but never used.
- On Android 8/9 (API 26-28) saving to MediaStore needs WRITE_EXTERNAL_STORAGE, which the app never asks for, so photos fail there.
- `cameraExecutor` is created but never used; `runOnUiThread` inside callbacks already on main thread.
- Unneeded deps: material (only for theme), constraintlayout (one simple overlay layout), activity-ktx (comes with appcompat). Jetifier on for nothing.
- Toolchain old: AGP 8.7.3 (needs suppressUnsupportedCompileSdk), Kotlin 2.0, Gradle 8.9, CameraX 1.4.1.
- CI: signing passwords passed on the command line (`pass:`), third-party actions not pinned to commit SHAs, no Gradle wrapper validation.

## Plan

- [x] Toolchain: Gradle 9.x, AGP 9.5.x (built-in Kotlin), latest AndroidX/CameraX, Vosk 0.3.75
- [x] Lean: R8 + resource shrinking (keep rules for Vosk/JNA), abiFilters arm64-v8a only (user choice), drop material/constraintlayout/activity-ktx, drop Jetifier
- [x] Privacy/security: stop mic in onStop, restart in onStart, remove POST_NOTIFICATIONS, allowBackup=false
- [x] Correctness: minSdk 29 (drops the broken Android 8/9 path), remove unused executor and redundant runOnUiThread
- [x] CI: pin actions to SHAs, apksigner passwords via env, Gradle wrapper validation
- [x] Add `zapstore.yaml`
- [x] Bump to 1.2.0 / versionCode 14
- [x] Verify: build, APK size, 16 KB alignment, lint, permissions
- [x] Verify on phone via Zapstore install (user choice): model loads, CHEESE takes one photo, mic indicator off in background, gallery button
- [x] New app icon: "Swiss Camera" (concept 6), adaptive + monochrome, 512 px store icon in metadata/icon.png
- [x] Zapstore: listed v1.2.1 (new release key, Amber bunker needed GrapheneOS Network permission)

## Review

- APK 114 MB -> 83 MB (rest is the 68 MB voice model + 10 MB libvosk). dex 12 MB -> 1.8 MB.
- All native libs 16 KB aligned (ELF 0x4000 + zip -P 16). CI zipalign fixed to keep that.
- Final permissions: CAMERA, RECORD_AUDIO only (ACCESS_NETWORK_STATE from media3 removed).
- Toolchain: Gradle 9.9.4 (sha256 pinned), AGP 9.5.3 with built-in Kotlin, compileSdk 37, targetSdk 36, minSdk 29.
- Mic: SpeechService.setPause() keeps AudioRecord open, so stop()/startListening() in onStop/onStart is used instead.


# Simplification + improvements (v1.3.0, 2026-12-22)

- [x] Simplify MainActivity and layout; compress the voice model in the APK (Vosk reads it as a stream)
- [x] Instructions 1-3: 12sp -> 18sp, always visible, whole row tappable
- [x] Keep screen on; photo rotation follows the phone; visible error messages; click at capture
- [x] CameraX controller: pinch to zoom, tap to focus. Preview is fitCenter so photos are not cropped
- [x] Last photo thumbnail in the gallery row
- [x] Verify: release build, lint, alignment, permissions
- [x] Verify on phone: model loads, CHEESE takes one photo, landscape photo upright, front photo not mirrored,
      zoom/focus, thumbnail, screen stays on, "Microphone not available" message
- [x] English, Czech and Slovak texts by phone language, one trigger word per language
      (cheese / sýr / syr; the last two are heard as "seer" by the English model)
- [x] Verify on phone in Czech or Slovak: texts, trigger with real voices, accidental photos in normal talk
- [x] v1.4.0: language chooser (globe button): phone language, English, Čeština, Slovenčina
- [x] Verify on phone: switching language changes texts and trigger word, and survives a restart
- [x] Publish v1.4.0 to Zapstore (2026-12-22, served by relay.zapstore.dev)
- [x] All phone checks above confirmed by the user on v1.4.0 (2026-12-22)
