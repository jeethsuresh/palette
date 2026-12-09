# Palette

An Android sticker workshop and a system keyboard for using your collection. Android 8.0+.

Palette Keyboard is an independent copy of Glyph Keyboard from
[`jeethsuresh/launcher`](https://github.com/jeethsuresh/launcher), commit
`97e1be41e352eac9c291bf975e6be311bea2b39e`. Glyph's app, keyboard, package and
source remain unchanged. Palette uses the separate package `cool.gravitas.palette`;
both apps can be installed and their keyboards selected independently.

## Sticker studio

- Import a photo with Android's document picker, or share an image into Palette.
- Paint a pink inclusion mask over the parts to keep, then run **Auto cutout**.
  The algorithm processes only the remaining photo; everything outside the mask
  stays excluded. **Subtract** refines the mask; **Clear mask** removes the guide.
- Erase unwanted parts before automatic cutout; erased pixels stay excluded.
  **Restore** explicitly brings photo pixels back inside the current mask.
- Undo/redo mask strokes, erasing and automatic cutouts, reset the photo, and adjust the white outline.
- Preview and save a transparent 512 × 512 PNG with a name, tags and collection.
- Browse, search, favorite, share, export or delete saved stickers in the app.
- Open **Stickers** above the keyboard to search your collection without typing
  search terms into the receiving app. Tap a sticker to insert it; hold to favorite.
  **ABC** closes the selector and returns to ordinary typing.
- Try text and sticker insertion under **Palette Keyboard · set up & try**.
- Preserve Glyph's typing, swipe decoder, spelling, emoji and keyboard preferences.
  Its existing toolbar and suggestion hold behavior is preserved; sticker selection uses a tap.

Insertion uses Android's rich-content API. The receiving field must advertise
PNG support; otherwise Palette explains that the sticker can be shared from the
main app. It does not paste private file paths or silently open a share sheet.

Automatic subject cutout uses Google's ML Kit subject segmentation beta. It needs
Google Play services and an initial model download; unavailable-model errors leave
the draft intact and offer manual erase/restore. Manual editing and saved stickers
work offline. Photos are downsampled to at most 1024 pixels per side for editing;
animated input currently imports its first frame. There is no soundboard or GIF
search in this version.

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
