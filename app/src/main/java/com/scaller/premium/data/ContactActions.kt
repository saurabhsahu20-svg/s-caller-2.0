package com.scaller.premium.data

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.provider.ContactsContract

/** Photo changes are saved by the user's Contacts editor, including its account/read-only rules. */
object ContactActions {
    /** Android's editor lets the user choose a new/existing contact and explicitly save it. */
    fun saveNumber(context: Context, number: String): Result<Unit> = try {
        val intent = saveNumberIntent(number)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        Result.success(Unit)
    } catch (_: ActivityNotFoundException) {
        Result.failure(IllegalStateException("A contact editor is not available on this phone."))
    } catch (_: SecurityException) {
        Result.failure(IllegalStateException("The Contacts app could not be opened. Try saving the number there."))
    } catch (error: IllegalArgumentException) {
        Result.failure(error)
    } catch (_: RuntimeException) {
        Result.failure(IllegalStateException("The contact editor could not open. Please try again."))
    }

    internal fun saveNumberIntent(number: String): Intent =
        Intent(Intent.ACTION_INSERT_OR_EDIT)
            .setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE)
            .putExtra(ContactsContract.Intents.Insert.PHONE, numberForContact(number))
            .putExtra("finishActivityOnSaveCompleted", true)

    fun editContact(context: Context, contact: ContactEntry): Result<Unit> = try {
        val intent = editIntent(contact)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        Result.success(Unit)
    } catch (_: ActivityNotFoundException) {
        Result.failure(IllegalStateException("A contact editor is not available. Open your Contacts app to edit this contact."))
    } catch (_: SecurityException) {
        Result.failure(IllegalStateException("This contact cannot be edited here. Open it in your Contacts app."))
    } catch (error: IllegalArgumentException) {
        Result.failure(error)
    } catch (_: RuntimeException) {
        Result.failure(IllegalStateException("The contact editor could not open. Please try again."))
    }

    internal fun editIntent(contact: ContactEntry): Intent {
        require(contact.id > 0) { "This contact is no longer available. Refresh Contacts and try again." }
        val uri = contact.lookupKey?.takeIf(String::isNotBlank)?.let {
            ContactsContract.Contacts.getLookupUri(contact.id, it)
        } ?: ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contact.id)
        return Intent(Intent.ACTION_EDIT).setDataAndType(uri, ContactsContract.Contacts.CONTENT_ITEM_TYPE)
            .putExtra("finishActivityOnSaveCompleted", true)
    }
}
