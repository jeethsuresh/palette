// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.media

import android.net.Uri
import androidx.core.content.FileProvider

/** Keep URI MIME metadata consistent with the feature's attachment contract. */
class PaletteMediaProvider : FileProvider() {
    override fun getType(uri: Uri): String? {
        val fallback = super.getType(uri) // Preserve FileProvider's canonical path validation.
        val extension = uri.lastPathSegment?.substringAfterLast('.', "")
        return PaletteFeatures.installed.asSequence().flatMap { it.formats.entries.asSequence() }
            .firstOrNull { it.value == extension }?.key ?: fallback
    }
}
