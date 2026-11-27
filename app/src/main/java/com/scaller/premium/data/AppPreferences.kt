package com.scaller.premium.data

import android.content.Context
import android.content.SharedPreferences

data class AppSettings(
    val appearance: String,
    val swipeEnabled: Boolean,
    val flipToSilence: Boolean,
    val announceSavedName: Boolean,
    val keypadHand: String,
    val favoriteContactIds: Set<Long>,
)

/** Local options shared by the UI and the system-bound in-call service. */
class AppPreferences(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("premium_preferences", Context.MODE_PRIVATE)

    var appearance: String
        get() = preferences.getString("appearance", "emerald").takeIf { it in APPEARANCES } ?: "emerald"
        set(value) { require(value in APPEARANCES); preferences.edit().putString("appearance", value).apply() }

    var swipeEnabled: Boolean
        get() = preferences.getBoolean("swipe_to_call", true)
        set(value) { preferences.edit().putBoolean("swipe_to_call", value).apply() }

    var flipToSilence: Boolean
        get() = preferences.getBoolean("flip_to_silence", false)
        set(value) { preferences.edit().putBoolean("flip_to_silence", value).apply() }

    var announceSavedName: Boolean
        get() = preferences.getBoolean("announce_saved_name", false)
        set(value) { preferences.edit().putBoolean("announce_saved_name", value).apply() }

    var keypadHand: String
        get() = preferences.getString("keypad_hand", "off").takeIf { it in HANDS } ?: "off"
        set(value) { require(value in HANDS); preferences.edit().putString("keypad_hand", value).apply() }

    val favoriteContactIds: Set<Long>
        get() = preferences.getStringSet("favorite_contact_ids", emptySet()).orEmpty()
            .mapNotNull(String::toLongOrNull).filter { it > 0 }.toSet()

    @Synchronized
    fun toggleFavorite(contactId: Long) {
        require(contactId > 0) { "This contact cannot be saved to Favorites." }
        val next = favoriteContactIds.toMutableSet()
        if (!next.add(contactId)) next.remove(contactId)
        // Never mutate the set returned by SharedPreferences.
        preferences.edit().putStringSet("favorite_contact_ids", next.map(Long::toString).toSet()).apply()
    }

    fun snapshot() = AppSettings(appearance, swipeEnabled, flipToSilence, announceSavedName, keypadHand, favoriteContactIds)

    /** The returned handle keeps the listener alive and must be closed with its owner's lifecycle. */
    fun observe(listener: () -> Unit): AutoCloseable {
        val observer = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> listener() }
        preferences.registerOnSharedPreferenceChangeListener(observer)
        return AutoCloseable { preferences.unregisterOnSharedPreferenceChangeListener(observer) }
    }

    private companion object {
        val APPEARANCES = setOf("dark", "light", "system", "emerald")
        val HANDS = setOf("off", "left", "right")
    }
}
