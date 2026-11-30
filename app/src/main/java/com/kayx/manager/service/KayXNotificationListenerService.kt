package com.kayx.manager.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.text.DateFormat
import java.util.Date

/** Stores a short local-only notification digest after the user enables Android notification access. */
class KayXNotificationListenerService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val extras = sbn.notification.extras
        val title = extras.getCharSequence("android.title")?.toString()?.take(100).orEmpty()
        val body = extras.getCharSequence("android.text")?.toString()?.take(240).orEmpty()
        if (title.isBlank() && body.isBlank()) return
        val prefs = getSharedPreferences("kayx_notification_digest", MODE_PRIVATE)
        val previous = prefs.getString("latest", "").orEmpty()
        val line = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(sbn.postTime)) + " · " + sbn.packageName + ": " + title + " " + body
        prefs.edit().putString("latest", (line + "\n" + previous).lineSequence().take(12).joinToString("\n")).apply()
    }
    override fun onNotificationRemoved(sbn: StatusBarNotification) = Unit
}
