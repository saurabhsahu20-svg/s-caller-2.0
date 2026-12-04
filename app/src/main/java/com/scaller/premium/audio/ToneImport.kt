package com.scaller.premium.audio

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class ToneImportResult(val imported: Int, val errors: List<String>)

/**
 * A bounded, user-driven Storage Access Framework import. No user music is uploaded to
 * GitHub or copied outside device-protected app storage. Existing valid tones survive
 * invalid input, interrupted imports, and subsequent app updates.
 */
object ToneImporter {
    suspend fun import(context: Context, chosen: List<Uri>): ToneImportResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val allowed = ToneCatalog.importedRingtones.associateBy { ToneCatalog.expectedFileName(it) }
        val errors = mutableListOf<String>()
        var imported = 0
        for (uri in chosen.take(20).distinct()) {
            try {
                val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
                val (name, size) = resolver.query(uri, columns, null, null, null)?.use { cursor ->
                    if (!cursor.moveToFirst()) null
                    else cursor.getString(0) to if (cursor.isNull(1)) -1L else cursor.getLong(1)
                } ?: error("File metadata unavailable")
                val tone = allowed[name] ?: error("Unrecognized name: ${name.take(45)}")
                if (size != -1L) check(size in 20_000L..2_200_000L) { "MP3 is too large or too small" }
                val storage = context.createDeviceProtectedStorageContext()
                val directory = File(storage.filesDir, "imported_tones_${ToneCatalog.IMPORT_VERSION}")
                check(directory.isDirectory || directory.mkdirs()) { "Tone storage unavailable" }
                val target = File(directory, "${tone.id}.mp3")
                val atomic = AtomicFile(target)
                val stream = resolver.openInputStream(uri) ?: error("Cannot read MP3")
                val output = atomic.startWrite()
                var success = false
                try {
                    stream.use { input ->
                        val header = ByteArray(3)
                        check(input.read(header) == 3 &&
                            (String(header, Charsets.US_ASCII) == "ID3" ||
                                (header[0].toInt() and 255 == 255 && header[1].toInt() and 224 == 224))) {
                            "Only valid MP3 files are accepted"
                        }
                        output.write(header)
                        var total = 3L
                        val buffer = ByteArray(16_384)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            check(total <= 2_200_000L) { "MP3 is too large" }
                            output.write(buffer, 0, n)
                        }
                        check(total >= 20_000L) { "MP3 file is empty" }
                    }
                    atomic.finishWrite(output)
                    success = true
                } finally {
                    if (!success) atomic.failWrite(output)
                }
                // Verify the *saved* file decodes as the expected ~30-second ringtone.
                val duration = runCatching {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(target.absolutePath)
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong()
                    } finally { retriever.release() }
                }.getOrNull()
                if (duration == null || duration !in 29_300L..30_700L) {
                    target.delete()
                    error("File is not a playable 30-second MP3")
                }
                imported++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                errors += failure.message ?: "This MP3 could not be imported"
            }
        }
        ToneImportResult(imported, errors.take(5))
    }
}
