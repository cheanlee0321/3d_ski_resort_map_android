package app.skiresort3d.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import app.skiresort3d.MainActivity
import app.skiresort3d.R
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Receives FCM notifications for captain route updates (`team_route_updated`)
 * and group recording invites (`group_recording_invite`) (Spec §6, §7, §9).
 */
class SkiResortMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val title = message.notification?.title ?: message.data["title"] ?: "3D Ski Resort Team"
        val body = message.notification?.body ?: message.data["body"] ?: "Team update available"
        showAlert(title, body)
    }

    override fun onNewToken(token: String) {
        // Token refresh hook for future topic subscriptions.
    }

    private fun showAlert(title: String, body: String) {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Team Alerts", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        mgr.notify((System.currentTimeMillis() and 0x7FFFFFFF).toInt(), notif)
    }

    companion object {
        private const val CHANNEL_ID = "team_alerts"
    }
}
