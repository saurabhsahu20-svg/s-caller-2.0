package com.scaller.premium.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scaller.premium.audio.ToneCatalog
import com.scaller.premium.audio.ToneKind
import com.scaller.premium.audio.TonePreviewState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ToneSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun previewAndPermissionReturnNeverSetASoundWithoutAnExplicitSetAction() {
        val allowed = mutableStateOf(false)
        val actions = mutableListOf<String>()
        val tone = ToneCatalog.forKind(ToneKind.NOTIFICATION).first()
        compose.setContent { SCallerTheme("emerald") {
            TonePickerContent(ToneKind.NOTIFICATION, allowed.value, null, TonePreviewState(),
                false, false, null, false,
                onKind = {}, onPreview = { actions += "preview:${it.id}" },
                onApply = { actions += "set:${it.id}" }, onAllow = { actions += "allow" },
                onMessageAppSettings = {}, onSoundSettings = {}, onClose = {})
        } }
        compose.onNodeWithTag("tone-preview-${tone.id}").performScrollTo().assertIsEnabled().performClick()
        compose.onNodeWithTag("tone-apply-${tone.id}").assertIsNotEnabled()
        compose.onNodeWithTag("tone-allow-settings").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(listOf("preview:${tone.id}", "allow"), actions)
            allowed.value = true
        }
        compose.onNodeWithTag("tone-apply-${tone.id}").performScrollTo().assertIsEnabled()
        compose.runOnIdle { assertEquals(listOf("preview:${tone.id}", "allow"), actions) }
        compose.onNodeWithTag("tone-apply-${tone.id}").performClick()
        compose.runOnIdle { assertEquals(listOf("preview:${tone.id}", "allow", "set:${tone.id}"), actions) }
    }

    @Test fun messageChoicesStaySeparateAndTheAppSettingsShortcutDoesNotApplyATone() {
        val kind = mutableStateOf(ToneKind.RINGTONE)
        val actions = mutableListOf<String>()
        val selected = ToneCatalog.forKind(ToneKind.RINGTONE).first()
        compose.setContent { SCallerTheme("emerald") {
            TonePickerContent(kind.value, true, if (kind.value == ToneKind.RINGTONE) selected.id else null,
                TonePreviewState(), false, false, null, false,
                onKind = { kind.value = it }, onPreview = { actions += "preview:${it.id}" },
                onApply = { actions += "set:${it.id}" }, onAllow = {},
                onMessageAppSettings = { actions += "message-settings" }, onSoundSettings = {}, onClose = {})
        } }
        for (tone in ToneCatalog.forKind(ToneKind.RINGTONE)) compose.onNodeWithTag("tone-card-${tone.id}").assertExists()
        compose.onNodeWithTag("tone-kind-NOTIFICATION").performClick()
        for (tone in ToneCatalog.forKind(ToneKind.NOTIFICATION)) compose.onNodeWithTag("tone-card-${tone.id}").assertExists()
        compose.onNodeWithTag("tone-card-${selected.id}").assertDoesNotExist()
        compose.onNodeWithTag("tone-message-settings").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("message-settings"), actions) }
        val message = ToneCatalog.forKind(ToneKind.NOTIFICATION).first()
        compose.onNodeWithTag("tone-apply-${message.id}").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf("message-settings", "set:${message.id}"), actions) }
    }

    @Test fun anActiveCallDisablesPreviewAndSetUntilTheCallEnds() {
        val callInProgress = mutableStateOf(true)
        val tone = ToneCatalog.forKind(ToneKind.NOTIFICATION).first()
        compose.setContent { SCallerTheme("emerald") {
            TonePickerContent(ToneKind.NOTIFICATION, true, null, TonePreviewState(),
                false, callInProgress.value, null, false,
                onKind = {}, onPreview = {}, onApply = {}, onAllow = {},
                onMessageAppSettings = {}, onSoundSettings = {}, onClose = {})
        } }
        compose.onNodeWithTag("tone-call-active").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("tone-preview-${tone.id}").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("tone-apply-${tone.id}").assertIsNotEnabled()
        compose.runOnIdle { callInProgress.value = false }
        compose.onNodeWithTag("tone-call-active").assertDoesNotExist()
        compose.onNodeWithTag("tone-preview-${tone.id}").performScrollTo().assertIsEnabled()
        compose.onNodeWithTag("tone-apply-${tone.id}").assertIsEnabled()
    }
}
