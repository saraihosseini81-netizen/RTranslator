# Codemagic Android debug build (free Personal M2)

**Current cloud APK provider** for RTranslator (GitHub Actions remains blocked with HTTP 422; workflow file kept for recovery).

Produces a **debug** APK only. Personal signing remains local on the Windows laptop.

Verified: Codemagic build **#2** on `mac_mini_m2` from commit `df9edbe` (includes Phase 9D `40e684d`); artifacts under `C:\Users\artin\RTranslator-Builds\Codemagic-build-2\`.

## Source of truth

| Item | Project value |
| --- | --- |
| Workflow file | `codemagic.yaml` (repo root) |
| Instance | `mac_mini_m2` only (Personal free tier) |
| Trigger | Manual only — no `triggering.events` |
| Max duration | 45 minutes (first attempt) |
| JDK | 17 |
| Gradle wrapper | 8.12 (`gradle/wrapper/gradle-wrapper.properties`) |
| Android Gradle Plugin | 8.2.2 (`build.gradle`) |
| compile/target SDK | 36 |
| NDK | 28.0.12674087 |
| CMake | 3.22.1 |
| ABI | `arm64-v8a` only |
| Tasks | `testDebugUnitTest` `assembleDebug` |
| Prior GHA mirror | `.github/workflows/build-android-apk.yml` (kept) |

## Free-tier safeguards

- Personal account: **500 free macOS M2 minutes / month** (Codemagic pricing docs). Do not enable billing.
- Do **not** select Linux, Windows, or M4 machines.
- Do **not** add webhook push/PR triggers in the Codemagic UI.
- Do **not** upload the personal keystore or passwords to Codemagic.
- Keep builds manual and short; native CMake (bergamot / sentencepiece) can consume many minutes.

## Signing after download

1. Download `app-debug.apk` from Codemagic artifacts.
2. Locally zipalign + `apksigner` with `C:\Users\artin\RTranslator-Signing\rtranslator-personal.p12`.
3. Verify normalized SHA-256 fingerprint
   `2515f4481719de8dd5d6bab2766da2d75e45ff9af322c63f444d9a9f3dd40e73`.
4. `adb install -r` only.

## Next steps in Codemagic dashboard (do not start from CI automation)

1. Open the RTranslator application.
2. Select branch **`v3.00`**.
3. Click **Check for configuration file** / scan so `codemagic.yaml` is detected.
4. Confirm workflow **RTranslator Android Debug (free M2)**.
5. Confirm machine type **Mac mini M2** (`mac_mini_m2`).
6. Confirm **no** automatic triggers / webhooks for push.
7. Confirm billing remains disabled on the Personal account.
8. Only after manual review, press **Start new build** (user-initiated).

## Compatibility notes (macOS Apple Silicon host)

- `./gradlew` is the Unix wrapper — suitable for Codemagic macOS.
- Native build cross-compiles to Android `arm64-v8a` via NDK; host is Apple Silicon, not the app ABI.
- ONNX Runtime / ORT Extensions arrive as Android AARs (no host-native ORT required for assemble).
- Git submodules (sentencepiece, bergamot, protobuf-lite, fastText) are initialized in the workflow.
- Residual risk: first cold native compile may approach or exceed 45 minutes; if so, raise duration later without changing instance type, still within free minutes.

## sdkmanager on Codemagic macOS

`sdkmanager` is **not** on `PATH` by default. Per [Codemagic macOS specs](https://docs.codemagic.io/specs-macos/xcode-26-6/):

- SDK root: `/usr/local/share/android-sdk` (`ANDROID_SDK_ROOT` / `ANDROID_HOME`)
- Binary: `/usr/local/share/android-sdk/cmdline-tools/latest/bin/sdkmanager`

The workflow resolves that absolute path (and versioned `cmdline-tools/*` fallbacks), installs only missing required packages, and exports `PATH` via `$CM_ENV`. If cmdline-tools are absent, it downloads the official Google Mac ARM/x64 command-line tools zip.
