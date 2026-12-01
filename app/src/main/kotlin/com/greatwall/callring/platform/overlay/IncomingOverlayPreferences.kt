package com.greatwall.callring.platform.overlay

import android.content.Context
import android.content.SharedPreferences
import java.io.Closeable

/** Device-local opt-in, independent of any legacy editable overlay preference. */
internal class IncomingOverlayPreferences(context: Context) {
    private val preferences = context.getSharedPreferences("compact_incoming_overlay", Context.MODE_PRIVATE)
    var enabled: Boolean
        get() = preferences.getBoolean("enabled", false)
        set(value) { preferences.edit().putBoolean("enabled", value).apply() }

    fun observe(listener: () -> Unit): Closeable {
        val observer = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == "enabled") listener()
        }
        preferences.registerOnSharedPreferenceChangeListener(observer)
        return Closeable { preferences.unregisterOnSharedPreferenceChangeListener(observer) }
    }
}
