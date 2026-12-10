// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.playback

import android.app.*
import android.content.*
import android.os.IBinder

/** A short lease for Android 15 IME audio focus. Started only by an explicit Play action. */
class PreviewGuardService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Sound previews", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, PreviewGuardService::class.java).setAction(STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Palette sound preview").setContentText("Tap Stop to end the preview")
            .setOnlyAlertOnce(true).setOngoing(true).setCategory(Notification.CATEGORY_TRANSPORT)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build()).build()
        startForeground(NOTIFICATION, notification)
        if (intent?.action == STOP) {
            holders.values.toList().forEach { it.stop() }; holders.clear(); stopSelf()
        } else {
            holders.values.toList().forEach { holder -> if (holder.bound == null) { holder.bound = this; holder.ready() } }
            if (holders.isEmpty()) stopSelf()
        }
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        holders.values.filter { it.bound === this }.toList().forEach { it.stop() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
    companion object {
        private const val CHANNEL = "palette_sound_previews"
        private const val NOTIFICATION = 5201
        private const val STOP = "cool.gravitas.palette.STOP_PREVIEW"
        private class Holder(val ready: () -> Unit, val stop: () -> Unit, var bound: PreviewGuardService? = null)
        private val holders = LinkedHashMap<String, Holder>()
        internal fun acquire(context: Context, token: String, ready: () -> Unit, stop: () -> Unit) {
            holders[token] = Holder(ready, stop)
            try { context.startForegroundService(Intent(context, PreviewGuardService::class.java)) }
            catch (error: Exception) { holders.remove(token); throw error }
        }
        internal fun release(token: String) {
            val service = holders.remove(token)?.bound
            if (holders.isEmpty()) service?.stopSelf()
        }
    }
}
