# Signed Palette releases

Palette is published from `jeethsuresh/palette` and installed through Bazaar at
https://apps.gravitas.cool/apps/palette. It is independent of Glyph. Its Android
package is `cool.gravitas.palette`; the APK asset is `palette-android.apk`.

`release-certificate.sha256` pins Palette's permanent release certificate. The
protected local backup is in ignored `.signing/` (directory 0700; files 0600).
Back up that directory securely. Never commit or publish it, and never replace
this key for an update. GitHub's main-only `android-release` environment stores
`RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` and
`RELEASE_KEY_PASSWORD`. The alias is `palette-release`.

For a later release, explicitly increase versionName and versionCode in
`app/build.gradle.kts`, update the matching `changelog.json`, run the relevant
checks, and merge after required CI passes. Main automatically checks immutable
version progression, tests before loading signing secrets, builds the signed
release, verifies APK package/version/minimum SDK/certificate and non-debuggable
status, and uploads a draft. It publishes only after all asset digests and sizes
match. Existing tags, draft releases and assets are never overwritten.

Each release contains the APK, source-version changelog, `SHA256SUMS` and a
`release-manifest.json` identifying its source commit, package, certificate,
version, APK size and SHA-256. Bazaar independently verifies and pins that identity.
A GitHub release webhook and Bazaar's periodic polling discover future releases.
No account or notification backend is needed by Palette itself.

The previous debug preview uses a development certificate. An installed debug
preview must be removed once before installing the permanently signed release;
export any saved stickers first. Later Bazaar releases update in place.
