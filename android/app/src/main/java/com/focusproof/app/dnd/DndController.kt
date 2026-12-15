package com.focusproof.app.dnd

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

/**
 * F4 "Turn on Do Not Disturb".
 *
 * setInterruptionFilter(NONE) requires the app to be granted notification
 * policy access (ACCESS_NOTIFICATION_POLICY). The user grants it once in the
 * system dialog; [isEnabled] is used by the UI to show the grant button.
 */
class DndController(context: Context) {

    private val appContext = context.applicationContext
    private val nm = appContext.getSystemService(NotificationManager::class.java)

    fun isEnabled(): Boolean = nm?.isNotificationPolicyAccessGranted == true

    fun requestAccess() {
        if (isEnabled()) return
        val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appContext.startActivity(intent) }
    }

    /** Quiet mode for the duration of a session. */
    fun enable() {
        setFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
    }

    /** Restore "all notifications" — called when a session ends or is cancelled. */
    fun restore() {
        setFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
    }

    private fun setFilter(filter: Int) {
        if (!isEnabled()) return
        try {
            nm?.setInterruptionFilter(filter)
        } catch (_: SecurityException) {
            // Access was revoked while the session ran; nothing else to do.
        }
    }

    /** True when the system itself supports the API (always on API 23+). */
    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
}
