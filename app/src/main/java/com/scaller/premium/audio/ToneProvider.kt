package com.scaller.premium.audio

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException

object ToneUris {
    fun forTone(packageName: String, tone: ToneSpec): Uri {
        require(ToneCatalog.find(tone.id) == tone)
        return Uri.Builder().scheme("content").authority("$packageName.tones")
            .appendPath(ToneCatalog.VERSION).appendPath("${tone.id}.wav").build()
    }

    fun read(packageName: String, uri: Uri?): ToneSpec? {
        if (uri == null || uri.scheme != "content" || uri.query != null || uri.fragment != null) return null
        val authority = uri.authority ?: return null
        // Android may add the current user ID when storing a default sound URI.
        val provider = if ('@' in authority) {
            if (authority.count { it == '@' } != 1 || authority.substringBefore('@').toIntOrNull() == null) return null
            authority.substringAfter('@')
        } else authority
        if (provider != "$packageName.tones") return null
        val parts = uri.pathSegments
        if (parts.size != 2 || parts[0] != ToneCatalog.VERSION || !parts[1].endsWith(".wav")) return null
        return ToneCatalog.find(parts[1].removeSuffix(".wav"))
    }
}

/** Fixed public audio only. No caller controls a file path, file mode or generated composition. */
class ToneProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String? = tone(uri)?.let { "audio/wav" }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("S Caller tones are read-only")
        val selected = tone(uri) ?: throw FileNotFoundException("Unknown S Caller tone")
        val app = context ?: throw FileNotFoundException("Tone provider unavailable")
        return ParcelFileDescriptor.open(ToneFiles.generated(app, selected), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val selected = tone(uri) ?: throw IllegalArgumentException("Unknown S Caller tone")
        require(selection == null && selectionArgs.isNullOrEmpty() && sortOrder == null) { "Tone queries do not accept filters" }
        val columns = projection?.toList() ?: listOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        require(columns.size <= 12 && columns.all { it in COLUMNS }) { "Unsupported tone metadata" }
        return MatrixCursor(columns.toTypedArray(), 1).apply {
            addRow(columns.map<String, Any> { column ->
                when (column) {
                    OpenableColumns.DISPLAY_NAME -> "S Caller - ${selected.title}.wav"
                    OpenableColumns.SIZE -> ToneComposer.byteCount(selected).toLong()
                    MediaStore.Audio.Media._ID -> (ToneCatalog.all.indexOf(selected) + 1).toLong()
                    MediaStore.Audio.Media.TITLE -> selected.title
                    MediaStore.Audio.Media.MIME_TYPE -> "audio/wav"
                    MediaStore.Audio.Media.DURATION -> selected.durationMillis.toLong()
                    MediaStore.Audio.Media.IS_RINGTONE -> if (selected.kind == ToneKind.RINGTONE) 1 else 0
                    MediaStore.Audio.Media.IS_NOTIFICATION -> if (selected.kind == ToneKind.NOTIFICATION) 1 else 0
                    else -> error("Unsupported metadata")
                }
            }.toTypedArray())
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException("S Caller tones are read-only")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("S Caller tones are read-only")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("S Caller tones are read-only")

    private fun tone(uri: Uri): ToneSpec? = context?.let { ToneUris.read(it.packageName, uri) }

    private companion object {
        val COLUMNS = setOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE,
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.IS_RINGTONE, MediaStore.Audio.Media.IS_NOTIFICATION)
    }
}

/** Bounded ten-file cache in device-protected storage, also available before first unlock. */
object ToneFiles {
    @Synchronized
    fun generated(context: Context, tone: ToneSpec): File {
        require(ToneCatalog.find(tone.id) == tone) { "Unknown tone" }
        val storage = context.createDeviceProtectedStorageContext()
        val directory = File(storage.filesDir, "original_tones_${ToneCatalog.VERSION}")
        check(directory.isDirectory || directory.mkdirs()) { "Tone storage is unavailable" }
        val file = File(directory, "${tone.id}.wav")
        if (file.isFile && file.length() == ToneComposer.byteCount(tone).toLong() && validHeader(file)) return file
        val atomic = AtomicFile(file)
        val output = atomic.startWrite()
        try {
            output.write(ToneComposer.compose(tone))
            atomic.finishWrite(output)
        } catch (error: Throwable) {
            atomic.failWrite(output)
            throw error
        }
        return file
    }

    private fun validHeader(file: File): Boolean = runCatching {
        file.inputStream().use { input ->
            val header = ByteArray(12)
            input.read(header) == 12 && header.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "RIFF" &&
                header.copyOfRange(8, 12).toString(Charsets.US_ASCII) == "WAVE"
        }
    }.getOrDefault(false)
}
