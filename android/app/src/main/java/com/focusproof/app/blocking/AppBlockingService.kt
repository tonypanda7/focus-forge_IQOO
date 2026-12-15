package com.focusproof.app.blocking

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.focusproof.app.MainActivity
import com.focusproof.app.data.Defaults
import com.focusproof.app.data.Prefs

/**
 * F4: blocks a chosen set of apps during a focus session.
 *
 * How it works (the non-obvious part of an AccessibilityService):
 *  1. The user enables "FocusProof app blocking" once in system settings.
 *  2. On every WINDOW_STATE_CHANGED we read `event.packageName`. If it is in
 *     the blocked set and the session is active (Prefs.blockingSessionActive)
 *     we inflate a full-screen overlay via WindowManager using the
 *     TYPE_ACCESSIBILITY_OVERLAY window type, which is the only way to draw
 *     over other apps without the "draw over other apps" permission.
 *  3. The overlay has two actions: "Return to FocusProof" (launches MainActivity)
 *     and "End focus session" (which turns blocking off).
 *
 * The service never reads window content (canRetrieveWindowContent=false).
 */
class AppBlockingService : AccessibilityService() {

    private var overlay: View? = null
    private var blockedPackage: String? = null
    private lateinit var prefs: Prefs

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = Prefs(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            e.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            return
        }
        val pkg = e.packageName?.toString() ?: return
        if (pkg == packageName) return

        // Reset when the session is over so stale overlays never survive.
        if (!prefs.blockingSessionActive) {
            hideOverlay()
            return
        }
        // Leaving the blocked app (home / recents / another app) clears the overlay.
        if (overlay != null && blockedPackage != null && pkg != blockedPackage) {
            hideOverlay()
        }
        if (prefs.blockedApps().contains(pkg)) {
            showOverlay(pkg)
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        hideOverlay()
        super.onDestroy()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        hideOverlay()
        return super.onUnbind(intent)
    }

    private fun appLabel(pkg: String): String =
        Defaults.knownBlockedApps.firstOrNull { it.first == pkg }?.second ?: pkg

    private fun showOverlay(pkg: String) {
        if (overlay != null) return
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#F20B0D17"))
            setPadding(dp(32), dp(48), dp(32), dp(48))
            isClickable = true // swallow touches underneath
        }

        val title = TextView(this).apply {
            text = "This app is blocked"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        val body = TextView(this).apply {
            text = "${appLabel(pkg)} can wait. You are in the middle of a focus session."
            setTextColor(Color.parseColor("#EDEFF7"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(32))
        }
        val back = Button(this).apply {
            isAllCaps = false
            text = "Back to FocusProof"
            setOnClickListener { launchApp() }
        }
        val end = Button(this).apply {
            isAllCaps = false
            text = "End focus session"
            setOnClickListener {
                prefs.blockingSessionActive = false
                hideOverlay()
                launchApp()
            }
        }

        root.addView(title, matchWrap())
        root.addView(body, matchWrap())
        root.addView(back, matchWrapWithTop(dp(8)))
        root.addView(end, matchWrapWithTop(dp(8)))

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            type,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER
        }
        // Keep the window focusable: accessibility overlays of this kind are
        // touchable, and focusable lets the two buttons receive taps.
        runCatching { wm.addView(root, lp) }
            .onSuccess {
                overlay = root
                blockedPackage = pkg
            }
    }

    private fun matchWrap(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )

    private fun matchWrapWithTop(top: Int): LinearLayout.LayoutParams =
        matchWrap().apply { topMargin = top }

    private fun hideOverlay() {
        val v = overlay ?: return
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        runCatching { wm.removeView(v) }
        overlay = null
        blockedPackage = null
    }

    private fun launchApp() {
        hideOverlay()
        val i = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(i)
    }
}
