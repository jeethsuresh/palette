# Palette

An Android sticker workshop and a system keyboard for using your collection. Android 8.0+.

Palette Keyboard is an independent copy of Glyph Keyboard from
[`jeethsuresh/launcher`](https://github.com/jeethsuresh/launcher), commit
`97e1be41e352eac9c291bf975e6be311bea2b39e`. Glyph's app, keyboard, package and
source remain unchanged. Palette uses the separate package `cool.gravitas.palette`;
both apps can be installed and their keyboards selected independently.

## Sticker studio

- Import a photo with Android's document picker, or share an image into Palette.
- **Mask** paints must-keep foreground; **Erase** paints must-exclude background.
  Everything unmarked remains available for automatic subject detection. Where
  marks overlap, your latest stroke wins.
- Run **Auto cutout**, refine with more mask/erase marks, then **Cutout again**.
  Each round uses the original photo and persistent labels; it replaces only the
  automatic result. You can recover a missed subject without resetting.
- **Subtract** removes keep marks; **Unmark** clears either kind of brush mark so
  the algorithm can decide those pixels again. **Clear keep** removes all positive
  marks; **Reset** clears both mark layers and the automatic result.
- Undo/redo strokes and cutouts, retain all three layers in drafts, and adjust the
  white outline.
- Preview and save a transparent 512 × 512 PNG with a name, tags and collection.
- Browse, search, favorite, share, export or delete saved stickers in the app.
- Use **Open in Studio** on a saved sticker to start a composition. **Add sticker**
  opens your library. Drag a sticker to move it and drag its corner to resize.
  Select a layer to move it forward or backward, then **Save as new** to add the
  finished composition to your collection.
- The keyboard starts with ordinary keys and no extra Stickers/Manage bar. Tap
  the sticker icon at the far left of its toolbar to replace the keys with your
  collection at the same height. Tap the keyboard icon to return to typing.
- **Search** opens local search typing; **Done** or Enter returns to the sticker
  results. Search text never enters the receiving app. Tap a sticker to insert it;
  hold to favorite. **Manage** opens the main app from inside the sticker panel.
- Try text and sticker insertion under **Palette Keyboard · set up & try**.
- Preserve Glyph's typing, swipe decoder, spelling, emoji and keyboard preferences.
  Its existing toolbar and suggestion hold behavior is preserved; sticker selection uses a tap.

Insertion uses Android's rich-content API. The receiving field must advertise
PNG support; otherwise Palette explains that the sticker can be shared from the
main app. It does not paste private file paths or silently open a share sheet.

Cutout uses a bundled lightweight U²-Net subject model followed by OpenCV GrabCut
refinement with your foreground/background labels. Both run locally without Play
services, a network connection or a model download. The universal APK is larger
because it includes the model and native engine for all four supported
architectures. Photos are downsampled to at most 1024 pixels per side for editing;
model proposals use 320 pixels and graph-cut work is bounded to 512 pixels before
mapping results back to the photo. There is no soundboard or GIF search in this
version.

## Build

Use JDK 17, Android SDK 35, NDK `27.0.12077973`, and the included Gradle 8.12 wrapper.
AGP and Kotlin are pinned in `build.gradle.kts`.

```sh
./gradlew --no-daemon --max-workers=4 testDebugUnitTest lintDebug assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n cool.gravitas.palette/.MainActivity
```

On an Android 14+ emulator/device:

```sh
./gradlew :app:connectedDebugAndroidTest :feature-stickers:connectedDebugAndroidTest :media-core:connectedDebugAndroidTest
```

Install the signed release from [Bazaar](https://apps.gravitas.cool/apps/palette)
or [GitHub Releases](https://github.com/jeethsuresh/palette/releases). Palette has
its own permanent signing identity and automatic main-branch release workflow;
see [signed Android publishing](ANDROID_RELEASES.md).

See [architecture and extension points](docs/ARCHITECTURE.md),
[validation](docs/VALIDATION.md), [navigation](ANDROID_NAVIGATION.md), and
[licenses and provenance](THIRD_PARTY.md).
