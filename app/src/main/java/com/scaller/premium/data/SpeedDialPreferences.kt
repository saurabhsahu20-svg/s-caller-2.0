package com.scaller.premium.data

import android.content.Context

internal const val SPEED_DIAL_KEY_PREFIX = "speed_dial_slot_"

/** Each key publishes the name and exact number together, without replacing other slots. */
class SpeedDialPreferences(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("premium_preferences", Context.MODE_PRIVATE)

    fun load(): Map<Int, SpeedDialEntry> = buildMap {
        SPEED_DIAL_SLOTS.forEach { slot ->
            val stored = runCatching { preferences.getString("$SPEED_DIAL_KEY_PREFIX$slot", null) }.getOrNull()
            decodeSpeedDialEntry(stored)?.let { put(slot, it) }
        }
    }

    fun set(slot: Int, entry: SpeedDialEntry?) {
        require(slot in SPEED_DIAL_SLOTS) { "Choose a speed dial key from 2 to 9." }
        // Validate before editing: a rejected replacement preserves the old entry.
        val encoded = entry?.let(::encodeSpeedDialEntry)
        val edit = preferences.edit().apply {
            if (encoded == null) remove("$SPEED_DIAL_KEY_PREFIX$slot")
            else putString("$SPEED_DIAL_KEY_PREFIX$slot", encoded)
        }
        check(edit.commit()) { "Speed dial could not be written." }
    }
}
