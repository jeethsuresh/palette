# Validation record — Palette 0.1.0

Validated on December 8, 2026 with JDK 17.0.21, Gradle 8.12, Android SDK 35,
NDK 27.0.12077973, and an Android 15/API 35 x86_64 emulator.

## Automated checks

`./gradlew --no-daemon --max-workers=4 testDebugUnitTest lintDebug assembleDebug`
passes. Android lint has no errors; existing upstream/dependency and English-copy
warnings remain. The universal debug APK contains arm64-v8a, armeabi-v7a, x86 and
x86_64 native keyboard libraries. APK signature verification passes.

All **19 JVM tests** pass: keyboard swipe decoder (4), emoji search (2), one-time
codes (6), dictionary loading (1), media queries/MIME compatibility (3), and
bounded destination history/branching/reset (3).

All **8 Android instrumentation tests** pass:

- Sticker rendering: transparent 512-pixel PNG, white border, erase/restore,
  undo/redo, empty-mask rejection, mask-size validation, and cancelled brush
  strokes restoring pixels without creating history (4 tests).
- Repository: durable reload, favorites/recents/deletion, malformed-index
  preservation, path validation, and shared change observers/removal (4 tests).

Run the device suites using:

```sh
./gradlew :feature-stickers:connectedDebugAndroidTest :media-core:connectedDebugAndroidTest
```

The device tests were also run directly through their generated AndroidJUnitRunner
instrumentation APKs. The separate-UID `ExternalEditorActivity` is an integration
fixture in `media-core/src/androidTest`; it is absent from the app APK.

## Exercised flows on Android

- Real document-picker photo import, manual brush strokes, undo/redo, naming,
  rotation, draft retention and Back/Forward restoration, and saving one item.
- Actual OS left-edge Back and right-edge Forward; cancelled gestures do not
  restore a destination. Dialogs block Forward and consume Back. Navigation does
  not repeat a save or deletion. Hardware Back retains keyboard dismissal.
- Keyboard activation, saved thumbnail display, local search with no search text
  sent into the client, and 512 × 512 PNG insertion into a separate app that
  requests temporary URI permission.
- Receiver-declined insertion leaves Recents unchanged; accepted insertion updates
  it. Text-only fields show explicit unsupported-insertion feedback. Password
  fields hide the saved library. Switching editors clears local selector state.
- Keyboard favorites refresh the still-open main app without recreating its input
  field or dismissing the keyboard. The main Favorites filter reflects the change.
- Android share chooser opens without sending; PNG export through the document
  picker produces a 512 × 512 image with transparent margins.
- New navigation branches clear Forward; deleting the disposable sticker removes
  it from the shared library and invalidates its destination history.

## Limits of this validation

The emulator has no Google Play services. Automatic subject segmentation's
unavailable-model path was exercised and preserves the draft. Its actual cutout
quality and initial model download still require a Play-services device. Manual
editing, mask application/rendering, storage and insertion were exercised.

Physical-device compatibility with individual messaging apps, the Razr cover
screen, Android 8–14 devices, native WhatsApp/Signal/Telegram sticker-pack import,
sounds and GIF discovery are outside this first build. The APK is a debug preview;
no production signing identity, public release or Private Store publication has
been configured for Palette. Glyph's repository was left unchanged.
