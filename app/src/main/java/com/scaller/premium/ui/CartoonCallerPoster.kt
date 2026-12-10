package com.scaller.premium.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint as AndroidPaint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.scaller.premium.telecom.CallInfo
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * A photo-free contact gets the first letter of their actual name.
 * A number, private caller, or unknown caller gets '?' -- never a guessed identity.
 * Roman A-Z names print one clear capital letter. Common Devanagari initials
 * are mapped to their roman counterpart for the requested A-Z shirt design.
 */
internal fun callerShirtInitial(call: CallInfo): String {
    val label = callerGivenName(call) ?: call.savedContactName?.takeIf(String::isNotBlank)
        ?: call.displayName.takeIf { name ->
            name.isNotBlank() &&
                name != call.number &&
                !name.contains("unknown", ignoreCase = true) &&
                !name.contains("private", ignoreCase = true) &&
                !name.contains("anonymous", ignoreCase = true) &&
                !name.contains("restricted", ignoreCase = true) &&
                name != "Conference call"
        }
        ?: return "?"
    val first = label.trim().firstOrNull(Char::isLetter) ?: return "?"
    val latin = first.uppercaseChar()
    if (latin in 'A'..'Z') return latin.toString()
    val devanagari = when (first) {
        'अ','आ','ऐ','ए' -> 'A'
        'इ','ई' -> 'I'
        'उ','ऊ','ओ','औ' -> 'U'
        'क','ख','क़' -> 'K'
        'ग','घ','ग़' -> 'G'
        'च','छ' -> 'C'
        'ज','झ','ज़' -> 'J'
        'ट','ठ','त','थ' -> 'T'
        'ड','ढ','द','ध' -> 'D'
        'न','ण','ञ' -> 'N'
        'प' -> 'P'
        'फ','फ़' -> 'F'
        'ब','भ' -> 'B'
        'म' -> 'M'
        'य' -> 'Y'
        'र','ऋ' -> 'R'
        'ल','ळ' -> 'L'
        'व' -> 'V'
        'श','ष','स' -> 'S'
        'ह' -> 'H'
        else -> '?'
    }
    return devanagari.toString()
}

private class MascotRequest(val callId: String, val initial: String)
private data class MascotLoad(val request: MascotRequest, val image: ImageBitmap?)

@Composable
internal fun CartoonCallerPoster(call: CallInfo, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val initial = callerShirtInitial(call)
    val style = remember(call.savedContactName, call.displayName, call.networkCallerName) {
        callerPortraitStyle(callerGivenName(call))
    }
    val request = remember(call.id, initial, style) { MascotRequest(call.id, initial) }
    val loaded by produceState<MascotLoad?>(initialValue = null, request) {
        value = null
        val image = withContext(Dispatchers.IO) {
            try {
                context.assets.open(style.asset).use { stream ->
                    BitmapFactory.decodeStream(stream)
                }?.let { base ->
                    currentCoroutineContext().ensureActive()
                    try {
                        val printed = base.copy(Bitmap.Config.ARGB_8888, true)
                        val canvas = AndroidCanvas(printed)
                        val letters = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.SUBPIXEL_TEXT_FLAG).apply {
                            color = AndroidColor.rgb(255, 244, 219)
                            textAlign = AndroidPaint.Align.CENTER
                            typeface = Typeface.create(if (style == CallerPortraitStyle.CLASSIC) "sans-serif-black" else "serif", Typeface.BOLD)
                            textSize = base.width * (if (style == CallerPortraitStyle.CLASSIC) .255f else .40f)
                            setShadowLayer(base.width * .019f, 0f, base.height * .006f, AndroidColor.rgb(2, 16, 82))
                        }
                        // The blank T-shirt's chest is centered at 71% of the original artwork.
                        val centerY = if (style == CallerPortraitStyle.CLASSIC) .71f else .675f
                        val baseline = base.height * centerY - (letters.ascent() + letters.descent()) / 2f
                        canvas.drawText(initial, base.width * .50f, baseline, letters)
                        printed.asImageBitmap()
                    } finally {
                        base.recycle()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The embedded asset is optional. A vector-style cartoon is always available.
                null
            } catch (_: OutOfMemoryError) {
                null
            }
        }
        currentCoroutineContext().ensureActive()
        value = MascotLoad(request, image)
    }
    // Mask the previous caller's art until the newly selected letter/photo is ready.
    val currentImage = loaded?.takeIf { it.request === request }?.image
    Box(modifier.fillMaxSize()
        .background(Brush.verticalGradient(listOf(
            Color(0xFF06112F), Color(0xFF113DC0), Color(0xFF0858D5), Color(0xFF03102B)
        )))
        .testTag("call-cartoon-fallback")
        .semantics { contentDescription = "Cartoon caller wearing a T-shirt with letter " + initial }) {
        Box(Modifier.matchParentSize().background(Brush.radialGradient(
            listOf(Color(0xFF00A5FF).copy(alpha = .38f), Color.Transparent),
            radius = 980f
        )))
        Box(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxWidth().fillMaxHeight(if (style == CallerPortraitStyle.CLASSIC) .74f else 1f).align(Alignment.BottomCenter)
                .testTag("cartoon-character")) {
                if (currentImage != null) {
                    Image(
                        bitmap = currentImage,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize().testTag("cartoon-image"),
                        contentScale = if (style != CallerPortraitStyle.CLASSIC && maxHeight > maxWidth) ContentScale.Crop else ContentScale.Fit
                    )
                } else {
                    LightweightCartoon(initial, style, Modifier.fillMaxSize().testTag("cartoon-vector"))
                }
            }
        }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = .12f),
            .31f to Color.Transparent,
            .72f to Color.Transparent,
            1f to Color(0xFF020717).copy(alpha = .78f),
        )))
    }
}

