# Modules and extension points

| Module | Owns | Depends on |
| --- | --- | --- |
| `app` | Main app shell, safe destination navigation, setup, library/detail screens and Android import/share/export flows | Core, stickers, keyboard, Studio UI |
| `media-core` | Feature descriptors, opaque assets, metadata, local atomic repository, search/favorites/recents, MIME policy and scoped URI provider | AndroidX Core |
| `feature-stickers` | Bounded photo import, independent keep/erase/automatic masks, draft files, cutout canvas, editor controls, local subject segmentation, PNG rendering | Core, Studio UI, ExifInterface, OpenCV DNN/GrabCut |
| `feature-sounds` | Bounded audio import/decoding, waveform, frame-aligned trim, sound editor and management views | Core, playback, Studio UI, Android media APIs |
| `media-playback` | Foreground, explicitly requested clip previews, focus/lifecycle handling and API 35 focus lease | Android platform only |
| `keyboard-media` | Saved-media selector, asynchronous thumbnails, local search, sound previews, MIME-negotiated insertion and feedback | Core, playback, Studio UI, AndroidX Core |
| `keyboard` | Vendored Glyph/HeliBoard typing engine and a small selector host/lifecycle adapter | Keyboard media |
| `studio-ui` | Shared colors, typography, vector icons, button feedback and decorative artwork | Android platform only |

Neither the keyboard engine nor the selector depends on the sticker editor or
OpenCV. ML work is confined to the main app. `SegmentationEngine` accepts a
`StickerDocument.CutoutInput` containing the full original photo, explicit keep
and erase labels, and an optional previous automatic result. It returns an
input-sized confidence mask; `StickerSegmentation.create(context)` selects the
bundled U2NETP proposal plus guided OpenCV GrabCut implementation.

Each round predicts subjects from the original RGB using the pinned 320 × 320
U2NETP ONNX model. With manual labels, GrabCut uses the proposal as probable
foreground/background and user marks as sure foreground/background. A soft region
around keep scribbles helps it learn surrounding subject colors; it is not a
stencil. Graph-cut work is bounded to 512 pixels per side, then mapped back to the
original coordinates. Both engines run on one background worker, without Google
Play services or network downloads. The process caches the verified model network;
per-round native matrices and temporary bitmaps are released.

The document replaces only the automatic layer after a successful round. Explicit
keep always wins over automatic removal, explicit erase always wins over automatic
inclusion, and the latest user stroke resolves overlapping labels. Unmarked pixels
remain the algorithm's decision. Previously removed subjects can be recovered by
new marks without Reset; source alpha is preserved and soft automatic alpha is
replaced rather than repeatedly multiplied. Empty input, malformed confidence and
stale results leave the draft intact. `StickerSegmentation.run` closes the engine
and input on success or failure. The selector only reads finished assets from the
local repository and commits a URI to an explicitly compatible editor. Each new
editor belongs in a separate feature module.

The keyboard's left toolbar button opens the saved-media panel in place of the
key area, using the measured keyboard height. The panel and Manage action are
hidden during normal typing. The host restores the wrapper's visibility when the
panel closes and computes IME insets from the visible panel rather than adding
its height to the keys. Search temporarily displays a compact local query row
with the keys; Done/Enter returns to results. All input remains captured locally
while the panel is open. New editors, IME dismissal and view recreation close it
and clear the query; password/null-input/locked fields cannot open it. These are
IME view modes, not main-app destinations or actions replayed by Forward.

## Soundboard

`feature-sounds` owns source-file decoding and trimming. A document/share URI is
copied to app-private temporary storage with a 32 MB bound; the platform extractor
and codec decode at most 60 seconds of mono/stereo 8–48 kHz audio. The source is
stored as canonical PCM16 WAV in the draft cache. Trimming copies complete PCM
frames into a new WAV, preserving the original draft source. Saved clips are
0.05–30 seconds and fit the repository’s existing 8 MB asset limit. Codec work is
bounded and off the UI thread; temporary files and native codec resources close
on failure as well as success. No external audio-processing dependency is added.

`MediaItem.durationMs` is optional in the unchanged version-1 index, with zero for
legacy sticker entries. Metadata updates preserve asset IDs, bytes, favorites and
recency. Feature descriptors choose MIME type/extension and per-feature search;
`PaletteMediaProvider` keeps URI MIME metadata consistent with the declared
attachment MIME. Sounds use `audio/wav`; images retain `image/png`.

