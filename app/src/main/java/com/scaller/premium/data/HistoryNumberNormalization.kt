package com.scaller.premium.data

import android.content.Context
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import java.util.Locale

private val countryCodes = Locale.getISOCountries().toSet()
private val e164Number = Regex("\\+[1-9][0-9]{1,14}")

internal fun historyCountryIso(value: String?): String? =
    value?.trim()?.uppercase(Locale.ROOT)?.takeIf { it in countryCodes }

/** Use the recorded call country first. Do not guess a country from language or a suffix. */
internal fun defaultHistoryCountry(context: Context): String? = runCatching {
    historyCountryIso(context.getSystemService(TelephonyManager::class.java)?.simCountryIso)
}.getOrNull()

/** A display/grouping key only: the original address remains the dialing destination. */
fun canonicalHistoryNumber(number: String, countryIso: String?): String? {
    val raw = historyNumberKey(number) ?: return null
    val country = historyCountryIso(countryIso)
    if (!raw.startsWith('+') && country == null) return null
    return runCatching { PhoneNumberUtils.formatNumberToE164(raw, country ?: "ZZ") }
        .getOrNull()?.takeIf(e164Number::matches)
}
