package app.ringline

import android.content.Context
import android.content.SharedPreferences

/** Small settings. Lists live in files, see Store. */
object Prefs {
    private fun p(c: Context): SharedPreferences = c.getSharedPreferences("prefs", Context.MODE_PRIVATE)
    fun glass(c: Context) = p(c).getBoolean("glass", true)
    fun setGlass(c: Context, v: Boolean) = p(c).edit().putBoolean("glass", v).apply()
    fun filter(c: Context) = p(c).getInt("filter", 0)
    fun setFilter(c: Context, v: Int) = p(c).edit().putInt("filter", v).apply()
    fun lastDialed(c: Context): String = p(c).getString("lastDialed", "") ?: ""
    fun setLastDialed(c: Context, v: String) = p(c).edit().putString("lastDialed", v).apply()
    fun silenceUnknown(c: Context) = p(c).getBoolean("silenceUnknown", false)
    fun setSilenceUnknown(c: Context, v: Boolean) = p(c).edit().putBoolean("silenceUnknown", v).apply()
    /** 0 follows the system, 1 light, 2 dark. */
    fun appearance(c: Context) = p(c).getInt("appearance", 0)
    fun setAppearance(c: Context, v: Int) {
        p(c).edit().putInt("appearance", v).apply()
        val m = when (v) { 1 -> android.app.UiModeManager.MODE_NIGHT_NO; 2 -> android.app.UiModeManager.MODE_NIGHT_YES; else -> android.app.UiModeManager.MODE_NIGHT_AUTO }
        // The system keeps this per app and restarts open screens in the new look.
        c.getSystemService(android.app.UiModeManager::class.java)?.setApplicationNightMode(m)
    }
    fun tab(c: Context) = p(c).getInt("tab", 0)
    fun setTab(c: Context, v: Int) = p(c).edit().putInt("tab", v).apply()
    fun replies(c: Context): List<String> {
        val s = p(c).getString("replies", null) ?: return DEFAULT_REPLIES
        return s.split('\n').filter { it.isNotBlank() }
    }
    fun setReplies(c: Context, v: List<String>) = p(c).edit().putString("replies", v.joinToString("\n")).apply()
    val DEFAULT_REPLIES = listOf("Sorry, I can't talk right now.", "I'm on my way.", "Can I call you later?")
}
