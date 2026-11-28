package com.scaller.premium.ui

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.exifinterface.media.ExifInterface
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal const val CALL_PHOTO_MAX_SIDE = 2048
internal const val CALL_PHOTO_MAX_PIXELS = 3_000_000L

/** A new request object also distinguishes A → B → A from an old, cancelled A load. */
private class CallPhotoRequest(val callId: String, val uri: String)
private data class LoadedCallPhoto(val request: CallPhotoRequest, val photo: ImageBitmap?)

internal fun interface CallPhotoDecoder {
    suspend fun decode(uri: String): ImageBitmap?
}

/**
 * Loads only the current caller's local provider photo, without delaying call controls.
 * No bitmap cache is shared between calls; a new call or URI hides the old result immediately.
 */
@Composable
fun rememberCallPhoto(callId: String?, photoUri: String?): ImageBitmap? {
    val resolver = LocalContext.current.applicationContext.contentResolver
    val decoder = remember(resolver) {
        CallPhotoDecoder { uri -> loadCallPhoto(uri, resolver::openInputStream) }
    }
    return rememberDecodedCallPhoto(callId, photoUri, decoder)
}

@Composable
internal fun rememberDecodedCallPhoto(callId: String?, photoUri: String?, decoder: CallPhotoDecoder): ImageBitmap? {
    val request = remember(callId, photoUri, decoder) {
        if (callId.isNullOrBlank() || photoUri.isNullOrBlank()) null else CallPhotoRequest(callId, photoUri)
    }
    val loaded by produceState<LoadedCallPhoto?>(null, request) {
        value = null
        if (request != null) {
            val photo = decoder.decode(request.uri)
            currentCoroutineContext().ensureActive()
            value = LoadedCallPhoto(request, photo)
        }
    }
    // produceState keeps its preceding value until its new producer starts. Mask it
    // during composition, rather than allowing even one frame of the previous caller.
    return loaded?.takeIf { it.request === request }?.photo
}

/** The stream boundary is injectable for native fixture tests; production supplies ContentResolver. */
internal suspend fun loadCallPhoto(photoUri: String?, openStream: (Uri) -> InputStream?): ImageBitmap? =
    withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        if (photoUri.isNullOrBlank()) return@withContext null
        try {
            val uri = Uri.parse(photoUri)
            if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority.isNullOrBlank()) return@withContext null
            val bitmap = decodeProviderPhoto { openStream(uri) }
            currentCoroutineContext().ensureActive()
            bitmap?.asImageBitmap()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            // Includes revoked provider permission, a deleted contact and unsupported image data.
            null
        } catch (_: OutOfMemoryError) {
            // A photo is optional. Call controls must remain available under memory pressure.
            null
        }
    }

/** No upscaling, and both the longest dimension and total pixel count are bounded. */
internal fun callPhotoSampleSize(width: Int, height: Int): Int? {
    if (width <= 0 || height <= 0) return null
    var sample = 1
    while (true) {
        val sampledWidth = (width.toLong() + sample - 1) / sample
        val sampledHeight = (height.toLong() + sample - 1) / sample
        if (sampledWidth <= CALL_PHOTO_MAX_SIDE && sampledHeight <= CALL_PHOTO_MAX_SIDE &&
            sampledWidth * sampledHeight <= CALL_PHOTO_MAX_PIXELS) return sample
        sample *= 2
    }
}

private fun withinPhotoBudget(bitmap: Bitmap): Boolean = bitmap.width <= CALL_PHOTO_MAX_SIDE &&
    bitmap.height <= CALL_PHOTO_MAX_SIDE && bitmap.width.toLong() * bitmap.height <= CALL_PHOTO_MAX_PIXELS

private suspend fun decodeProviderPhoto(openStream: () -> InputStream?): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    val headerStream = openStream() ?: return null
    headerStream.use { BitmapFactory.decodeStream(it, null, bounds) }
    val sample = callPhotoSampleSize(bounds.outWidth, bounds.outHeight) ?: return null
    currentCoroutineContext().ensureActive()
    // The compatibility reader handles short JPEGs rejected by Android 8's framework reader.
    val orientation = try {
        openStream()?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
            ?: return null
    } catch (_: IOException) {
        ExifInterface.ORIENTATION_NORMAL
    }
    currentCoroutineContext().ensureActive()
    val bitmap = openStream()?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply {
            inSampleSize = sample
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        })
    } ?: return null
    if (!withinPhotoBudget(bitmap)) {
        bitmap.recycle()
        return null
    }
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(270f); matrix.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
        else -> return bitmap
    }
    val oriented = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    if (oriented !== bitmap) bitmap.recycle()
    return oriented
}
