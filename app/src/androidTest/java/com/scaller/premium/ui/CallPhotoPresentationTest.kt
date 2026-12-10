package com.scaller.premium.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scaller.premium.telecom.AudioOutput
import com.scaller.premium.telecom.AudioOutputType
import com.scaller.premium.telecom.CallInfo
import com.scaller.premium.telecom.CallStatus
import com.scaller.premium.telecom.CallerVerification
import com.scaller.premium.telecom.CallUiState
import com.scaller.premium.telecom.ConferenceParticipant
import com.scaller.premium.testutil.capturePreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Exact production presentation with synthetic artwork and counter callbacks; no real calls. */
@RunWith(AndroidJUnit4::class)
class CallPhotoPresentationTest {
    @get:Rule val compose = createComposeRule()
    private val call = mutableStateOf(CallInfo("photo-first", "Mira Rao", "+15551230007",
        state = CallStatus.RINGING, accountLabel = "SIM 1"))
    private val photo = mutableStateOf<ImageBitmap?>(portrait())
    private val events = mutableListOf<String>()

    private fun show(appearance: String = "emerald", compact: Boolean = false, fontScale: Float = 1f,
        nameSize: String = "default", showCallerId: Boolean = true,
        cartoonFallback: Boolean = true) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                SCallerTheme(appearance) {
                    val current = call.value
                    val state = CallUiState(
                        calls = listOf(current), canAddCall = true,
                        availableAudioOutputs = listOf(AudioOutput("earpiece", "Earpiece", AudioOutputType.EARPIECE)),
                        selectedAudioOutputId = "earpiece",
                    )
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CallPresentation(state, current, photo.value, keypadOpen = false, hadCall = true,
                            snackbar = remember { SnackbarHostState() }, actions = actions(),
                            callerNameSize = nameSize, showCallerIdentification = showCallerId,
                            cartoonFallbackEnabled = cartoonFallback,
                            modifier = if (compact) Modifier.size(320.dp, 540.dp) else Modifier.fillMaxSize())
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun callerIdentificationDisplaysNetworkSignalWithoutFalseSpamClaims() {
        call.value = call.value.copy(callerVerification = CallerVerification.PASSED)
        show()
        compose.onNodeWithTag("caller-identification-badge").assertIsDisplayed()
        compose.onNodeWithText("Network verified number").assertIsDisplayed()
        compose.runOnIdle {
            call.value = call.value.copy(callerVerification = CallerVerification.FAILED)
        }
        compose.onNodeWithText("Caller number verification failed").assertIsDisplayed()
        compose.runOnIdle {
            call.value = call.value.copy(callerVerification = CallerVerification.NOT_VERIFIED,
                savedContactName = "Mira Rao")
        }
        compose.onNodeWithText("Saved contact").assertIsDisplayed()
    }

    @Test fun savedIdentityAndNetworkVerificationAreBothVisibleOnIncomingPhoto() {
        call.value = call.value.copy(
            savedContactName = "Mira Rao", callerVerification = CallerVerification.PASSED,
        )
        show()
        compose.onNodeWithTag("caller-identification-badge").assertIsDisplayed()
        compose.onNodeWithText("Saved contact").assertIsDisplayed()
        compose.onNodeWithText("Network verified number").assertIsDisplayed()
    }

    @Test fun callerIdentificationCanBeHiddenWithoutHidingPhoneNumberOrAnswerSlider() {
        call.value = call.value.copy(
            savedContactName = "Mira Rao", callerVerification = CallerVerification.FAILED,
        )
        show(showCallerId = false)
        compose.onNodeWithTag("caller-identification-badge").assertDoesNotExist()
        compose.onNodeWithText("+15551230007").assertIsDisplayed()
        compose.onNodeWithContentDescription("Slide right to answer").assertIsDisplayed()
    }

    @Test fun phoneIdentityAutoFitsToOneLine_evenWithLargeFontAndCompactWidth() {
        val number = "+919876543210"
        photo.value = null
        call.value = call.value.copy(displayName = number, number = number,
            savedContactName = null, state = CallStatus.RINGING)
        show(compact = true, fontScale = 1.65f, nameSize = "large")
        assertOneLineWithoutOverflow("call-caller-name")

        compose.runOnIdle { call.value = call.value.copy(state = CallStatus.DIALING) }
        assertOneLineWithoutOverflow("call-caller-name")

        // A saved contact can have a large name, but the phone-number subtitle
        // must still fit on just one line in both call directions.
        compose.runOnIdle {
            call.value = call.value.copy(displayName = "Saved Contact",
                savedContactName = "Saved Contact")
        }
        assertOneLineWithoutOverflow("call-caller-number")
    }

    private fun assertOneLineWithoutOverflow(tag: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag(tag).assertExists()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
                assertTrue("Text layout must be available for $tag", action(layouts))
            }
        assertEquals("$tag must remain one line", 1, layouts.single().lineCount)
        assertTrue("$tag must fit completely without losing any digit",
            !layouts.single().hasVisualOverflow)
    }

