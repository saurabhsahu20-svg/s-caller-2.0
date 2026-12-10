package com.scaller.premium.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scaller.premium.data.SpamAssessment
import com.scaller.premium.data.WarningStrength
import com.scaller.premium.telecom.CallInfo
import com.scaller.premium.telecom.CallStatus
import com.scaller.premium.telecom.CallUiState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CallerPosterSpamUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun suspiciousIncomingCallStillHasAnswerAndDeclineControls() {
        val current = CallInfo(id = "test", displayName = "Instant Loan Offer",
            number = "+918085808586", state = CallStatus.RINGING)
        compose.setContent {
            SCallerTheme("emerald") {
                CallPresentation(
                    CallUiState(calls = listOf(current)), current,
                    photo = null, keypadOpen = false, hadCall = true,
                    snackbar = remember { SnackbarHostState() },
                    actions = CallPresentationActions(
                        onAnswer = {}, onDecline = {}, onEndCurrent = {}, onSelectCall = {},
                        onMute = {}, onKeypad = {}, onAudio = {}, onHold = { _, _ -> },
                        onSwap = { _, _ -> }, onMerge = { _, _ -> }, onMergeConference = {},
                        onSwapConference = {}, onAddCall = {}, onManageParticipants = {},
                        onDisconnect = {}
                    ),
                    spamAssessment = SpamAssessment(WarningStrength.CAUTION, "Possible loan promotion",
                        "Caller label only · not independently verified"),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        compose.onNodeWithTag("incoming-spam-warning").assertExists()
        compose.onNodeWithContentDescription("Slide right to answer").assertIsDisplayed()
        compose.onNodeWithContentDescription("Slide left to decline").assertIsDisplayed()
    }
}
