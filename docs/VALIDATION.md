# Validation record — Palette 0.6.0

Validated December 10, 2026 using pinned JDK 17, Gradle 8.12, SDK 35 and
NDK 27.0.12077973, with a task-owned Android 15/API 35 x86_64 emulator at its
native 320 × 640 resolution. This update includes the merged 0.5 layered editor.

## Build and automated checks

The required `testDebugUnitTest lintDebug assembleDebug` build and app/sound/media
test APK assembly pass. All **25 JVM tests**, **11 release-helper tests** and
source version/changelog validation for **0.6.0 (6)** pass.

All **13 relevant Android device tests** pass:

- Two soundboard app tests exercise actual audio import, accessibility-driven
  trim controls, native MediaPlayer preview, OS left Back/right Forward, retained
  drafts through recreation, a five-second WAV save, metadata changes without
  altering audio bytes, favorites, deletion, and prevention of duplicate saves.
  The keyboard test uses a separate-UID receiving activity. It waits for a fully
  laid-out sticker grid, switches to sounds and back, previews a twenty-second
  clip, loses audio focus, verifies no automatic resume, explicitly replays/stops,
  and delivers a WAV with a temporary URI read grant and matching provider MIME.
  Unsupported fields disable Insert while retaining preview. Closing/reopening,
  new editors and password fields preserve playback/privacy boundaries.
- Three codec tests use Android's actual WAV extractor and AAC encoder/M4A muxer
  followed by the production decoder. They check playable trimmed output and
  rejection of malformed or overlong input.
- Five repository tests cover durable media metadata, immutable audio bytes,
  sanitized edits, favorites/recents/deletion, index/path validation and observers.
- The three retained app flows exercise real soft-key/local-search behavior,
  toolbar/grid geometry and editor boundaries; two actual cutout rounds with
  rotation and OS navigation; and moving, resizing, reordering and saving a
  two-sticker composition through rotation and Back/Forward without duplicate saves.

The device regression exposed a real GridLayout mode-switch crash: reducing the
column count while resolved sticker spans remained attached was invalid. The
selector now clears those cells before changing layout. The final regression
includes its own sticker fixture and waits for layout before switching modes.
Fixture-only corrections also addressed native button capitalization, slider label
ambiguity and IME readiness; no behavior assertions were removed or weakened.

## Hands-on checks and limits

The system audio picker imported a local three-second WAV. Export through
Android's document picker preserved every PCM sample (16 kHz mono, 48,000 frames,
96,044-byte canonical WAV). Share opened Android's chooser with a URI read grant.
A separate-UID receiver accepted a keyboard WAV with temporary permission, and
keyboard Manage opened the main Sounds library directly. Library, waveform editor
and keyboard sound controls were visually reviewed at compact native resolution.

Imports are bounded to 32 MB/60 seconds, 8–48 kHz mono/stereo; saved PCM16 WAV
clips are 0.05–30 seconds. Compressed format support depends on the device's
platform decoders. The keyboard has no import/editor dependency. No Internet,
microphone or storage permission is added; optional Android 15 preview focus
fallback uses normal media-playback foreground-service permissions. Audio focus
was granted directly on this emulator, so that fallback was not forced.

The emulator had no audio output device: native playback state, focus and audio
content were verified, not acoustic output. Physical ARM devices, individual
messaging apps, Android 8–14 and the Razr cover display were not runtime-tested.
WAV insertion requires the receiving field's advertised audio support; main-app
Share is the alternative. Original Glyph sources and the cutout models remain
unchanged. Earlier sticker-engine validation is retained below.

---

# Validation record — Palette 0.4.0

Validated December 9, 2026 with the pinned JDK 17, Gradle 8.12, SDK 35 and
NDK 27.0.12077973, on the task-owned Android 15/API 35 x86_64 emulator.

## Checks run for this update

The required `testDebugUnitTest lintDebug assembleDebug` build and app/media test
APK assembly pass. All **19 JVM tests**, **11 release-helper tests** and source
version/changelog validation for **0.4.0 (4)** pass.

All **six relevant Android device tests** pass together:

- The new keyboard flow opens a real editor and taps the left toolbar button.
  It verifies that the default panel is hidden, the sticker action is left of the
  existing toolbar, the grid replaces the keys at exactly their measured height,
  and the toolbar retains its screen position. Actual soft keys type `cat` into
  local search while the receiving field stays empty. Enter restores results;
  the keyboard icon restores ordinary keys, which type `ok` into the receiving
  field. Actual OS left-edge Back and hardware Back dismiss the IME; reopening
  starts with normal keys. Restarting on a password editor clears the panel and
  hides its entry point.
- The studio flow runs two real cutouts, then verifies rotation and OS left Back /
  right Forward with all draft layers retained and no duplicate save.
- Four repository tests cover persistence, favorites/recents/deletion,
  malformed-index preservation, path validation and shared observers.

IME interactions use Android OS touch commands at screen coordinates and wait for
the IME animation to settle before tapping. The final batch runs at the emulator's
native 320 × 640 resolution. Earlier diagnostic failures came from the test's tap
coordinates/timing; no behavioral assertions were removed or relaxed.

