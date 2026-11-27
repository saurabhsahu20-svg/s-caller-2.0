package com.scaller.premium.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OneHandedKeypadTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun handPreferenceChangesWidthAndPhysicalEdge_inLtrAndRtl() {
        val hand = mutableStateOf("off")
        val direction = mutableStateOf(LayoutDirection.Ltr)
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction.value) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    OneHandedKeypad(hand.value, Modifier.width(320.dp).testTag("keypad-frame")) {
                        Box(Modifier.fillMaxWidth().height(80.dp).testTag("keypad-content"))
                    }
                }
            }
        }
        for (layout in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
            compose.runOnIdle { direction.value = layout; hand.value = "off" }
            val frame = compose.onNodeWithTag("keypad-frame").fetchSemanticsNode().boundsInRoot
            val full = compose.onNodeWithTag("keypad-content").fetchSemanticsNode().boundsInRoot
            assertEquals(frame.width, full.width, 1f)
            for (selectedHand in listOf("left", "right")) {
                compose.runOnIdle { hand.value = selectedHand }
                val keypad = compose.onNodeWithTag("keypad-content").fetchSemanticsNode().boundsInRoot
                assertTrue("One-handed keypad is narrower", keypad.width < full.width)
                assertEquals(full.width * .8f, keypad.width, 1f)
                if (selectedHand == "left") assertEquals(frame.left, keypad.left, 1f)
                else assertEquals(frame.right, keypad.right, 1f)
            }
        }
    }

    @Test
    fun narrowAvailableWidthIsRespected_forEitherHand() {
        val hand = mutableStateOf("left")
        compose.setContent {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                OneHandedKeypad(hand.value, Modifier.width(200.dp).testTag("keypad-frame")) {
                    Box(Modifier.fillMaxWidth().height(80.dp).testTag("keypad-content"))
                }
            }
        }
        for (selectedHand in listOf("left", "right")) {
            compose.runOnIdle { hand.value = selectedHand }
            val frame = compose.onNodeWithTag("keypad-frame").fetchSemanticsNode().boundsInRoot
            val keypad = compose.onNodeWithTag("keypad-content").fetchSemanticsNode().boundsInRoot
            assertEquals(frame.width, keypad.width, 1f)
            assertEquals(frame.left, keypad.left, 1f)
            assertEquals(frame.right, keypad.right, 1f)
        }
    }
}
