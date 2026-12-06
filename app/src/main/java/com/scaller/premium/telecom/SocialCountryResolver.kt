package com.scaller.premium.telecom

import android.content.Context
import android.telephony.TelephonyManager
import com.google.i18n.phonenumbers.NumberParseException
import com.google.i18n.phonenumbers.PhoneNumberUtil
import java.util.Locale

/**
 * The country of a *national-format* chat recipient must come from the active
 * phone/SIM, never from a hard-coded +91 or a guess about the destination.
 * An explicit +country number always wins over the current SIM's country.
 */
internal object SocialCountryResolver {
    private val numbers: PhoneNumberUtil by lazy { PhoneNumberUtil.getInstance() }

    fun deviceRegion(context: Context): String? {
        val telephony = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val countries = listOf(
            runCatching { telephony?.simCountryIso }.getOrNull(),
            runCatching { telephony?.networkCountryIso }.getOrNull(),
        )
        return countries.asSequence().mapNotNull { it?.trim()?.uppercase(Locale.ROOT) }
            .firstOrNull { it in numbers.supportedRegions }
    }

    fun defaultCountrySuggestion(): String? =
        Locale.getDefault().country.uppercase(Locale.ROOT).takeIf { it in numbers.supportedRegions }

    /**
     * Resolve a number to E.164 after strict syntax checking and region-specific
     * validation. Never silently add the local country to an invalid/ambiguous number.
     */
    fun resolve(raw: String, regionHint: String?): String {
        val normalized = normalizeSmsRecipient(raw)
        require(Regex("\\+?[0-9]{6,15}").matches(normalized)) {
            "Enter one phone number without extensions or service codes."
        }
        val region = regionHint?.uppercase(Locale.ROOT)
            ?.takeIf { it in numbers.supportedRegions }
        if (!normalized.startsWith("+") && region == null) {
            throw IllegalArgumentException("Choose a country for this phone number before opening chat.")
        }
        val parsed = try {
            numbers.parse(normalized, region ?: "ZZ")
        } catch (_: NumberParseException) {
            throw IllegalArgumentException("This phone number needs a valid country code or country selection.")
        }
        require(numbers.isValidNumber(parsed)) {
            "This phone number is incomplete or invalid for the selected country."
        }
        return numbers.format(parsed, PhoneNumberUtil.PhoneNumberFormat.E164)
    }

    fun availableCountries(query: String = ""): List<Pair<String, String>> {
        val term = query.trim().lowercase(Locale.ROOT)
        return numbers.supportedRegions.asSequence().filter { it.length == 2 }.map { code ->
            val name = Locale("", code).getDisplayCountry(Locale.getDefault())
            code to "${name.ifBlank { code }} (+${numbers.getCountryCodeForRegion(code)})"
        }.filter { (code, label) ->
            term.isBlank() || code.lowercase(Locale.ROOT).contains(term) || label.lowercase(Locale.ROOT).contains(term)
        }.sortedBy { it.second }.toList()
    }
}