Hands-on selection in a separate-UID receiver delivered a **512 × 512 PNG with
temporary URI permission** from the replacement panel. The closed keyboard and
open panel were visually reviewed at native 320 × 640. A fresh text-only receiver
starts with keys, displays the unsupported-insertion message in the panel, and
receives no image when a sticker is tapped.

The sticker engine and its models are unchanged in 0.4. Its prior actual-algorithm
and document test results are retained below; those 19 feature tests were not
rerun for this keyboard-only change. Physical ARM devices, individual messaging
apps, Android 8–14 devices and the Razr cover display were not tested for 0.4.
The original Glyph repository, signing identity, feature boundaries and content
insertion policy are preserved. The app remains fully local and account-free.

---

# Validation record — Palette 0.3.0

Validated December 9, 2026 with JDK 17.0.21, Gradle 8.12, Android SDK 35,
NDK 27.0.12077973, and an Android 15/API 35 x86_64 emulator.

## Automated checks

The pinned `testDebugUnitTest lintDebug assembleDebug` build passes, as does
compilation of the app, sticker and media instrumentation APKs. All **19 JVM
tests** pass, covering the preserved keyboard, media queries/MIME compatibility
and bounded navigation history. All **11 release-helper tests** pass, and source
version/changelog validation reports **0.3.0 (3)**.

All **24 Android device tests** pass with the actual bundled native libraries:

- **15 document/pipeline tests:** keep overrides automatic removal; erase overrides
  automatic inclusion; unmarked regions remain automatic; latest stroke wins;
  Unmark releases constraints; Subtract/Clear keep/Reset; undo/redo and branching;
  recovery after a completely empty earlier result; repeated cutout replacing
  soft alpha; original RGB and separate labels passed to the production pipeline;
  malformed/stale results and model failures preserving edits; empty input guards;
  input/engine closure; cancelled strokes; atomic three-layer draft reload;
  legacy combined masks migrating without locking out recovery; transparent
  512-pixel PNG and outline rendering.
- **4 actual algorithm tests:** grow a whole colored subject beyond a small keep
  scribble; three rounds that recover another subject and retain erasure without
  Reset; thin/fully labelled inputs; two U2NETP + guided GrabCut rounds on the
  public-domain NASA portrait of Eileen Collins, including unmarked suit detection,
  hard background exclusion and recovery of missed hair/helmet areas.
- **4 repository tests:** durable reload, favorites/recents/deletion,
  malformed-index preservation, path validation and shared observers.
- **1 main-app flow:** real touch paints a keep mark; the app runs two actual bundled
  model/refinement rounds with erasures; rotation retains all three layers; actual
  OS left-edge Back opens the keep-draft dialog; Cancel preserves the editor;
  committed Back followed by right-edge Forward restores the complete draft
  without saving another sticker.

```sh
./gradlew --no-daemon --max-workers=4 testDebugUnitTest lintDebug assembleDebug
./gradlew :app:connectedDebugAndroidTest :feature-stickers:connectedDebugAndroidTest :media-core:connectedDebugAndroidTest
```

The final device suites ran directly through their built AndroidJUnitRunner APKs.
No model service or substitute model was used in the native algorithm/app flows.
The test receiver is a separate-UID activity in the media instrumentation APK,
absent from the shipping app.

## Hands-on flows and visual review

The real-photo first and second round outputs were visually inspected. The second
round recovered the missing hair, collar and helmet while retaining explicit
background erasures. Tiny automatic specks are removed unless explicitly kept.
The dim original remains visible behind the current result so a missed subject
can be painted for another round. Pink/red overlays show manual instructions only.

The v0.2 visual/layout validation remains relevant: the library and mask editor
were reviewed at compact 320 × 640 and phone-sized 411 × 891 sizes; the library
scrolls and primary tools/Save remain accessible. Code-native artwork, press
feedback, haptics and a one-shot save celebration honor Android animator settings.
The copied keyboard and selector retain local search, MIME negotiation, temporary
URI permissions, unsupported-field feedback and password-field hiding.

## Packaging and limits

The universal debug APK is approximately 93 MB and retains arm64-v8a, armeabi-v7a,
x86 and x86_64 libraries. It includes the pinned 4.6 MB U2NETP model and upstream
license notices. Native libraries are compressed in the APK. No Internet
permission is added. Subject proposals use 320 × 320; guided graph-cut work is
bounded to 512 pixels per side. Explicit labels are enforced at original editor
resolution even after downsampling.

Cutout quality remains image-dependent; fine hair and similar foreground/background
colors can need additional keep/erase marks. The photographic check is one fixture,
not a broad quality benchmark. Physical ARM devices, individual messaging apps,
the Razr cover screen and Android 8–14 devices were not retested for this update.
The original keyboard engine, rich-content delivery policy, package identity and
permanent signing certificate are preserved. Glyph's repository remains unchanged.
Sounds and GIF discovery remain future feature modules.
