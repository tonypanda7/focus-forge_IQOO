package com.focusproof.app.dnd

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Build

/**
 * "Quiet during a session" using SILENT mode, not Do Not Disturb.
 *
 * Do Not Disturb (INTERRUPTION_FILTER_NONE) can mute media as well, which killed
 * the calm-music player and the gentle beep nudge exactly when they were needed.
 * Silent mode instead:
 *   * sets the ringer (calls + notifications) to silent, so the phone does not
 *     ring during a session, and
 *   * leaves the MEDIA stream untouched, so music and the nudge still play.
 *
 * The previous ringer mode and volume are stored and restored afterwards.
 */
class SilentModeController(context: Context) {

    private val appContext = context.applicationContext
    private val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val nm = appContext.getSystemService(NotificationManager::class.java)

    private var savedRingerMode: Int? = null
    private var savedRingVolume: Int? = null

    /** True when the app may change the ringer (normal permission, no prompt). */
    fun canChangeRinger(): Boolean = audio != null

    /** Kept for the setup UI: DND is no longer used, so this is always true. */
    fun isEnabled(): Boolean = audio != null

    fun requestAccess() {
        // No system permission screen needed for silent mode.
    }

    /** Silent for the duration of a session. Media keeps playing. */
    fun enable() {
        val am = audio ?: return
        runCatching {
            savedRingerMode = am.ringerMode
            if (am.getStreamMaxVolume(AudioManager.STREAM_RING) > 0) {
                savedRingVolume = am.getStreamVolume(AudioManager.STREAM_RING)
            }
            // Vibrate-only/silent depends on the device; SILENT is quietest.
            am.ringerMode = AudioManager.RINGER_MODE_SILENT
            // Some phones restore a ring volume on mode change; pin it down.
            if (am.getStreamMaxVolume(AudioManager.STREAM_RING) > 0) {
                am.setStreamVolume(AudioManager.STREAM_RING, 0, 0)
            }
        }
        // Also silence notification interruptions without touching media.
        runCatching {
            if (nm?.isNotificationPolicyAccessGranted == true) {
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            }
        }
    }

    /** Put the ringer back exactly as it was. */
    fun restore() {
        val am = audio ?: return
        runCatching {
            savedRingVolume?.let { vol ->
                if (am.getStreamMaxVolume(AudioManager.STREAM_RING) > 0) {
                    am.setStreamVolume(AudioManager.STREAM_RING, vol, 0)
                }
            }
            savedRingerMode?.let { mode -> am.ringerMode = mode }
        }
        savedRingerMode = null
        savedRingVolume = null
    }

    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
}
