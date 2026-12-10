// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.playback

import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.app.KeyguardManager
import android.os.Build
import android.media.*
import android.os.Handler
import android.os.Looper
import java.io.File

/** One short preview. Playback starts only from an explicit user action, never restoration. */
class ClipPlayer(context: Context) {
    private val context = context.applicationContext
    private var lease: String? = null
    private var screenReceiver: BroadcastReceiver? = null
    private val audio = context.applicationContext.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private var generation = 0
    val isPlaying get() = runCatching { player?.isPlaying == true }.getOrDefault(false)
    var activeKey: String? = null
        private set
    var onChanged: () -> Unit = {}
    var onError: (String) -> Unit = {}
    var onStarted: (String) -> Unit = {}

    fun toggle(key: String, file: File, startMs: Int = 0, endMs: Int = 30_000) {
        if (activeKey == key) { stop(); return }
        play(key, file, startMs, endMs)
    }
    fun play(key: String, file: File, startMs: Int = 0, endMs: Int = 30_000) {
        stop()
        val ticket = generation
        try {
            require(!context.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
            val receiver = object : BroadcastReceiver() { override fun onReceive(context: Context?, intent: Intent?) { stop() } }
            screenReceiver = receiver
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED)
            else { @Suppress("DEPRECATION") context.registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_OFF)) }
            require(file.isFile && startMs >= 0 && endMs > startMs && endMs - startMs <= 30_000)
            val current = MediaPlayer()
            player = current; activeKey = key; onChanged()
            current.setAudioAttributes(attributes)
            current.setDataSource(file.path)
            var started = false
            var waitingForLease = false
            fun begin(withLease: Boolean = false) {
                if (generation != ticket || player !== current || started || waitingForLease) return
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attributes).setWillPauseWhenDucked(true).setOnAudioFocusChangeListener({ change -> if (change < 0 && generation == ticket) stop() }, handler).build()
                focus = request
                if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                    audio.abandonAudioFocusRequest(request); focus = null
                    if (withLease) { fail("Audio is busy. Try again."); return }
                    val token = "${System.identityHashCode(this)}-$ticket"
                    lease = token; waitingForLease = true
                    try {
                        PreviewGuardService.acquire(context, token, {
                            waitingForLease = false
                            if (generation == ticket) begin(true) else PreviewGuardService.release(token)
                        }, { if (generation == ticket) stop() })
                    } catch (_: Exception) { waitingForLease = false; fail("Could not start this preview. Try playing it in Palette.") }
                    return
                }
                try {
                    started = true; current.start(); onChanged(); onStarted(key)
                    val remaining = minOf(endMs, current.duration) - startMs
                    handler.postDelayed({ if (generation == ticket) stop() }, remaining.coerceAtLeast(1).toLong())
                } catch (_: Exception) { fail("Could not play this sound") }
            }
            current.setOnPreparedListener {
                if (generation != ticket) return@setOnPreparedListener
                if (startMs >= it.duration) { fail("This clip is empty"); return@setOnPreparedListener }
                if (startMs > 0) { it.setOnSeekCompleteListener { begin() }; it.seekTo(startMs.toLong(), MediaPlayer.SEEK_CLOSEST) }
                else begin()
            }
            current.setOnCompletionListener { if (generation == ticket) stop() }
            current.setOnErrorListener { _, _, _ -> if (generation == ticket) fail("Could not play this sound"); true }
            current.prepareAsync()
            handler.postDelayed({ if (generation == ticket && !started) fail("Could not prepare this sound") }, 15_000)
        } catch (_: Exception) { fail("Could not play this sound") }
    }
    private fun fail(message: String) { stop(); onError(message) }
    fun stop() {
        generation++; handler.removeCallbacksAndMessages(null)
        screenReceiver?.let { runCatching { context.unregisterReceiver(it) } }; screenReceiver = null
        val old = player; player = null
        runCatching { old?.release() }
        focus?.let { audio.abandonAudioFocusRequest(it) }; focus = null
        lease?.let { PreviewGuardService.release(it) }; lease = null
        if (activeKey != null) { activeKey = null; onChanged() }
    }
}
