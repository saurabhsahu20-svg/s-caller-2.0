package com.scaller.premium.telecom

import android.content.ContextWrapper
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Checks real Android Uri/Intent behavior while intercepting every activity launch. */
@RunWith(AndroidJUnit4::class)
class MessageIntentTest {
    @Test
    fun messageIntentContainsOnlyTheSingleNormalizedComposerRecipient() {
        val intent = DialerActions.messageIntent(" +1 (555) 123-0001 ")
        assertComposerRecipient(intent, "+15551230001")
        assertEquals(0, intent.flags)
    }

    @Test
    fun composeMessageOpensExactlyOneComposer_forTheRequestedRecipient() {
        val intercepted = mutableListOf<Intent>()
        val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
            override fun startActivity(intent: Intent) {
                // Deliberately do not call super: no SMS app is opened and nothing is sent.
                intercepted += Intent(intent)
            }
        }
        val result = DialerActions.composeMessage(context, "+1 (555) 123-0002")
        assertTrue(result.isSuccess)
        assertEquals(1, intercepted.size)
        assertComposerRecipient(intercepted.single(), "+15551230002")
        assertTrue(intercepted.single().flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    private fun assertComposerRecipient(intent: Intent, number: String) {
        assertEquals(Intent.ACTION_SENDTO, intent.action)
        val recipient = intent.data
        assertNotNull(recipient)
        assertEquals("smsto", recipient!!.scheme)
        assertEquals(number, recipient.schemeSpecificPart)
        assertNull(recipient.fragment)
        assertNull(intent.extras)
        assertNull(intent.component)
        assertNull(intent.type)
    }
}
