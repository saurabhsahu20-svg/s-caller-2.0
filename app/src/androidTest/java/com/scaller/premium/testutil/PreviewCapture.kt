package com.scaller.premium.testutil

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/** Only synthetic fixtures / empty emulator screens are captured by these tests. */
fun capturePreview(node: SemanticsNodeInteraction, filename: String) {
    savePreviewBitmap(node.captureToImage().asAndroidBitmap(), filename)
}

/** Captures dialog windows on every supported API, including Android 8. */
fun captureDisplayPreview(filename: String) {
    val bitmap = checkNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()) {
        "Android could not capture the emulator display"
    }
    try {
        savePreviewBitmap(bitmap, filename)
    } finally {
        bitmap.recycle()
    }
}

fun savePreviewBitmap(bitmap: Bitmap, filename: String) {
    require(filename.matches(Regex("feature-[a-z-]+\\.png")))
    val directory = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "qa")
    check(directory.isDirectory || directory.mkdirs())
    File(directory, filename).outputStream().use { output ->
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
    }
}
