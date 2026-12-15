package com.focusproof.app.session

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Live read of the permissions the Setup screen explains. Runtime permissions
 * are Compose state; the system-grant checks (accessibility, DND) are plain
 * calls that the Setup screen re-reads every time it resumes.
 */
class PermissionState(context: Context) {

    private val appContext = context.applicationContext

    var cameraGranted by mutableStateOf(false)
        private set
    var activityRecognitionGranted by mutableStateOf(false)
        private set
    var phoneStateGranted by mutableStateOf(false)
        private set
    var notificationsGranted by mutableStateOf(false)
        private set

    fun refresh() {
        cameraGranted = granted(android.Manifest.permission.CAMERA)
        activityRecognitionGranted = granted(android.Manifest.permission.ACTIVITY_RECOGNITION)
        phoneStateGranted = granted(android.Manifest.permission.READ_PHONE_STATE)
        notificationsGranted = granted(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    fun granted(permission: String): Boolean =
        appContext.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun accessibilityEnabled(): Boolean {
        val expected = appContext.packageName + "/" +
            com.focusproof.app.blocking.AppBlockingService::class.java.name
        val enabled = Settings.Secure.getString(
            appContext.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty()
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    fun dndGranted(): Boolean =
        appContext.getSystemService(NotificationManager::class.java)
            ?.isNotificationPolicyAccessGranted == true

    /** Optional: without it some OEMs kill the session when the screen is off. */
    fun ignoringBatteryOptimizations(): Boolean {
        val pm = appContext.getSystemService(PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(appContext.packageName)
    }

    fun openAccessibilitySettings() = open(Settings.ACTION_ACCESSIBILITY_SETTINGS)

    fun openDndSettings() = open(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)

    fun openAppInfo() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", appContext.packageName, null),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { appContext.startActivity(intent) }
    }

    private fun open(action: String) {
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { appContext.startActivity(intent) }
    }
}