@Composable
private fun LightweightCartoon(initial: String, style: CallerPortraitStyle, modifier: Modifier = Modifier) {
    // Works even when the optional HD picture has not yet been packed.
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawCircle(Color(0xFF2FA9FF).copy(alpha = .23f), radius = w * .40f,
            center = Offset(w * .5f, h * .45f))
        drawRoundRect(
            brush = Brush.verticalGradient(if (style == CallerPortraitStyle.LAVENDER)
                listOf(Color(0xFFBC92DC), Color(0xFF744DA2)) else listOf(Color(0xFF1867F5), Color(0xFF071D8F))),
            topLeft = Offset(w * .16f, h * .63f), size = Size(w * .68f, h * .43f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * .18f)
        )
        drawOval(
            brush = Brush.verticalGradient(listOf(Color(0xFFFFDCC2), Color(0xFFDB957D))),
            topLeft = Offset(w * .28f, h * .23f), size = Size(w * .44f, h * .46f)
        )
        drawOval(Color(0xFF151829), topLeft = Offset(w * .24f, h * .14f),
            size = Size(w * .52f, h * .26f))
        if (style == CallerPortraitStyle.LAVENDER) {
            drawOval(Color(0xFF47302A), topLeft = Offset(w * .18f, h * .29f), size = Size(w * .16f, h * .38f))
        } else {
            drawOval(Color(0xFFFAFAFF), topLeft = Offset(w * .26f, h * .12f),
                size = Size(w * .48f, h * .16f))
            drawArc(Color(0xFF101C35), startAngle = 194f, sweepAngle = 150f, useCenter = false,
                topLeft = Offset(w * .18f, h * .09f), size = Size(w * .64f, h * .42f),
                style = Stroke(width = w * .035f))
            for (side in listOf(.23f, .77f)) {
                drawCircle(Color(0xFF0B183E), radius = w * .11f,
                    center = Offset(w * side, h * .40f))
                drawCircle(Color(0xFF237BFF), radius = w * .077f,
                    center = Offset(w * side, h * .40f), style = Stroke(width = w * .016f))
            }
        }
        for (x in listOf(.42f, .58f)) {
            drawCircle(Color.White, w * .051f, Offset(w * x, h * .43f))
            drawCircle(Color(0xFF3E291E), w * .033f, Offset(w * x, h * .43f))
        }
        val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            textAlign = AndroidPaint.Align.CENTER
            textSize = w * .29f
            setShadowLayer(5f, 0f, 4f, AndroidColor.BLACK)
        }
        drawContext.canvas.nativeCanvas.drawText(initial, w * .50f, h * .88f, paint)
    }
}
