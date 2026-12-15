package com.focusproof.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Tiny SharedPreferences wrapper: the laptop URL, blocked apps, starred
 * contacts and the "blocking session active" flag read by
 * [com.focusproof.app.blocking.AppBlockingService].
 */
class Prefs(context: Context) {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("focusproof", Context.MODE_PRIVATE)

    var wsUrl: String
        get() = sp.getString(KEY_WS_URL, DEFAULT_WS_URL) ?: DEFAULT_WS_URL
        set(value) = sp.edit { putString(KEY_WS_URL, value) }

    /** Blocking is active only between session start and report. */
    var blockingSessionActive: Boolean
        get() = sp.getBoolean(KEY_BLOCKING_ACTIVE, false)
        set(value) = sp.edit { putBoolean(KEY_BLOCKING_ACTIVE, value) }

    fun blockedApps(): MutableSet<String> =
        sp.getStringSet(KEY_BLOCKED_APPS, Defaults.blockedApps)?.toMutableSet()
            ?: Defaults.blockedApps.toMutableSet()

    fun setBlockedApps(packages: Set<String>) =
        sp.edit { putStringSet(KEY_BLOCKED_APPS, packages.toSet()) }

    fun starredContacts(): MutableSet<String> =
        sp.getStringSet(KEY_STARRED, emptySet())?.toMutableSet() ?: mutableSetOf()

    fun setStarredContacts(values: Set<String>) =
        sp.edit { putStringSet(KEY_STARRED, values.toSet()) }

    /** User opted into call detection (needs READ_PHONE_STATE). */
    var callDetectionEnabled: Boolean
        get() = sp.getBoolean(KEY_CALL_DETECT, false)
        set(value) = sp.edit { putBoolean(KEY_CALL_DETECT, value) }

    /** "Sound nudge" toggle (default on), persisted for next sessions. */
    var nudgeEnabled: Boolean
        get() = sp.getBoolean(KEY_NUDGE, true)
        set(value) = sp.edit { putBoolean(KEY_NUDGE, value) }

    companion object {
        const val DEFAULT_WS_URL = "ws://192.168.1.2:8000/ws"
        private const val KEY_WS_URL = "ws_url"
        private const val KEY_BLOCKING_ACTIVE = "blocking_active"
        private const val KEY_BLOCKED_APPS = "blocked_apps"
        private const val KEY_STARRED = "starred_contacts"
        private const val KEY_CALL_DETECT = "call_detect"
        private const val KEY_NUDGE = "sound_nudge"
    }
}

object Defaults {
    /** Human-readable names for the built-in blocking suggestions (F4). */
    val knownBlockedApps: List<Pair<String, String>> = listOf(
        "com.instagram.android" to "Instagram",
        "com.zhiliaoapp.musically" to "TikTok",
        "com.google.android.youtube" to "YouTube",
        "com.whatsapp" to "WhatsApp",
    )

    /** Pre-selected blocked apps for the demo. */
    val blockedApps: Set<String> = setOf(
        "com.instagram.android",
        "com.zhiliaoapp.musically",
        "com.google.android.youtube",
    )
}
