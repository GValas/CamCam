package com.camcam.data

import android.content.Context
import androidx.camera.core.CameraSelector

/**
 * Tiny SharedPreferences-backed store for user settings and the description history.
 * Kept deliberately simple (no DataStore/coroutines) — it's a personal prototype.
 */
class SettingsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("camcam", Context.MODE_PRIVATE)

    var lensFacing: Int
        get() = prefs.getInt(KEY_LENS, CameraSelector.LENS_FACING_BACK)
        set(v) = prefs.edit().putInt(KEY_LENS, v).apply()

    var confThreshold: Float
        get() = prefs.getFloat(KEY_CONF, 0.25f)
        set(v) = prefs.edit().putFloat(KEY_CONF, v).apply()

    var labelsVisible: Boolean
        get() = prefs.getBoolean(KEY_LABELS, true)
        set(v) = prefs.edit().putBoolean(KEY_LABELS, v).apply()

    var speakEnabled: Boolean
        get() = prefs.getBoolean(KEY_SPEAK, true)
        set(v) = prefs.edit().putBoolean(KEY_SPEAK, v).apply()

    /** Most recent first. */
    fun history(): List<String> =
        prefs.getString(KEY_HISTORY, "").orEmpty()
            .split("\n")
            .filter { it.isNotBlank() }

    fun addHistory(entry: String): List<String> {
        val clean = entry.replace("\n", " ").trim()
        val list = (listOf(clean) + history()).distinct().take(MAX_HISTORY)
        prefs.edit().putString(KEY_HISTORY, list.joinToString("\n")).apply()
        return list
    }

    fun clearHistory(): List<String> {
        prefs.edit().remove(KEY_HISTORY).apply()
        return emptyList()
    }

    private companion object {
        const val KEY_LENS = "lensFacing"
        const val KEY_CONF = "confThreshold"
        const val KEY_LABELS = "labelsVisible"
        const val KEY_SPEAK = "speakEnabled"
        const val KEY_HISTORY = "history"
        const val MAX_HISTORY = 50
    }
}
