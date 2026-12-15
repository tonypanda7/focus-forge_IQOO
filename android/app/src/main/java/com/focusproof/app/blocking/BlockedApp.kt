package com.focusproof.app.blocking

/** Display metadata for a blockable app package (F4). */
data class BlockedApp(val packageName: String, val label: String) {
    companion object {
        /** Built-in suggestions; the user can toggle them in Setup/Config. */
        val defaults: List<BlockedApp> = listOf(
            BlockedApp("com.instagram.android", "Instagram"),
            BlockedApp("com.zhiliaoapp.musically", "TikTok"),
            BlockedApp("com.google.android.youtube", "YouTube"),
            BlockedApp("com.whatsapp", "WhatsApp"),
        )
    }
}

