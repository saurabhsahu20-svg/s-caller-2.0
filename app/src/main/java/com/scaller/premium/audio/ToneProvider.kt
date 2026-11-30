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
        val imported = ToneCatalog.isImported(tone)
        return Uri.Builder().scheme("content").authority("$packageName.tones")
            .appendPath(if (imported) ToneCatalog.IMPORT_VERSION else ToneCatalog.VERSION)
            .appendPath("${tone.id}.${if (imported) "mp3" else "wav"}").build()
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
        if (parts.size != 2) return null
        val imported = parts[0] == ToneCatalog.IMPORT_VERSION && parts[1].endsWith(".mp3")
        val legacy = parts[0] == ToneCatalog.VERSION && parts[1].endsWith(".wav")
        if (!imported && !legacy) return null
        val id = parts[1].removeSuffix(if (imported) ".mp3" else ".wav")
        return ToneCatalog.find(id)?.takeIf { ToneCatalog.isImported(it) == imported }
    }
}

/** Fixed public audio only. No caller controls a file path, file mode or generated composition. */
class ToneProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String? = tone(uri)?.let {
        if (ToneCatalog.isImported(it)) "audio/mpeg" else "audio/wav"
    }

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
                    OpenableColumns.DISPLAY_NAME -> "S Caller - ${selected.title}.${if (ToneCatalog.isImported(selected)) "mp3" else "wav"}"
                    OpenableColumns.SIZE -> ToneFiles.size(context ?: error("Provider unavailable"), selected)
                    MediaStore.Audio.Media._ID -> (ToneCatalog.all.indexOf(selected) + 1).toLong()
                    MediaStore.Audio.Media.TITLE -> selected.title
                    MediaStore.Audio.Media.MIME_TYPE -> if (ToneCatalog.isImported(selected)) "audio/mpeg" else "audio/wav"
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
        if (ToneCatalog.isImported(tone)) {
            return imported(context, tone)
                ?: throw FileNotFoundException("Import this music tone from your phone first")
        }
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

    fun size(context: Context, tone: ToneSpec): Long =
        if (ToneCatalog.isImported(tone)) imported(context, tone)?.length() ?: 0L
        else ToneComposer.byteCount(tone).toLong()

    /** All ten assets available only in the private, fully bundled APK build. */
    fun bundledAvailable(context: Context): Boolean = runCatching {
        val available = context.assets.list("ringtones").orEmpty().toSet()
        ToneCatalog.importedRingtones.all { ToneCatalog.expectedFileName(it) in available }
    }.getOrDefault(false)

    /**
     * Prefer original user-supplied MP3s packaged in assets/ringtones. These are copied
     * atomically into device-protected local storage so Android's ringtone provider can
     * serve them even before the first unlock. Earlier imported music also remains valid.
     * No network request or user file picker is needed when the APK contains the tracks.
     */
    @Synchronized
    fun imported(context: Context, tone: ToneSpec): File? {
        if (!ToneCatalog.isImported(tone)) return null
        val storage = context.createDeviceProtectedStorageContext()
        val dir = File(storage.filesDir, "imported_tones_${ToneCatalog.IMPORT_VERSION}")
        val target = File(dir, "${tone.id}.mp3")
        if (validMp3(target)) return target

        val name = ToneCatalog.expectedFileName(tone) ?: return null
        val available = runCatching { context.assets.list("ringtones").orEmpty().contains(name) }.getOrDefault(false)
        if (!available) return null
        if (!dir.exists() && !dir.mkdirs()) return null
        val atomic = AtomicFile(target)
        var output: java.io.FileOutputStream? = null
        try {
            output = atomic.startWrite()
            context.assets.open("ringtones/$name").use { input ->
                val buffer = ByteArray(16_384)
                var count = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    count += n
                    check(count <= 2_200_000L) { "Ringtone file exceeds safe limit" }
                    output.write(buffer, 0, n)
                }
                check(count >= 20_000) { "Bundled ringtone is incomplete" }
            }
            atomic.finishWrite(output)
        } catch (_: Exception) {
            output?.let { atomic.failWrite(it) }
            return null
        }
        return target.takeIf(::validMp3)
    }

    private fun validMp3(file: File): Boolean = file.isFile &&
        file.length() in 20_000L..2_200_000L &&
        runCatching {
            file.inputStream().use { input ->
                val prefix = ByteArray(3)
                input.read(prefix) == 3 && (String(prefix, Charsets.US_ASCII) == "ID3" ||
                    ((prefix[0].toInt() and 0xff) == 0xff && (prefix[1].toInt() and 0xe0) == 0xe0))
            }
        }.getOrDefault(false)

    private fun validHeader(file: File): Boolean = runCatching {
        file.inputStream().use { input ->
            val header = ByteArray(12)
            input.read(header) == 12 && header.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "RIFF" &&
                header.copyOfRange(8, 12).toString(Charsets.US_ASCII) == "WAVE"
        }
    }.getOrDefault(false)
}
