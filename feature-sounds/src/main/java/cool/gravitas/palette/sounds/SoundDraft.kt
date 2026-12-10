// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.sounds

import java.io.File

class SoundDraft(val id: String, val sound: PcmSound, val source: File,
    var name: String = "New sound", var tags: String = "", var collection: String = "My sounds",
    var startMs: Int = 0, var endMs: Int = minOf(30_000, sound.durationMs.toInt())) {
    val validRange get() = startMs >= 0 && endMs <= sound.durationMs && endMs - startMs in 50..30_000
}

fun soundTime(ms: Long): String = java.lang.String.format(java.util.Locale.ROOT, "%.2f s", ms / 1000.0)
