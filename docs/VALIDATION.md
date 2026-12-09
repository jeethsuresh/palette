# Validation record — Palette 0.2.0

Validated December 9, 2026 with JDK 17.0.21, Gradle 8.12, Android SDK 35,
NDK 27.0.12077973, and an Android 15/API 35 x86_64 emulator.

## Automated checks

The pinned `testDebugUnitTest lintDebug assembleDebug` build passes, as does
compilation of the app, sticker and media instrumentation APKs. All **19 JVM
tests** pass, covering the preserved keyboard, media queries/MIME compatibility
and bounded navigation history. All **11 release-helper tests** pass, and source
version/changelog validation reports **0.2.0 (2)**.

All **20 Android device tests** pass:

- **15 sticker tests:** transparent 512-pixel PNG/outline rendering; erase,
  restore, undo/redo and branching; positive/subtractive inclusion masks;
  excluded RGB removed from cropped model input; confidence mapped back to photo
  coordinates; model output unable to restore erased or unselected pixels;
  repeated cutout preserving soft alpha; malformed/stale results rejected;
  empty masks rejected; model/input resources closed on success and failure;
  failed models preserving edits/history; cancelled strokes restoring both masks
  without history; draft-file reload retaining masks and removing cleared guides.
- **4 repository tests:** durable reload, favorites/recents/deletion,
  malformed-index preservation, path validation and shared observers.
- **1 main-app flow:** a real touch paints an inclusion mask; rotation retains the
  draft; actual OS left-edge Back opens the keep-draft dialog; Cancel preserves
  the editor; committed Back followed by right-edge Forward restores both masks
  without saving another sticker.

```sh
./gradlew --no-daemon --max-workers=4 testDebugUnitTest lintDebug assembleDebug
./gradlew :app:connectedDebugAndroidTest :feature-stickers:connectedDebugAndroidTest :media-core:connectedDebugAndroidTest
```

The device suites also ran directly through their built AndroidJUnitRunner APKs.
The test receiver is a separate-UID activity in the media instrumentation APK,
absent from the shipping app.

## Hands-on flows and visual review

- Reviewed the library and mask editor at compact 320 × 640 and phone-sized
  411 × 891 display configurations. The library scrolls on compact screens;
  primary editor tools and Save remain accessible.
- Imported a synthetic cat photo through the real Android document picker,
  painted an inclusion mask, erased part of it, exercised actual model-unavailable
  feedback without losing the draft, named/saved the sticker and favorited it.
- Opened the refreshed selector above the copied keyboard. Actual soft-key
  typing searched locally for `cat` without entering text in the receiving app.
  Tapping the result delivered a **512 × 512 PNG with temporary URI permission**
  to the separate-UID receiver.
- Changing to a text-only receiver resets the selector and shows the explicit
  unsupported-insertion message. A password receiver hides the sticker library.
- The shared style provides code-native icons/artwork, ripple/press feedback,
  haptics and a one-shot save celebration. Animations honor Android's animator
  setting; destination restoration does not replay the save or celebration.

## Limits

The emulator has no Google Play services. Model input/output constraints were
exercised through the same production pipeline with deterministic engines,
including one that attempts to keep every pixel. Actual ML Kit segmentation
quality and initial model download still require a Play-services device. The
real unavailable-model path was exercised and retains manual masks/edits.

Individual messaging apps, physical devices, the Razr cover screen and Android
8–14 devices were not retested for this update. The original keyboard engine,
rich-content delivery policy, package identity and permanent signing certificate
are preserved. Glyph's repository remains unchanged. Sounds and GIF discovery
remain future feature modules.
