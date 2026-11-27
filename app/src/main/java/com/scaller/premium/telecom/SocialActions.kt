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

    internal fun chatIntent(app: SocialApp, number: String): Intent {
        val recipient = normalizeInternationalRecipient(number)
        val address = when (app) {
            SocialApp.WHATSAPP -> "https://wa.me/${recipient.removePrefix("+")}"
            SocialApp.TELEGRAM -> "https://t.me/$recipient"
        }
        return Intent(Intent.ACTION_VIEW, Uri.parse(address))
    }
}
