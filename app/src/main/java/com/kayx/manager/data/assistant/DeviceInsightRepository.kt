package com.kayx.manager.data.assistant

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.StatFs
import java.io.File

/** Read-only device insights. Android does not expose trustworthy per-app battery drain or unrestricted per-app network history to ordinary apps. */
class DeviceInsightRepository(private val context: Context) {
    data class BatterySnapshot(val percent: Int?, val charging: Boolean, val status: String, val temperatureCelsius: Float?, val voltageMillivolts: Int?)
    data class StorageSnapshot(val totalBytes: Long, val usedBytes: Long, val freeBytes: Long)
    data class AppUsage(val label: String, val packageName: String, val foregroundMillis: Long, val lastUsedMillis: Long, val systemApp: Boolean)
    data class AppPermissionAudit(val label: String, val packageName: String, val systemApp: Boolean, val sensitivePermissions: List<String>)
    data class UsageReport(val accessGranted: Boolean, val apps: List<AppUsage>)

    fun batterySnapshot(): BatterySnapshot? {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val percent = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else null
        val status = when (intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
            else -> "Unknown"
        }
        val temperature = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1).takeIf { it >= 0 }?.div(10f)
        val voltage = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1).takeIf { it >= 0 }
        return BatterySnapshot(percent, status == "Charging" || status == "Full", status, temperature, voltage)
    }

    fun storageSnapshot(path: File = Environment.getExternalStorageDirectory()): StorageSnapshot? = runCatching {
        val stats = StatFs(path.absolutePath)
        val total = stats.totalBytes.coerceAtLeast(0L)
        val free = stats.availableBytes.coerceIn(0L, total)
        StorageSnapshot(total, (total - free).coerceAtLeast(0L), free)
    }.getOrNull()

    fun hasUsageAccess(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun appUsageLast24Hours(limit: Int = 12): UsageReport {
        if (!hasUsageAccess()) return UsageReport(false, emptyList())
        val now = System.currentTimeMillis()
        val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val stats = manager.queryAndAggregateUsageStats(now - DAY_MILLIS, now)
        val pm = context.packageManager
        val rows = stats.values.mapNotNull { usage ->
            val info = runCatching { pm.getApplicationInfo(usage.packageName, 0) }.getOrNull() ?: return@mapNotNull null
            if (usage.totalTimeInForeground <= 0L) return@mapNotNull null
            AppUsage(
                runCatching { pm.getApplicationLabel(info).toString() }.getOrDefault(usage.packageName),
                usage.packageName, usage.totalTimeInForeground, usage.lastTimeUsed,
                info.flags and ApplicationInfo.FLAG_SYSTEM != 0
            )
        }.sortedByDescending { it.foregroundMillis }.take(limit.coerceIn(1, 50))
        return UsageReport(true, rows)
    }

    fun appPermissionAudit(limit: Int = 12): List<AppPermissionAudit> {
        val pm = context.packageManager
        return pm.getInstalledApplications(0).mapNotNull { app ->
            val permissions = runCatching {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions?.toSet().orEmpty()
            }.getOrDefault(emptySet())
            val indicators = sensitivePermissionIndicators(permissions)
            if (indicators.isEmpty()) return@mapNotNull null
            AppPermissionAudit(
                runCatching { pm.getApplicationLabel(app).toString() }.getOrDefault(app.packageName),
                app.packageName, app.flags and ApplicationInfo.FLAG_SYSTEM != 0, indicators
            )
        }.sortedWith(compareByDescending<AppPermissionAudit> { it.sensitivePermissions.size }.thenBy { it.label.lowercase() })
            .take(limit.coerceIn(1, 50))
    }

    companion object {
        private const val DAY_MILLIS = 24L * 60L * 60L * 1000L
        /** Requested sensitive capabilities are review signals, not proof of malicious behavior. */
        fun sensitivePermissionIndicators(permissions: Set<String>): List<String> {
            val labels = linkedMapOf(
                "android.permission.READ_SMS" to "Read SMS",
                "android.permission.RECEIVE_SMS" to "Receive SMS",
                "android.permission.SEND_SMS" to "Send SMS",
                "android.permission.READ_CALL_LOG" to "Read call log",
                "android.permission.WRITE_CALL_LOG" to "Modify call log",
                "android.permission.READ_CONTACTS" to "Read contacts",
                "android.permission.WRITE_CONTACTS" to "Modify contacts",
                "android.permission.RECORD_AUDIO" to "Microphone",
                "android.permission.CAMERA" to "Camera",
                "android.permission.ACCESS_FINE_LOCATION" to "Precise location",
                "android.permission.ACCESS_BACKGROUND_LOCATION" to "Background location",
                "android.permission.READ_PHONE_STATE" to "Phone state",
                "android.permission.REQUEST_INSTALL_PACKAGES" to "Install packages"
            )
            return labels.filterKeys { it in permissions }.values.toList()
        }
    }
}
