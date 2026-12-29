package com.drift.todo.ui.semantics

import android.content.Context

enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("白天"),
    DARK("暗黑"),
}

/**
 * Local display preferences. Nothing here leaves the device: motion comfort and
 * light/dark appearance stay purely on this phone.
 */
internal class DriftPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    var reduceMotion: Boolean
        get() = prefs.getBoolean(KEY_REDUCE_MOTION, false)
        set(value) {
            prefs.edit().putBoolean(KEY_REDUCE_MOTION, value).apply()
        }

    var themeMode: ThemeMode
        get() {
            val raw = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
            return ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.SYSTEM
        }
        set(value) {
            prefs.edit().putString(KEY_THEME_MODE, value.name).apply()
        }

    companion object {
        const val FILE_NAME = "drift_preferences"
        const val KEY_REDUCE_MOTION = "reduce_motion"
        const val KEY_THEME_MODE = "theme_mode"
    }
}
