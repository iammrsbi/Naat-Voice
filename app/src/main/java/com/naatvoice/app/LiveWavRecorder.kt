package com.naatvoice.app

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.RandomAccessFile

/** Captures the already-processed stereo PCM stream from AudioEngine and writes a WAV file. */
internal class LiveWavRecorder {
    private var file: File? = null
    private var output: RandomAccessFile? = null
    @Volatile private var active = false

    @Synchronized fun start(cacheDir: File): Boolean {
        if (active) return true
        var stream: RandomAccessFile? = null
        return try {
            val target = File(cacheDir, "naat_voice_live_recording.wav")
            val opened = RandomAccessFile(target, "rw")
            stream = opened
            opened.setLength(0)
            opened.write(ByteArray(44))
            file = target
            output = opened
            active = true
            true
        } catch (_: Throwable) {
            try { stream?.close() } catch (_: Throwable) {}
            active = false
            output = null
            file?.delete()
            file = null
            false
        }
    }

    @Synchronized fun append(samples: ShortArray, count: Int) {
        if (!active || count <= 0) return
        try {
            val stream = output ?: return
            val bytes = ByteArray(count * 2)
            for (i in 0 until count) {
                val value = samples[i].toInt()
                bytes[i * 2] = (value and 0xff).toByte()
                bytes[i * 2 + 1] = ((value shr 8) and 0xff).toByte()
            }
            stream.write(bytes)
        } catch (_: Throwable) {
            active = false
            try { output?.close() } catch (_: Throwable) {}
            output = null
            file?.delete()
            file = null
        }
    }

    @Synchronized fun stop(context: Context): String {
        if (!active) return "Recording is not active"
        active = false
        val target = file ?: return "Recording file unavailable"
        return try {
            val stream = output ?: run { target.delete(); file = null; return "Recording stream unavailable" }
            val dataSize = (stream.length() - 44L).coerceAtLeast(0L)
            stream.seek(0)
            stream.writeBytes("RIFF"); writeIntLE(stream, 36L + dataSize)
            stream.writeBytes("WAVEfmt "); writeIntLE(stream, 16)
            writeShortLE(stream, 1); writeShortLE(stream, 2)
            writeIntLE(stream, 44100); writeIntLE(stream, 44100L * 4L)
            writeShortLE(stream, 4); writeShortLE(stream, 16)
            stream.writeBytes("data"); writeIntLE(stream, dataSize)
            stream.close()
            output = null
            val name = "Naat-Voice-" + System.currentTimeMillis() + ".wav"
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, "audio/wav")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("Could not create recording in Downloads")
                context.contentResolver.openOutputStream(uri)?.use { sink -> target.inputStream().use { it.copyTo(sink) } }
                    ?: error("Could not save recording")
                target.delete()
                "Recording saved: Downloads/$name"
            } else {
                val directory = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir
                val destination = File(directory, name)
                target.copyTo(destination, overwrite = true)
                "Recording saved: " + destination.absolutePath
            }
        } catch (t: Throwable) {
            try { output?.close() } catch (_: Throwable) {}
            output = null
            try { target.delete() } catch (_: Throwable) {}
            file = null
            "Recording save failed: " + (t.message ?: t.javaClass.simpleName)
        }
    }

    @Synchronized fun cancel() {
        active = false
        try { output?.close() } catch (_: Throwable) {}
        output = null
        try { file?.delete() } catch (_: Throwable) {}
        file = null
    }

    private fun writeIntLE(out: RandomAccessFile, value: Long) {
        repeat(4) { out.write(((value shr (8 * it)) and 0xff).toInt()) }
    }
    private fun writeIntLE(out: RandomAccessFile, value: Int) = writeIntLE(out, value.toLong())
    private fun writeShortLE(out: RandomAccessFile, value: Int) {
        out.write(value and 0xff); out.write((value shr 8) and 0xff)
    }
}
