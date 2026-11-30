package com.kayx.manager.feature.filebrowser

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import java.util.Locale

internal object OfflineDeviceAssistant {
    fun handle(context: Context, raw: String): String? {
        val q = raw.trim()
        val lower = q.lowercase(Locale.ROOT)
        if (listOf("battery", "बैटरी", "charge kitna", "charge kitni").any(lower::contains)) {
            val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val pct = if (level >= 0 && scale > 0) level * 100 / scale else null
            val status = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            return if (pct == null) "Battery level abhi read nahi ho paya." else
                "Phone battery " + pct + "% hai" + if (charging) " aur charging par hai." else ", charging par nahi hai."
        }
        val number = Regex("(?:\\+?\\d[\\d ()-]{7,}\\d)").find(q)?.value?.replace(Regex("[^+0-9]"), "")
        if (number != null && listOf("call", "phone", "dial", "कॉल", "फोन लगाओ", "कॉल करो").any(lower::contains)) {
            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return "Dialer khol diya hai. Call karne ke liye dialer mein Call dabayein."
        }
        if (number != null && listOf("sms", "text", "message", "मैसेज", "संदेश").any(lower::contains) &&
            !lower.contains("whatsapp") && !lower.contains("व्हाट्सएप")) {
            val body = extractMessage(q)
            context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (body.isNotBlank()) putExtra("sms_body", body)
            })
            return "SMS app khol diya hai" + if (body.isNotBlank()) " aur message draft bhar diya hai. Review karke Send dabayein." else "."
        }
        if (number != null && (lower.contains("whatsapp") || lower.contains("व्हाट्सएप"))) {
            val body = extractMessage(q)
            val url = "https://wa.me/" + number.removePrefix("+") + if (body.isNotBlank()) "?text=" + Uri.encode(body) else ""
            val send = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                setPackage("com.whatsapp")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(send)
            return "WhatsApp chat khol di hai" + if (body.isNotBlank()) " aur message draft add kiya hai. Review karke Send dabayein." else "."
        }
        if (listOf("phone model", "which phone", "mera phone kaunsa", "फोन कौन सा", "device model").any(lower::contains)) {
            return "Device: " + Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")."
        }
        return null
    }

    private fun extractMessage(q: String): String {
        val match = Regex("(?:message|msg|मैसेज|संदेश)(?:\\s+(?:saying|that|likho|लिखो))?\\s*[:：-]?\\s*[\\\"“'](.+?)[\\\"”']",
            RegexOption.IGNORE_CASE).find(q)
        return match?.groupValues?.getOrNull(1).orEmpty()
    }
}
