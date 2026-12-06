package com.scaller.premium.data

import android.content.Context
import com.scaller.premium.telecom.CallerVerification

/** Labels are suggestions; never a declaration that an unfamiliar person committed fraud. */
enum class SpamCategory(val displayName: String) {
    SUSPECTED_SCAM("Reported suspicious/scam"),
    LOAN("Reported loan promotion"),
    TELEMARKETING("Reported telemarketing"),
    OTHER("Reported unwanted call"),
    TRUSTED("Trusted by you")
}

enum class WarningStrength { NONE, CAUTION, REPORTED }

data class SpamAssessment(
    val strength: WarningStrength,
    val heading: String = "",
    val explanation: String = "",
) {
    val showWarning: Boolean get() = strength != WarningStrength.NONE
}

/** No cloud queries, phone-number uploads, or silent automatic call rejection. */
class SpamReportStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("premium_spam_reports", Context.MODE_PRIVATE)

    fun report(number: String, category: SpamCategory) {
        identityKey(app, number)?.let { prefs.edit().putString("label:$it", category.name).apply() }
    }

    fun clear(number: String) {
        identityKey(app, number)?.let { prefs.edit().remove("label:$it").apply() }
    }

    fun label(number: String): SpamCategory? {
        val key = identityKey(app, number) ?: return null
        val stored = prefs.getString("label:$key", null)
        return SpamCategory.entries.firstOrNull { it.name == stored }
    }
}

/**
 * Lightweight offline risk signals, not a trained AI model or a live spam database.
 * In particular, "not verified" is not a risk signal, and no heuristics block calls.
 */
object SmartSpamEngine {
    private val loanTerms = Regex("(?i)\\b(loan|credit\\s*offer|instant\\s*cash|personal\\s*loan|emi\\s*offer)\\b")
    private val marketingTerms = Regex("(?i)\\b(telemarketing|promotion|sales\\s*call|marketing|insurance\\s*offer)\\b")

    fun assess(
        displayedName: String,
        hasSavedContact: Boolean,
        networkVerification: CallerVerification,
        userLabel: SpamCategory?,
    ): SpamAssessment {
        when (userLabel) {
            SpamCategory.TRUSTED -> return SpamAssessment(WarningStrength.NONE)
            SpamCategory.SUSPECTED_SCAM,
            SpamCategory.LOAN, SpamCategory.TELEMARKETING, SpamCategory.OTHER ->
                return SpamAssessment(
                    WarningStrength.REPORTED,
                    "Reported by you",
                    userLabel.displayName + " · saved only on this phone"
                )
            null -> Unit
        }
        if (networkVerification == CallerVerification.FAILED) {
            return SpamAssessment(WarningStrength.CAUTION, "Possible spoofed caller",
                "Carrier number verification failed. This does not prove the call is a scam.")
        }
        // A saved contact is never automatically categorized from its name.
        if (hasSavedContact) return SpamAssessment(WarningStrength.NONE)
        return when {
            loanTerms.containsMatchIn(displayedName) -> SpamAssessment(
                WarningStrength.CAUTION, "Possible loan promotion",
                "Based on the incoming caller label only · not independently verified"
            )
            marketingTerms.containsMatchIn(displayedName) -> SpamAssessment(
                WarningStrength.CAUTION, "Possible telemarketing",
                "Based on the incoming caller label only · not independently verified"
            )
            else -> SpamAssessment(WarningStrength.NONE)
        }
    }
}