`media-playback` is shared by the main app and selector, with no editor dependency.
A preview is an explicit, cancellable action, at most 30 seconds. It stops on
navigation, closing/searching/switching the panel, editor changes, screen-off and
focus loss. Preparation/seek and focus callbacks use generation guards; no state
restoration starts playback. On API 35, an IME can need a short-lived media-playback
foreground lease to acquire focus while another app is on top. It starts only
following Play, has a Stop notification, is not sticky, and ends when preview
ownership is released. No microphone permission or background playback mode exists.
See [Android audio focus](https://developer.android.com/media/optimize/audio-focus)
and the [current-IME foreground-service exemption](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start).

The main app owns sound library/editor/detail destinations in its bounded history.
Draft source and trim/name/tag/collection state survive recreation; invalid saved
or discarded drafts are never revisited. Back/Forward restores browsing/editing,
never import/save/play/share/delete. Editing metadata requires Save; trim-copy is
also explicit. The selector uses only saved sounds, with separate Play and Insert
controls. Insertion requires compatible advertised MIME types; unsupported fields
can preview and receive a Share hint. Password/null-input/locked-field restrictions
cover both features. Recents update after actual playback or accepted insertion.

## Adding GIFs later

Create a separate GIF feature/provider module, with its own remote search client,
credentials, download policy, attribution and caches. Keep online work outside the
IME process lifecycle. Save selected results through the core repository with an
`image/gif` format, and provide GIF-specific previews in its selector panel. The
current selector renders PNG and WAV assets; it is not a GIF decoder. Feature-specific UI must be supplied for each new kind.

## Storage and privacy

`files/palette/library.json` is a versioned atomic metadata index.
`files/palette/media/<UUID>.<extension>` contains immutable saved media. IDs and
extensions are validated before constructing paths. Save writes the asset first,
then atomically publishes its metadata; a failed metadata write removes the new
asset. Updates are serialized across app and keyboard instances in this process.
An unreadable index is reported instead of overwritten. Source photo permissions
are used only during import, and source URIs are not persisted.

The non-exported `${applicationId}.media` FileProvider exposes only the saved-media
directory. Rich insertion and explicit sharing grant access to one content URI.
Neither drafts nor other app-private files are within the provider paths. The
selector does not open in password/null-input fields or while the device is locked;
editor changes clear selector query/results. Recents update only after accepted
insertion or an actual, explicit sound preview. All current data is local and account-free; future account features
must clear navigation on account/server changes as specified in the shared contract.

Drafts have three independent byte-mask layers: must-keep, must-exclude and an
optional automatic result, each at most 1024 × 1024. Undo/redo retains at most twelve
snapshots with a combined 16 MiB budget. Strokes are one undo operation; cancelled
strokes restore all layers without adding history. An atomic draft snapshot retains
all layers across recreation. Legacy combined masks migrate as automatic results,
so old cutouts do not become permanent erase labels. Subtract removes keep marks;
Unmark clears either manual label; Clear keep clears positives; Reset clears all
labels and the automatic result. A save celebration is consumed once after the
actual save; browsing Back/Forward never repeats it or any save.
Navigation contains only screen/item identifiers, never save/send/play operations.
A saved or discarded editor is invalidated, so Forward cannot recreate or resave it.

## Product decisions

The [original brainstorm](https://chatgpt.com/share/6b18acb7-a4f0-83ea-b2a5-b2a535e715fd)
ended with separate Glyph launcher and keyboard/studio products. The current
instruction preserves Glyph's bundled keyboard and copies it to Palette. This
repository follows that instruction: one independent Palette app containing the
studio and copied keyboard, with no runtime dependency on Glyph.

The first implementation uses a small atomic local index behind `MediaRepository`
and a replaceable local segmentation adapter. Version 0.3 bundles a lightweight
ONNX subject model and native guided refinement. Room remains a possible future
storage implementation.
Native WhatsApp packs, app-specific sticker export, separate saved subject instances,
extra effects, GIF discovery and launcher shortcuts remain follow-up features.
The current scope includes static stickers and local sound clips, main-app
management, share/export and keyboard selection/preview.
