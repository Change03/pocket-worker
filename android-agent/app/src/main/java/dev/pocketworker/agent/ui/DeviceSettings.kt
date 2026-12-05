package dev.pocketworker.agent.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings

internal class DeviceSettings(private val activity: Activity) {
    private val appUri get() = Uri.fromParts("package", activity.packageName, null)

    private fun open(intent: Intent): Boolean = try {
        activity.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }

    fun accessibility() = open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    fun appInfo() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appUri))
    fun chargingDisplay(): Boolean {
        val enabled = Settings.Global.getInt(activity.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        return if (enabled) open(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) else open(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
    }
    fun battery(): Boolean {
        if (activity.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(activity.packageName)) return true
        return open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, appUri)) || appInfo()
    }
}
