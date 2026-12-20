package com.drift.todo.ui.semantics

import android.content.Context

/**
 * Local display preferences. Nothing here leaves the device: a single boolean that decides
 * whether the nebula is allowed to drift.
 */
internal class DriftPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    var reduceMotion: Boolean
        get() = prefs.getBoolean(KEY_REDUCE_MOTION, false)
        set(value) {
            prefs.edit().putBoolean(KEY_REDUCE_MOTION, value).apply()
        }

    companion object {
        const val FILE_NAME = "drift_preferences"
        const val KEY_REDUCE_MOTION = "reduce_motion"
    }
}
