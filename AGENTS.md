# Palette development

Palette is an independent Android app and a copied Glyph keyboard. Keep changes
inside this repository; do not remove or replace Glyph's original keyboard.

Keep feature editors in their own modules. `media-core` owns shared storage and
metadata; `keyboard-media` owns selection/delivery; the keyboard typing engine
must not acquire editor, sound-processing or remote-search dependencies.

Follow `ANDROID_NAVIGATION.md` for every new screen. Destination restoration must
not repeat saving, sharing, playback, downloads, deletion or permission requests.

Use JDK 17, SDK 35 and NDK 27.0.12077973. For native changes run
`./gradlew --no-daemon --max-workers=4 testDebugUnitTest lintDebug assembleDebug`.
Run relevant connected tests and the actual changed app/keyboard flows on Android
14+ before release. Keep the validation record accurate about anything untested.

Merging to `main` automatically tests, signs and publishes a new stable Android
version through the main-only `android-release` environment. Before merging,
wait for required CI on the exact final commit. Explicitly increase both version
and versionCode for subsequent releases and update `changelog.json` in the same
change. Existing release tags/assets are immutable. Preserve Palette's permanent
certificate in `release-certificate.sha256` and its Bazaar pin; never reuse Glyph's
signing identity. See `ANDROID_RELEASES.md`. Retain all original keyboard licenses,
notices and source provenance.
