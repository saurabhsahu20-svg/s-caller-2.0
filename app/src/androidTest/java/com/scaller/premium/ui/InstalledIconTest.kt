package com.scaller.premium.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.scaller.premium.testutil.savePreviewBitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InstalledIconTest {
    @Test
    fun installedLauncherResolvesRenderableAdaptiveIconAndThemedLayer() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = context.packageManager
        val launch = requireNotNull(manager.getLaunchIntentForPackage(context.packageName))
        assertEquals(context.packageName, requireNotNull(manager.resolveActivity(launch, 0)).activityInfo.packageName)
        val application = manager.getApplicationInfo(context.packageName, 0)
        assertTrue("The installed manifest declares an icon resource", application.icon != 0)
        val resolved = manager.getApplicationIcon(application)
        assertTrue("PackageManager resolves the installed adaptive icon", resolved is AdaptiveIconDrawable)
        val icon = resolved as AdaptiveIconDrawable
        assertNotNull(icon.background)
        assertNotNull(icon.foreground)
        assertRenderable(icon.foreground)
        if (Build.VERSION.SDK_INT >= 33) {
            assertNotNull("The installed API33+ icon supplies a themed layer", icon.monochrome)
            assertRenderable(requireNotNull(icon.monochrome))
        }
        savePreviewBitmap(render(icon, 256), "feature-app-icon.png")
    }

    private fun assertRenderable(drawable: Drawable) {
        val bitmap = render(drawable, 96)
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        assertTrue("Resolved icon layer contains visible artwork", pixels.any { Color.alpha(it) > 0 })
    }

    private fun render(drawable: Drawable, size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(Canvas(bitmap))
        return bitmap
    }
}
