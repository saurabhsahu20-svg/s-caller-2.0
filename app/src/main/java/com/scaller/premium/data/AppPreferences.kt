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
    val callingSim: CallingSimPreference = CallingSimPreference(),
    val keypadHaptics: Boolean = true,
    /** Show the number below a saved caller name on the fullscreen call screen. */
    val showNumberWithName: Boolean = true,
    /** "small", "default" or "large" caller name on the in-call screen. */
    val callerNameSize: String = "default",
    /** Separate outgoing/connected call appearance. Incoming design is unchanged. */
    val outgoingCallStyle: String = "photo",
    val callerPosterDepthEnabled: Boolean = false,
    val callerPosterFocus: String = "top",
    val callerPosterStrength: String = "balanced",
    val spamAlertsEnabled: Boolean = true,
    val showCallerIdentification: Boolean = true,
    val cartoonFallbackEnabled: Boolean = true,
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

    var keypadHaptics: Boolean
        get() = preferences.getBoolean(KEYPAD_HAPTICS, true)
        set(value) { preferences.edit().putBoolean(KEYPAD_HAPTICS, value).apply() }

    var showNumberWithName: Boolean
        get() = preferences.getBoolean(SHOW_NUMBER_WITH_NAME, true)
        set(value) { preferences.edit().putBoolean(SHOW_NUMBER_WITH_NAME, value).apply() }

    var callerNameSize: String
        get() = preferences.getString(CALLER_NAME_SIZE, "default").takeIf { it in NAME_SIZES } ?: "default"
        set(value) { require(value in NAME_SIZES); preferences.edit().putString(CALLER_NAME_SIZE, value).apply() }

    var outgoingCallStyle: String
        get() = preferences.getString(OUTGOING_STYLE, "photo").takeIf { it in OUTGOING_STYLES } ?: "photo"
        set(value) { require(value in OUTGOING_STYLES); preferences.edit().putString(OUTGOING_STYLE, value).apply() }

    var callerPosterDepthEnabled: Boolean
        get() = preferences.getBoolean(POSTER_DEPTH_ENABLED, false)
        set(value) { preferences.edit().putBoolean(POSTER_DEPTH_ENABLED, value).apply() }

    var callerPosterFocus: String
        get() = preferences.getString(POSTER_FOCUS, "top").takeIf { it in POSTER_FOCUSES } ?: "top"
        set(value) { require(value in POSTER_FOCUSES); preferences.edit().putString(POSTER_FOCUS, value).apply() }

    var callerPosterStrength: String
        get() = preferences.getString(POSTER_STRENGTH, "balanced").takeIf { it in POSTER_STRENGTHS } ?: "balanced"
        set(value) { require(value in POSTER_STRENGTHS); preferences.edit().putString(POSTER_STRENGTH, value).apply() }

    var spamAlertsEnabled: Boolean
        get() = preferences.getBoolean(SPAM_ALERTS_ENABLED, true)
        set(value) { preferences.edit().putBoolean(SPAM_ALERTS_ENABLED, value).apply() }

    var showCallerIdentification: Boolean
        get() = preferences.getBoolean(SHOW_CALLER_IDENTIFICATION, true)
        set(value) { preferences.edit().putBoolean(SHOW_CALLER_IDENTIFICATION, value).apply() }

    var cartoonFallbackEnabled: Boolean
        get() = preferences.getBoolean(CARTOON_FALLBACK_ENABLED, true)
        set(value) { preferences.edit().putBoolean(CARTOON_FALLBACK_ENABLED, value).apply() }

    var callingSim: CallingSimPreference
        get() {
            val storedMode = preferences.getString("calling_sim_mode", CallingSimMode.SYSTEM.name)
            val mode = CallingSimMode.entries.firstOrNull { it.name == storedMode } ?: CallingSimMode.ASK
            return if (mode == CallingSimMode.SAVED) CallingSimPreference(
                mode,
                preferences.getString("calling_sim_key", null),
                preferences.getString("calling_sim_label", null),
            ) else CallingSimPreference(mode)
        }
        set(value) {
            require(value.mode != CallingSimMode.SAVED || !value.accountKey.isNullOrBlank())
            // One Editor commit publishes a complete preference to every observer.
            preferences.edit().putString("calling_sim_mode", value.mode.name).apply {
                if (value.mode == CallingSimMode.SAVED) {
                    putString("calling_sim_key", value.accountKey)
                    putString("calling_sim_label", value.accountLabel)
                } else {
                    remove("calling_sim_key")
                    remove("calling_sim_label")
                }
            }.apply()
        }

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

    fun snapshot() = AppSettings(appearance, swipeEnabled, flipToSilence, announceSavedName, keypadHand,
        favoriteContactIds, callingSim, keypadHaptics, showNumberWithName, callerNameSize,
        outgoingCallStyle, callerPosterDepthEnabled, callerPosterFocus, callerPosterStrength,
        spamAlertsEnabled, showCallerIdentification, cartoonFallbackEnabled)

    /** The returned handle keeps the listener alive and must be closed with its owner's lifecycle. */
    fun observe(listener: () -> Unit): AutoCloseable {
        val observer = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> listener() }
        preferences.registerOnSharedPreferenceChangeListener(observer)
        return AutoCloseable { preferences.unregisterOnSharedPreferenceChangeListener(observer) }
    }

    companion object {
        const val KEYPAD_HAPTICS = "keypad_haptics"
        const val SHOW_NUMBER_WITH_NAME = "show_number_with_name"
        const val CALLER_NAME_SIZE = "caller_name_size"
        const val OUTGOING_STYLE = "outgoing_style"
        const val POSTER_DEPTH_ENABLED = "poster_depth_enabled"
        const val POSTER_FOCUS = "poster_focus"
        const val POSTER_STRENGTH = "poster_strength"
        const val SPAM_ALERTS_ENABLED = "spam_alerts_enabled"
        const val SHOW_CALLER_IDENTIFICATION = "show_caller_identification"
        const val CARTOON_FALLBACK_ENABLED = "cartoon_fallback_enabled"
        private val POSTER_FOCUSES = setOf("top", "center", "bottom")
        private val POSTER_STRENGTHS = setOf("subtle", "balanced", "strong")
        private val OUTGOING_STYLES = setOf("photo", "glass")
        private val NAME_SIZES = setOf("small", "default", "large")
        private val APPEARANCES = setOf("dark", "light", "system", "emerald")
        private val HANDS = setOf("off", "left", "right")
    }
}
