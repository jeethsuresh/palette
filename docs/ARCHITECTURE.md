# Modules and extension points

| Module | Owns | Depends on |
| --- | --- | --- |
| `app` | Main app shell, safe destination navigation, setup, library/detail screens and Android import/share/export flows | Core, stickers, keyboard, Studio UI |
| `media-core` | Feature descriptors, opaque assets, metadata, local atomic repository, search/favorites/recents, MIME policy and scoped URI provider | AndroidX Core |
| `feature-stickers` | Bounded photo import, inclusion/erase masks, draft files, cutout canvas, editor controls, optional subject segmentation, PNG rendering | Core, Studio UI, ExifInterface, ML Kit |
| `keyboard-media` | Saved-media selector, asynchronous thumbnails, local search, image insertion and failure feedback | Core, Studio UI, AndroidX Core |
| `keyboard` | Vendored Glyph/HeliBoard typing engine and a small selector host/lifecycle adapter | Keyboard media |
| `studio-ui` | Shared colors, typography, vector icons, button feedback and decorative artwork | Android platform only |

Neither the keyboard engine nor the selector depends on the sticker editor or
ML Kit. ML work is confined to the main app. The sticker module exposes a
`SegmentationEngine` interface returning an input-sized confidence mask;
`StickerSegmentation.create()` selects the current ML Kit adapter. A bundled
ONNX/TFLite engine can replace it without changing the editor or IME. `StickerSegmentation.run`
prepares a cropped, neutral-matted image from the current remaining pixels and maps
the confidence result back to the original photo coordinates. Its result is bounded
by the prior edits and inclusion mask, so neither erased nor unselected pixels can
be resurrected by a model. Soft edge alpha is capped rather than repeatedly multiplied.
Empty input, malformed confidence and stale results leave the draft intact; model
and temporary bitmap resources close on success and failure. The selector only reads finished
assets from the local repository and commits a URI to an explicitly compatible
editor. Each new editor belongs in a separate feature module.

## Adding sounds next

Create `feature-sounds` for import/trim/name/collection management in the main app.
Add its descriptor to the installed-feature registry (`PaletteFeatures`) with MIME
types and safe file extensions. The repository's `save(feature, mimeType, bytes,
...)` stores opaque assets and needs no schema change for a new feature. Add an
app destination and a keyboard panel for sound selection/preview. Keep playback
and attachment delivery as explicit actions: browsing or Forward must never play
or send a clip. Do not treat arbitrary audio attachment support as guaranteed by
the keyboard host; negotiate MIME types and keep share/export available.

## Adding GIFs later

Create a separate GIF feature/provider module, with its own remote search client,
credentials, download policy, attribution and caches. Keep online work outside the
IME process lifecycle. Save selected results through the core repository with an
`image/gif` format, and provide GIF-specific previews in its selector panel. The
current PNG selector is the first implementation; it is not a GIF decoder or a
placeholder soundboard. Feature-specific UI must be supplied for each new kind.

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
insertion. All current data is local and account-free; future account features
must clear navigation on account/server changes as specified in the shared contract.

Drafts have at most twelve undo snapshots, each containing an edit mask and an
optional inclusion mask (at most two 1024 × 1024 byte arrays). Strokes are one undo
operation; cancelled strokes restore both masks without adding history. App-private
draft files retain the source and both masks across recreation. Clear mask removes
the inclusion guide; Reset restores the entire photo. Restore explicitly restores
photo pixels inside the current guide. A save celebration is consumed once after
the actual save; browsing Back/Forward never repeats it or any save.
Navigation contains only screen/item identifiers, never save/send/play operations.
A saved or discarded editor is invalidated, so Forward cannot recreate or resave it.

## Product decisions

The [original brainstorm](https://chatgpt.com/share/6b18acb7-a4f0-83ea-b2a5-b2a535e715fd)
ended with separate Glyph launcher and keyboard/studio products. The current
instruction preserves Glyph's bundled keyboard and copies it to Palette. This
repository follows that instruction: one independent Palette app containing the
studio and copied keyboard, with no runtime dependency on Glyph.

The first implementation uses a small atomic local index behind `MediaRepository`
and the replaceable ML Kit segmentation adapter. Room and a bundled ONNX model
were options discussed in the brainstorm, rather than committed requirements.
Native WhatsApp packs, app-specific sticker export, multiple-subject selection,
extra effects, GIF discovery, audio editing/playback, and launcher shortcuts are
follow-up features. The current scope is static sticker creation, organization,
share/export, and keyboard selection.
