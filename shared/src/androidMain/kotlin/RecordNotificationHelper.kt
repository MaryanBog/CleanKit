package com.lockrion.cleanrec.common

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import java.util.Locale

internal object RecordNotificationHelper {

    private const val CHANNEL_ID = "cleanrec_recording_channel_v2"

    fun buildNotification(context: Context, isWaiting: Boolean, delaySeconds: Int = 5): Notification {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val strings = loadNotifStrings()

        val channelName = strings["notif_channel_name"] ?: "CleanKit Screen Recording"
        val title = if (isWaiting) {
            (strings["notif_wait_title"] ?: "CleanKit: Starting in 5s...").replace("5", delaySeconds.toString())
        } else {
            strings["notif_rec_title"] ?: "CleanKit: Recording screen"
        }
        val body = if (isWaiting) {
            strings["notif_wait_body"] ?: "Open your target app — recording will start automatically"
        } else {
            strings["notif_rec_body"] ?: "Tap Stop to finish and save the video"
        }
        val stopLabel = strings["notif_action_stop"] ?: "Stop"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                channelName,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                setSound(null, null)
                enableVibration(false)
            }
            manager.createNotificationChannel(channel)
        }

        val stopIntent = Intent(context, ScreenRecordService::class.java).apply {
            action = ScreenRecordService.ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            context,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .addAction(android.R.drawable.ic_media_pause, stopLabel, stopPendingIntent)
            .setOngoing(true)
            .apply {
                if (!isWaiting) {
                    setWhen(System.currentTimeMillis())
                    setUsesChronometer(true)
                }
            }
            .build()
    }

    private fun loadNotifStrings(): Map<String, String> {
        val lang = Locale.getDefault().language.lowercase()
        val path = if (lang == "en") "values/strings.xml" else "values-$lang/strings.xml"
        val stream = javaClass.classLoader?.getResourceAsStream(path)
            ?: javaClass.classLoader?.getResourceAsStream("values/strings.xml")
            ?: return emptyMap()

        val xmlText = stream.bufferedReader().use { it.readText() }
        val regex = Regex("""<string name="([^"]+)">([^<]*)</string>""")
        return regex.findAll(xmlText).associate { it.groupValues[1] to it.groupValues[2] }
    }
}
