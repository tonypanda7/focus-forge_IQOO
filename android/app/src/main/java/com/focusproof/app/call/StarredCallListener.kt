package com.focusproof.app.call

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.concurrent.Executor

/**
 * F5: starred-contact call pause.
 *
 * Watches the call state and pauses the session on an incoming call from a
 * starred contact, resuming when the call ends.
 *
 * * API 31+: [TelephonyCallback] (CALL_STATE_LISTENER).
 * * API 26-30: the deprecated (but supported) [android.telephony.PhoneStateListener].
 * Both need READ_PHONE_STATE and are registered on the main looper.
 *
 * Android does not give third-party apps the caller's number on modern
 * versions unless they hold the default-dialer role, so "starred contact"
 * matching within [onCallStart] falls back to "any incoming call while at
 * least one starred contact exists". The in-app demo button exercises the same
 * start/end path so the video does not depend on a real call.
 */
class StarredCallListener(
    context: Context,
    private val onCallStart: (who: String) -> Unit,
    private val onCallEnd: () -> Unit,
) {

    private val appContext = context.applicationContext
    private val telephony =
        appContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    private val mainExecutor: Executor = ContextCompat.getMainExecutor(appContext)

    private var starred: Set<String> = emptySet()
    private var lastState = TelephonyManager.CALL_STATE_IDLE
    private var registered = false
    private var callback: TelephonyCallback? = null

    @Suppress("DEPRECATION")
    private val legacyListener = object : android.telephony.PhoneStateListener() {
        override fun onCallStateChanged(state: Int, phoneNumber: String?) {
            handleState(state, phoneNumber)
        }
    }

    fun setStarred(contacts: Set<String>) {
        starred = contacts
    }

    fun start() {
        val tm = telephony ?: return
        if (registered) return
        if (!hasPermission()) {
            Log.w(TAG, "READ_PHONE_STATE not granted; call pause disabled")
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) = handleState(state, null)
                }
                tm.registerTelephonyCallback(mainExecutor, cb)
                callback = cb
            } else {
                @Suppress("DEPRECATION")
                tm.listen(legacyListener, android.telephony.PhoneStateListener.LISTEN_CALL_STATE)
            }
            registered = true
            lastState = TelephonyManager.CALL_STATE_IDLE
        } catch (e: SecurityException) {
            Log.w(TAG, "call listener blocked: ${e.message}")
        }
    }

    @Suppress("DEPRECATION")
    fun stop() {
        if (!registered) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                callback?.let { telephony?.unregisterTelephonyCallback(it) }
            } else {
                telephony?.listen(legacyListener, android.telephony.PhoneStateListener.LISTEN_NONE)
            }
        } catch (_: Exception) {
        }
        callback = null
        registered = false
    }

    private fun handleState(state: Int, phoneNumber: String?) {
        val previous = lastState
        lastState = state
        if (state == previous) return
        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                if (starred.isEmpty()) return // nothing starred, ignore all calls
                val matches = phoneNumber.isNullOrBlank() || starred.any { s -> matchesContact(s, phoneNumber) }
                if (matches) onCallStart(phoneNumber ?: "Starred contact")
            }

            TelephonyManager.CALL_STATE_IDLE -> {
                if (previous != TelephonyManager.CALL_STATE_IDLE) onCallEnd()
            }

            else -> Unit // OFFHOOK: call answered; session stays paused until IDLE
        }
    }

    private fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED

    companion object {
        private const val TAG = "StarredCallListener"

        /** Last 7+ digits of the incoming number vs. a manually entered contact. */
        fun matchesContact(contact: String, number: String): Boolean {
            val a = contact.filter(Char::isDigit)
            val b = number.filter(Char::isDigit)
            if (a.isEmpty() || b.isEmpty()) return contact.trim().equals(number.trim(), ignoreCase = true)
            // Compare the trailing digits (country code / prefix may differ).
            val n = minOf(7, a.length, b.length)
            return a.takeLast(n) == b.takeLast(n)
        }
    }
}
