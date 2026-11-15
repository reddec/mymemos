package net.reddec.mymemos.data

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import java.io.File

/**
 * One voice memo at a time, recorded straight into the attachment cache as AAC in an MP4
 * container — the format every Android and every browser plays.
 */
class VoiceRecorder(private val context: Context) {

    private var recorder: MediaRecorder? = null

    val active: Boolean get() = recorder != null

    fun start(target: File): Boolean {
        if (recorder != null) return false
        val created = newRecorder()
        return try {
            created.setAudioSource(MediaRecorder.AudioSource.MIC)
            created.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            created.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            created.setAudioChannels(1)
            created.setAudioSamplingRate(44_100)
            created.setAudioEncodingBitRate(96_000)
            created.setOutputFile(target.absolutePath)
            created.prepare()
            created.start()
            recorder = created
            true
        } catch (e: Exception) {
            Log.w("MyMemos", "could not start recording", e)
            runCatching { created.release() }
            target.delete()
            false
        }
    }

    /** Returns true when a file was written. */
    fun stop(): Boolean {
        val current = recorder ?: return false
        recorder = null
        return try {
            current.stop()
            current.release()
            true
        } catch (e: Exception) {
            // stop() throws when nothing was captured; the empty file must not be attached.
            Log.w("MyMemos", "recording ended badly", e)
            runCatching { current.release() }
            false
        }
    }

    fun cancel() {
        val current = recorder ?: return
        recorder = null
        runCatching { current.stop() }
        runCatching { current.release() }
    }

    @Suppress("DEPRECATION") // MediaRecorder(Context) only exists from API 31.
    private fun newRecorder(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
}
