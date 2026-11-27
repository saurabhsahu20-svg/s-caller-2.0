package com.scaller.premium.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Physical hand preference is retained even when the interface uses an RTL language. */
@Composable
fun OneHandedKeypad(
    hand: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(
        modifier.fillMaxWidth(),
        contentAlignment = when (hand) {
            "left" -> AbsoluteAlignment.TopLeft
            "right" -> AbsoluteAlignment.TopRight
            else -> Alignment.TopCenter
        },
    ) {
        val keypadWidth = if (hand == "left" || hand == "right") {
            (maxWidth * .8f).coerceAtLeast(240.dp).coerceAtMost(maxWidth)
        } else maxWidth
        Column(Modifier.width(keypadWidth), content = content)
    }
}