    @Test fun incomingPhotoCoversScene_andSliderStillAnswersTheExactCaller() {
        show()
        assertPhotoCoversScene()
        compose.onNodeWithTag("call-fallback-portrait").assertDoesNotExist()
        compose.onNodeWithText("Mira Rao").assertIsDisplayed()
        compose.onNodeWithText("+15551230007").assertIsDisplayed()
        compose.onNodeWithContentDescription("Slide right to answer").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithContentDescription("Slide left to decline").assertIsDisplayed().assertIsEnabled()
        capturePreview(compose.onNodeWithTag("call-scene"), "feature-call-photo-incoming.png")
        slide(right = true)
        compose.runOnIdle { assertEquals(listOf("answer:photo-first"), events) }
    }

    @Test fun outgoingPhotoKeepsConnectedControls_andExactCallIdActions() {
        call.value = call.value.copy(state = CallStatus.DIALING, canHold = true)
        show()
        assertPhotoCoversScene()
        compose.onNodeWithTag("call-fallback-portrait").assertDoesNotExist()
        compose.onNodeWithText("CALLING").assertIsDisplayed()
        // No empty rounded controls overlay should cover the photo during dialing.
        compose.onNodeWithTag("call-controls-panel").assertDoesNotExist()
        compose.onAllNodesWithContentDescription("End call").assertCountEquals(1)
        compose.onNodeWithContentDescription("End call").assertIsDisplayed().assertIsEnabled()
        capturePreview(compose.onNodeWithTag("call-scene"), "feature-call-photo-outgoing.png")
        compose.runOnIdle { call.value = call.value.copy(state = CallStatus.ACTIVE) }
        compose.onNodeWithText("CONNECTED").assertIsDisplayed()
        compose.onNodeWithTag("call-controls-panel").assertExists()
        compose.onNodeWithContentDescription("End call").assertIsDisplayed().assertIsEnabled()
        // Quick actions stay beside the pinned red End button; secondary controls can scroll.
        listOf("Mute", "Keypad", "Audio").forEach { label ->
            compose.onNodeWithContentDescription(label).assertIsDisplayed().assertIsEnabled().performClick()
        }
        listOf("Hold", "Add call").forEach { label ->
            compose.onNodeWithContentDescription(label).performScrollTo().assertIsEnabled().performClick()
        }
        compose.onNodeWithContentDescription("End call").assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(listOf("mute:true", "keypad", "audio", "hold:photo-first:true", "add", "end:photo-first"), events)
        }
    }

    @Test fun brightPhotoInLightTheme_hasReadableIdentity_andLargeFontSliderStaysPinned() {
        photo.value = Bitmap.createBitmap(240, 400, Bitmap.Config.ARGB_8888)
            .apply { eraseColor(android.graphics.Color.WHITE) }.asImageBitmap()
        show(appearance = "light", compact = true, fontScale = 1.65f)
        assertPhotoCoversScene()
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag("call-caller-name").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
            assertTrue(action(layouts))
        }
        val pixels = compose.onNodeWithTag("call-identity-panel").captureToImage().toPixelMap()
        val background = pixels[2, pixels.height / 2]
        val foreground = layouts.single().layoutInput.style.color
        assertTrue("The actual identity panel must shade an all-white photo", background.luminance() < .20f)
        assertTrue("Caller text must remain at least 4.5:1 over the rendered panel",
            (foreground.luminance() + .05f) / (background.luminance() + .05f) >= 4.5f)

        compose.runOnIdle {
            call.value = call.value.copy(id = "photo-waiting", displayName = "A very long saved contact name for the incoming call",
                answerRequiresHold = true)
        }
        compose.onNodeWithTag("call-caller-name").performScrollTo().assertIsDisplayed()
        val scene = compose.onNodeWithTag("call-scene").fetchSemanticsNode().boundsInRoot
        val slider = compose.onNodeWithTag("incoming-call-slider").fetchSemanticsNode().boundsInRoot
        assertTrue("Large-font answer slider must stay in the visible scene", slider.top >= scene.top && slider.bottom <= scene.bottom)
        compose.onNodeWithContentDescription("Slide right to hold and answer").assertIsDisplayed().assertIsEnabled()
        capturePreview(compose.onNodeWithTag("call-scene"), "feature-call-photo-compact.png")
        slide(right = false)
        compose.runOnIdle { assertEquals(listOf("decline:photo-waiting"), events) }
        compose.runOnIdle { call.value = call.value.copy(id = "photo-connected", state = CallStatus.ACTIVE, canHold = true) }
        compose.onAllNodesWithContentDescription("End call").assertCountEquals(1)
        val end = compose.onNodeWithContentDescription("End call").assertIsDisplayed().assertIsEnabled()
            .fetchSemanticsNode().boundsInRoot
        assertTrue("Large-font photo hang-up must stay pinned without scrolling", end.top >= scene.top && end.bottom <= scene.bottom)
        compose.onNodeWithContentDescription("End call").performClick()
        compose.runOnIdle { assertEquals(listOf("decline:photo-waiting", "end:photo-connected"), events) }
    }

    @Test fun blueGlassOutgoingHasIndependentAppearance_andActiveControlsRemainAvailable() {
        call.value = call.value.copy(state = CallStatus.DIALING, canHold = true)
        showWithOutgoingStyle("glass")
        compose.onNodeWithTag("outgoing-blue-glass-background").assertExists()
        compose.onNodeWithTag("call-full-screen-photo").assertDoesNotExist()
        compose.onNodeWithText("Mira Rao").assertIsDisplayed()
        compose.onNodeWithText("CALLING").assertIsDisplayed()
        compose.onNodeWithContentDescription("End call").assertIsDisplayed().assertIsEnabled()
        compose.runOnIdle { call.value = call.value.copy(state = CallStatus.ACTIVE) }
        compose.onNodeWithText("CONNECTED").assertIsDisplayed()
        listOf("Mute", "Keypad", "Audio").forEach { label ->
            compose.onNodeWithContentDescription(label).assertIsDisplayed().assertIsEnabled()
        }
        listOf("Hold", "Add call").forEach { label ->
            compose.onNodeWithContentDescription(label).performScrollTo().assertIsEnabled()
        }
    }

    @Test fun blueGlassStyleDoesNotChangeIncomingCallScreen() {
        showWithOutgoingStyle("glass")
        assertPhotoCoversScene()
        compose.onNodeWithTag("outgoing-blue-glass-background").assertDoesNotExist()
        compose.onNodeWithContentDescription("Slide right to answer").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithContentDescription("Slide left to decline").assertIsDisplayed().assertIsEnabled()
    }

    private fun showWithOutgoingStyle(style: String) {
        compose.setContent {
            SCallerTheme("emerald") {
                val current = call.value
                CallPresentation(
                    CallUiState(
                        calls = listOf(current), canAddCall = true,
                        availableAudioOutputs = listOf(AudioOutput("earpiece", "Earpiece", AudioOutputType.EARPIECE)),
                        selectedAudioOutputId = "earpiece",
                    ),
                    current, photo.value, keypadOpen = false, hadCall = true,
                    snackbar = remember { SnackbarHostState() }, actions = actions(),
                    modifier = Modifier.fillMaxSize(), outgoingCallStyle = style,
                )
            }
        }
        compose.waitForIdle()
    }

    @Test fun missingPhotoUses3dCartoonLetter_andConferenceNeverBorrowsAPersonPhoto() {
        photo.value = null
        call.value = call.value.copy(state = CallStatus.DIALING)
        show()
        compose.onNodeWithTag("call-full-screen-photo").assertDoesNotExist()
        compose.onNodeWithTag("call-cartoon-fallback").assertExists()
        compose.onNodeWithContentDescription("Cartoon caller wearing a T-shirt with letter M").assertExists()
        compose.onNodeWithTag("call-fallback-portrait").assertDoesNotExist()
        capturePreview(compose.onNodeWithTag("call-scene"), "feature-call-photo-fallback.png")
        compose.runOnIdle {
            photo.value = portrait()
            call.value = CallInfo("conference", "Conference call", "", state = CallStatus.ACTIVE,
                isConference = true, participants = listOf(
                    ConferenceParticipant("one", "First fixture", "+15551230007", state = CallStatus.ACTIVE),
                    ConferenceParticipant("two", "Second fixture", "+15551230008", state = CallStatus.ACTIVE)))
        }
        compose.onNodeWithTag("call-full-screen-photo").assertDoesNotExist()
        compose.onNodeWithTag("call-fallback-portrait").assertIsDisplayed()
        compose.onNodeWithText("2 participants").assertIsDisplayed()
        compose.onNodeWithContentDescription("End conference").assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf("end:conference"), events) }
    }

    @Test fun unknownCallerWithoutPhotoShowsQuestionMark_butExistingPhotosRemainUntouched() {
        photo.value = null
        call.value = call.value.copy(displayName = "+919876543210", number = "+919876543210",
            savedContactName = null, state = CallStatus.RINGING)
        show()
        compose.onNodeWithTag("call-cartoon-fallback").assertExists()
        compose.onNodeWithContentDescription("Cartoon caller wearing a T-shirt with letter ?").assertExists()
        compose.onNodeWithContentDescription("Slide right to answer").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithContentDescription("Slide left to decline").assertIsDisplayed().assertIsEnabled()
    }

    @Test fun fallbackCanBeDisabledToRestoreOriginalInitialsWithoutAffectingControls() {
        photo.value = null
        call.value = call.value.copy(displayName = "Mira Rao", savedContactName = "Mira Rao",
            state = CallStatus.RINGING)
        show(cartoonFallback = false)
        compose.onNodeWithTag("call-cartoon-fallback").assertDoesNotExist()
        compose.onNodeWithTag("call-fallback-portrait").assertIsDisplayed()
        compose.onNodeWithContentDescription("Slide right to answer").assertIsDisplayed().assertIsEnabled()
    }

    private fun assertPhotoCoversScene() {
        val scene = compose.onNodeWithTag("call-scene").fetchSemanticsNode().boundsInRoot
        val image = compose.onNodeWithTag("call-full-screen-photo").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(scene.left, image.left, .5f)
        assertEquals(scene.top, image.top, .5f)
        assertEquals(scene.right, image.right, .5f)
        assertEquals(scene.bottom, image.bottom, .5f)
    }

    private fun slide(right: Boolean) = compose.onNodeWithTag("incoming-call-slider").performTouchInput {
        swipe(center, Offset(width * if (right) .95f else .05f, centerY), durationMillis = 350)
    }

    private fun actions() = CallPresentationActions(
        onAnswer = { events += "answer:$it" }, onDecline = { events += "decline:$it" },
        onEndCurrent = { events += "end-current:$it" }, onSelectCall = { events += "select:$it" },
        onMute = { events += "mute:$it" }, onKeypad = { events += "keypad" }, onAudio = { events += "audio" },
        onHold = { id, held -> events += "hold:$id:$held" }, onSwap = { a, b -> events += "swap:$a:$b" },
        onMerge = { id, targets -> events += "merge:$id:${targets.joinToString()}" },
        onMergeConference = { events += "merge-conference:$it" }, onSwapConference = { events += "swap-conference:$it" },
        onAddCall = { events += "add" }, onManageParticipants = { events += "participants" },
        onDisconnect = { events += "end:$it" },
    )

    private fun portrait(): ImageBitmap {
        // Synthetic contact artwork only; no personal photographs enter repository/test captures.
        val bitmap = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 720f, 1280f,
            intArrayOf(0xFF8DBAC9.toInt(), 0xFFE5C3A5.toInt(), 0xFF526D76.toInt()), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 720f, 1280f, paint)
        paint.shader = null
        paint.color = 0xFF274D5C.toInt()
        canvas.drawOval(RectF(35f, 720f, 685f, 1500f), paint)
        paint.color = 0xFFC88F69.toInt()
        canvas.drawRoundRect(RectF(295f, 605f, 425f, 815f), 45f, 45f, paint)
        paint.color = 0xFF3D2C28.toInt()
        canvas.drawOval(RectF(195f, 275f, 525f, 705f), paint)
        paint.color = 0xFFE0AD86.toInt()
        canvas.drawOval(RectF(225f, 340f, 495f, 715f), paint)
        paint.color = 0xFF3D2C28.toInt()
        canvas.drawOval(RectF(212f, 285f, 508f, 430f), paint)
        canvas.drawCircle(305f, 505f, 9f, paint)
        canvas.drawCircle(415f, 505f, 9f, paint)
        paint.color = 0xFFAD715E.toInt()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 6f
        canvas.drawArc(RectF(315f, 565f, 405f, 615f), 15f, 150f, false, paint)
        return bitmap.asImageBitmap()
    }
}
