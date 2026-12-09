package com.scaller.premium.data

import android.content.Context
import android.net.Uri
import com.scaller.premium.telecom.SocialCountryResolver
import java.util.Locale

/**
 * Maps a user's chosen photo to exactly one phone number on this device.
 * The dialer never uploads posters or modifies Contacts/MediaStore.
 */
internal fun identityKey(context: Context, raw: String): String? {
    val clean = raw.trim()
    if (clean.isEmpty()) return null
    val region = SocialCountryResolver.deviceRegion(context)
        ?: Locale.getDefault().country.takeIf(String::isNotBlank)
    val e164 = runCatching { SocialCountryResolver.resolve(clean, region) }.getOrNull()
    if (e164 != null) return e164
    // Exact normalized fallback only: never merge unrelated international numbers.
    val digits = clean.filter(Char::isDigit)
    if (digits.length !in 7..15) return null
    return (if (clean.startsWith("+")) "+" else "local:") + digits
}

/**
 * Each contact can override the global Full-Screen Caller Poster appearance.
 * Null means "follow the global setting" so future app-wide changes still apply.
 */
data class CallerPosterOptions(
    val depthEnabled: Boolean? = null,
    val focus: String? = null,
    val strength: String? = null,
) {
    init {
        require(focus == null || focus in setOf("top", "center", "bottom"))
        require(strength == null || strength in setOf("subtle", "balanced", "strong"))
    }
}

class CallerPosterStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("premium_caller_posters", Context.MODE_PRIVATE)

    fun get(number: String): String? =
        identityKey(app, number)?.let { prefs.getString("poster:$it", null) }

    fun set(number: String, uri: Uri): Boolean {
        if (uri.scheme != "content") return false
        val key = identityKey(app, number) ?: return false
        return prefs.edit().putString("poster:$key", uri.toString()).commit()
    }

    fun remove(number: String) {
        identityKey(app, number)?.let { prefs.edit().remove("poster:$it").apply() }
    }
    /** Returns per-contact preferences. An absent option inherits the global value. */
    fun options(number: String): CallerPosterOptions {
        val key = identityKey(app, number) ?: return CallerPosterOptions()
        val enabledKey = "depth:$key"
        return CallerPosterOptions(
            depthEnabled = if (prefs.contains(enabledKey)) prefs.getBoolean(enabledKey, false) else null,
            focus = prefs.getString("focus:$key", null)?.takeIf { it in FOCUSES },
            strength = prefs.getString("strength:$key", null)?.takeIf { it in STRENGTHS },
        )
    }

    /**
     * One atomic edit applies the selected options to all numbers of one contact.
     * Never alter the real Contacts provider, photo URI, or a different contact.
     */
    fun setOptions(numbers: List<String>, chosen: CallerPosterOptions): Boolean {
        val keys = numbers.mapNotNull { identityKey(app, it) }.distinct()
        if (keys.isEmpty()) return false
        return prefs.edit().apply {
            for (key in keys) {
                if (chosen.depthEnabled != null) putBoolean("depth:$key", chosen.depthEnabled)
                else remove("depth:$key")
                if (chosen.focus != null) putString("focus:$key", chosen.focus)
                else remove("focus:$key")
                if (chosen.strength != null) putString("strength:$key", chosen.strength)
                else remove("strength:$key")
            }
        }.commit()
    }

    private companion object {
        val FOCUSES = setOf("top", "center", "bottom")
        val STRENGTHS = setOf("subtle", "balanced", "strong")
    }

}
