package com.scaller.premium.telecom

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

enum class SocialApp(val title: String) { WHATSAPP("WhatsApp"), TELEGRAM("Telegram") }

/** Opens a chat for the user. No message text, attachment or send command is supplied. */
object SocialActions {
    fun needsCountryCode(number: String): Boolean =
        runCatching { !normalizeSmsRecipient(number).startsWith("+") }.getOrDefault(true)

    fun openChat(context: Context, app: SocialApp, internationalNumber: String): Result<Unit> = try {
        val intent = chatIntent(app, internationalNumber)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Verified HTTPS links let Android open an installed client, or the official
        // service's browser page when no client is available. No package query needed.
        context.startActivity(intent)
        Result.success(Unit)
    } catch (error: IllegalArgumentException) {
        Result.failure(error)
    } catch (_: ActivityNotFoundException) {
        Result.failure(IllegalStateException("Install ${app.title} or enable a browser to open this chat."))
    } catch (_: SecurityException) {
        Result.failure(IllegalStateException("Your phone blocked opening ${app.title}. Check the app's settings."))
    } catch (_: RuntimeException) {
        Result.failure(IllegalStateException("${app.title} could not open. Please try again."))
    }

    /**
     * The original explicit-number entry point stays backward-compatible.
     * For keypad and call-log actions, first resolve the country from SIM metadata.
     */
    fun openAutoChat(context: Context, app: SocialApp, number: String, regionOverride: String? = null): Result<Unit> =
        runCatching {
            val region = regionOverride ?: SocialCountryResolver.deviceRegion(context)
            val international = SocialCountryResolver.resolve(number, region)
            val digits = international.removePrefix("+")
            val installedAppLinks = when (app) {
                SocialApp.WHATSAPP -> listOf(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits")).setPackage("com.whatsapp"),
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits")).setPackage("com.whatsapp.w4b"),
                )
                SocialApp.TELEGRAM -> listOf(
                    Intent(Intent.ACTION_VIEW, Uri.parse("tg://resolve?phone=$digits")).setPackage("org.telegram.messenger"),
                    Intent(Intent.ACTION_VIEW, Uri.parse("tg://resolve?phone=$digits")).setPackage("org.thunderdog.challegram"),
                )
            }
            // Only the external app may open a chat; S Caller never sends content.
            var launched = false
            for (intent in installedAppLinks) {
                try {
                    launch(context, intent)
                    launched = true
                    break
                } catch (_: ActivityNotFoundException) {
                    // Not installed, not registered for this scheme, or disabled.
                }
            }
            if (!launched) launch(context, chatIntent(app, international))
        }.recoverCatching { failure ->
            when (failure) {
                is IllegalArgumentException -> throw failure
                is ActivityNotFoundException -> throw IllegalStateException(
                    "Install ${app.title} or enable a browser to open this chat.", failure)
                is SecurityException -> throw IllegalStateException(
                    "Your phone blocked opening ${app.title}. Check the app's settings.", failure)
                else -> throw IllegalStateException(
                    "${app.title} could not open. Please try again.", failure)
            }
        }

    private fun launch(context: Context, intent: Intent) {
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    internal fun chatIntent(app: SocialApp, number: String): Intent {
        val recipient = normalizeInternationalRecipient(number)
        val address = when (app) {
            SocialApp.WHATSAPP -> "https://wa.me/${recipient.removePrefix("+")}"
            SocialApp.TELEGRAM -> "https://t.me/$recipient"
        }
        return Intent(Intent.ACTION_VIEW, Uri.parse(address))
    }
}
