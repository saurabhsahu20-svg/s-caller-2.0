package com.scaller.premium.audio

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class ToneApplyStatus { APPLIED, PERMISSION_REQUIRED, FAILED }
data class ToneApplyResult(val status: ToneApplyStatus, val message: String)

object ToneDefaults {
    fun canWrite(context: Context): Boolean = runCatching { Settings.System.canWrite(context) }.getOrDefault(false)

    fun currentId(context: Context, kind: ToneKind): String? = runCatching {
        ToneUris.read(context.packageName, RingtoneManager.getActualDefaultRingtoneUri(context, type(kind)))
            ?.takeIf { it.kind == kind }?.id
    }.getOrNull()

    /** Called only by an explicit Set action; returning from permission settings never applies a tone. */
    suspend fun apply(context: Context, tone: ToneSpec): ToneApplyResult = withContext(Dispatchers.IO) {
        if (ToneCatalog.find(tone.id) != tone) return@withContext ToneApplyResult(ToneApplyStatus.FAILED, "Choose an available tone.")
        if (!canWrite(context)) return@withContext ToneApplyResult(ToneApplyStatus.PERMISSION_REQUIRED,
            "Allow sound changes, then tap Set again.")
        try {
            val uri = ToneUris.forTone(context.packageName, tone)
            // Validate the source before changing any system default. Android also checks this MIME.
            val imported = ToneCatalog.isImported(tone)
            if (imported && ToneFiles.imported(context, tone) == null)
                return@withContext ToneApplyResult(ToneApplyStatus.FAILED,
                    "Import the 30-second MP3 first, then tap Set ringtone.")
            check(context.contentResolver.getType(uri) == if (imported) "audio/mpeg" else "audio/wav")
            context.contentResolver.openInputStream(uri).use { input ->
                check(input != null)
                val header = ByteArray(12)
                val count = input.read(header)
                check(if (imported) count >= 3 &&
                    (header.copyOfRange(0, 3).toString(Charsets.US_ASCII) == "ID3" ||
                        (header[0].toInt() and 255 == 255 && (header[1].toInt() and 224) == 224))
                    else count == 12 && header.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "RIFF")
            }
            RingtoneManager.setActualDefaultRingtoneUri(context, type(tone.kind), uri)
            if (currentId(context, tone.kind) != tone.id) {
                ToneApplyResult(ToneApplyStatus.FAILED, "Android did not apply this tone. Review your phone's sound settings.")
            } else ToneApplyResult(ToneApplyStatus.APPLIED, when (tone.kind) {
                ToneKind.RINGTONE -> "${tone.title} is your default ringtone."
                ToneKind.NOTIFICATION -> "${tone.title} is your default notification tone. Your messaging app may use its own sound."
            })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            ToneApplyResult(ToneApplyStatus.PERMISSION_REQUIRED, "Sound changes were not allowed. Review access, then tap Set again.")
        } catch (_: Exception) {
            ToneApplyResult(ToneApplyStatus.FAILED, "The tone could not be applied. Try again or open your phone's sound settings.")
        }
    }

    fun openWriteSettings(context: Context): Result<Unit> {
        for (intent in listOf(
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")),
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS),
        )) {
            val result = runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            if (result.isSuccess) return Result.success(Unit)
        }
        return Result.failure(IllegalStateException("Open Android Settings, then Special app access and Modify system settings for S Caller."))
    }

    fun openSoundSettings(context: Context): Result<Unit> = runCatching {
        context.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun type(kind: ToneKind): Int = when (kind) {
        ToneKind.RINGTONE -> RingtoneManager.TYPE_RINGTONE
        ToneKind.NOTIFICATION -> RingtoneManager.TYPE_NOTIFICATION
    }
}

data class TonePreviewState(val toneId: String? = null, val preparing: Boolean = false, val error: String? = null)

/** One user-started preview at a time. No recording, volume changes, loops or background playback. */
class TonePreviewController(context: Context, private val onState: (TonePreviewState) -> Unit) {
    private val app = context.applicationContext
    private val manager = app.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var generation = 0L
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private var stopTimer: Runnable? = null
    private var playbackAllowed = false

    fun setPlaybackAllowed(allowed: Boolean) {
        playbackAllowed = allowed
        if (!allowed) stop()
    }

    suspend fun preview(tone: ToneSpec) {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (!playbackAllowed) return
        stop()
        val request = generation
        onState(TonePreviewState(tone.id, preparing = true))
        val file = try {
            withContext(Dispatchers.IO) { ToneFiles.generated(app, tone) }
        } catch (cancelled: CancellationException) {
            if (request == generation) stop()
            throw cancelled
        } catch (_: Exception) {
            if (request == generation) fail("This preview could not be opened. Try again.")
            return
        }
        if (request != generation || !playbackAllowed) return
        try {
            val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            val requestFocus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attributes).setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener({ change -> if (change < 0 && request == generation) stop() }, handler).build()
            if (manager?.requestAudioFocus(requestFocus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                fail("Preview is unavailable while another app is using audio. Try again after the call or audio session.")
                return
            }
            focus = requestFocus
            val created = MediaPlayer()
            player = created
            created.setAudioAttributes(attributes)
            created.setVolume(.85f, .85f)
            created.isLooping = false
            created.setDataSource(file.absolutePath)
            created.setOnPreparedListener { ready ->
                if (request != generation || player !== ready) return@setOnPreparedListener
                runCatching { ready.start() }.onSuccess {
                    onState(TonePreviewState(tone.id))
                }.onFailure { fail("The sound preview could not start.") }
            }
            created.setOnCompletionListener { completed -> if (request == generation && player === completed) stop() }
            created.setOnErrorListener { failed, _, _ ->
                if (request == generation && player === failed) fail("The sound preview could not play.")
                true
            }
            val timeout = Runnable { if (request == generation) stop() }
            stopTimer = timeout
            handler.postDelayed(timeout, tone.durationMillis.toLong() + 5_000L)
            created.prepareAsync()
        } catch (_: Exception) {
            if (request == generation) fail("The sound preview is unavailable. Try again.")
        }
    }

    fun stop() {
        generation++
        stopTimer?.let(handler::removeCallbacks)
        stopTimer = null
        val active = player
        player = null
        runCatching { active?.release() }
        focus?.let { request -> runCatching { manager?.abandonAudioFocusRequest(request) } }
        focus = null
        onState(TonePreviewState())
    }

    private fun fail(message: String) {
        stop()
        onState(TonePreviewState(error = message))
    }
}
