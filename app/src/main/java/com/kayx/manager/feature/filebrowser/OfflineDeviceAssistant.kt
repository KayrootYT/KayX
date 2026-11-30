package com.kayx.manager.feature.filebrowser

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.Cursor
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.ContactsContract
import java.util.Locale

internal object OfflineDeviceAssistant {
    fun requiresContactsPermission(raw: String): Boolean {
        val q = raw.lowercase(Locale.ROOT)
        val action = listOf("call", "phone", "dial", "कॉल", "फोन लगाओ", "कॉल करो", "whatsapp", "व्हाट्सएप", "message", "msg", "मैसेज").any(q::contains)
        return action && !Regex("(?:\\+?\\d[\\d ()-]{7,}\\d)").containsMatchIn(raw)
    }

    fun handle(context: Context, raw: String): String? {
        val q = raw.trim()
        val lower = q.lowercase(Locale.ROOT)
        if (listOf("battery", "बैटरी", "charge kitna", "charge kitni").any(lower::contains)) {
            val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val pct = if (level >= 0 && scale > 0) level * 100 / scale else null
            val state = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = state == BatteryManager.BATTERY_STATUS_CHARGING || state == BatteryManager.BATTERY_STATUS_FULL
            return if (pct == null) "Battery level abhi read nahi ho paya." else
                "Phone battery " + pct + "% hai" + if (charging) " aur charging par hai." else ", charging par nahi hai."
        }
        if (listOf("notification", "notifications", "सूचना", "नोटिफिकेशन").any(lower::contains)) {
            val digest = context.getSharedPreferences("kayx_notification_digest", Context.MODE_PRIVATE).getString("latest", null)
            return digest ?: "Notification access abhi enable nahi hai ya koi nayi notification capture nahi hui."
        }
        val number = Regex("(?:\\+?\\d[\\d ()-]{7,}\\d)").find(q)?.value?.replace(Regex("[^+0-9]"), "")
        val contact = if (number == null && requiresContactsPermission(q)) resolveContact(context, q) else null
        val recipient = number ?: contact?.first
        if (recipient != null && listOf("call", "phone", "dial", "कॉल", "फोन लगाओ", "कॉल करो").any(lower::contains)) {
            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$recipient")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return "Dialer khol diya hai: " + (contact?.second ?: recipient) + ". Call dabakar confirm karein."
        }
        if (recipient != null && listOf("sms", "text", "message", "मैसेज", "संदेश").any(lower::contains) &&
            !lower.contains("whatsapp") && !lower.contains("व्हाट्सएप")) {
            val body = extractMessage(q)
            context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$recipient")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (body.isNotBlank()) putExtra("sms_body", body)
            })
            return "SMS draft khol diya hai: " + (contact?.second ?: recipient) + ". Review karke Send dabayein."
        }
        if (recipient != null && (lower.contains("whatsapp") || lower.contains("व्हाट्सएप"))) {
            val body = extractMessage(q)
            val url = "https://wa.me/" + recipient.removePrefix("+") + if (body.isNotBlank()) "?text=" + Uri.encode(body) else ""
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage("com.whatsapp").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return "WhatsApp chat khol di hai: " + (contact?.second ?: recipient) + ". Review karke Send dabayein."
        }
        if (listOf("phone model", "which phone", "mera phone kaunsa", "फोन कौन सा", "device model").any(lower::contains)) {
            return "Device: " + Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")."
        }
        return null
    }

    private fun resolveContact(context: Context, raw: String): Pair<String, String>? {
        val query = Regex("(?i)(?:call|phone|dial|whatsapp|message|msg|कॉल|फोन|व्हाट्सएप|मैसेज)(?:\\s+(?:to|करो|लगाओ|भेजो))?\\s+(.+?)(?:\\s+(?:on whatsapp|via whatsapp|को मैसेज|को कॉल).*)?$")
            .find(raw)?.groupValues?.getOrNull(1)?.trim()?.trim('"', '\'', ' ') ?: return null
        if (query.length < 2) return null
        val cursor: Cursor = context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
            arrayOf("%$query%"),
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE NOCASE ASC"
        ) ?: return null
        cursor.use {
            if (!it.moveToFirst()) return null
            val name = it.getString(0) ?: return null
            val phone = it.getString(1)?.replace(Regex("[^+0-9]"), "") ?: return null
            if (it.moveToNext() && !it.getString(0).equals(name, true)) return null
            return phone to name
        }
    }

    private fun extractMessage(q: String): String =
        Regex("(?:message|msg|मैसेज|संदेश)(?:\\s+(?:saying|that|likho|लिखो))?\\s*[:：-]?\\s*[\\\"“'](.+?)[\\\"”']", RegexOption.IGNORE_CASE)
            .find(q)?.groupValues?.getOrNull(1).orEmpty()
}
