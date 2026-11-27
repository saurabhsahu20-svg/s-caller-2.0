package com.scaller.premium.testutil

import android.content.Context
import org.junit.Assert.assertTrue

/** Restores exact stored values and missing keys, so UI tests do not change later scenarios. */
class PreferenceSnapshot(context: Context) : AutoCloseable {
    private val preferences = context.applicationContext.getSharedPreferences("premium_preferences", Context.MODE_PRIVATE)
    private val original = preferences.all.mapValues { (_, value) ->
        if (value is Set<*>) value.toSet() else value
    }

    override fun close() {
        val editor = preferences.edit().clear()
        original.forEach { (key, value) ->
            when (value) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is Set<*> -> editor.putStringSet(key, value.map { it as String }.toSet())
                null -> editor.remove(key)
                else -> error("Unsupported preference snapshot value for $key")
            }
        }
        assertTrue("Original preferences restored to disk", editor.commit())
    }
}
