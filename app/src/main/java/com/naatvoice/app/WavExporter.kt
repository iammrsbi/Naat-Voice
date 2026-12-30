package com.naatvoice.app

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.math.roundToInt

object WavExporter {
    private val worker = Executors.newSingleThreadExecutor()

    fun export(context: Context, uri: Uri, params: AudioParameters, previewOnly: Boolean = false, callback: (String) -> Unit) {
        worker.execute {
            var extractor: MediaExtractor? = null
            var decoder: MediaCodec? = null
            var resultMessage = "WAV export failed"
            var output: BufferedOutputStream? = null
            var keepTemp = false
            val temp = File(context.cacheDir, if (previewOnly) "naat_preview_${System.currentTimeMillis()}.wav" else "naat_export_${System.currentTimeMillis()}.wav")
            try {
                extractor = MediaExtractor()
                extractor.setDataSource(context, uri, null)
                var audioTrack = -1
                var format: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val f = extractor.getTrackFormat(i)
                    val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                    if (mime.startsWith("audio/")) { audioTrack = i; format = f; break }
                }
                require(audioTrack >= 0 && format != null) { "No audio track found" }
                val selectedFormat = format ?: error("No audio format")
                extractor.selectTrack(audioTrack)
                val mime = selectedFormat.getString(MediaFormat.KEY_MIME)!!
                decoder = MediaCodec.createDecoderByType(mime)
                decoder.configure(selectedFormat, null, null, 0)
                decoder.start()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                var sampleRate = selectedFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var channels = selectedFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                var pcmEncoding = AudioFormatEncoding.PCM_16
                var dsp: DspProcessor? = null
                val processed = FloatArray(2)
                output = BufferedOutputStream(FileOutputStream(temp))
                output.write(ByteArray(44))
                var dataBytes = 0L
                while (!outputDone) {
                    if (!inputDone) {
                        val inIndex = decoder.dequeueInputBuffer(10000)
                        if (inIndex >= 0) {
                            val inBuffer = decoder.getInputBuffer(inIndex)!!
                            inBuffer.clear()
                            val size = extractor.readSampleData(inBuffer, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    when (val outIndex = decoder.dequeueOutputBuffer(info, 10000)) {
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFormat = decoder.outputFormat
                            sampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            pcmEncoding = try { when (outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)) { 3 -> AudioFormatEncoding.PCM_8; 4 -> AudioFormatEncoding.FLOAT; else -> AudioFormatEncoding.PCM_16 } } catch (_: Throwable) { AudioFormatEncoding.PCM_16 }
                            dsp = DspProcessor(sampleRate)
                        }
                        MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                        else -> if (outIndex >= 0) {
                            val buffer = decoder.getOutputBuffer(outIndex)
                            if (buffer != null && info.size > 0) {
                                val data = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                                data.position(info.offset)
                                data.limit(info.offset + info.size)
                                val processor = dsp ?: DspProcessor(sampleRate).also { dsp = it }
                                val bytesPerSample = when (pcmEncoding) { AudioFormatEncoding.PCM_8 -> 1; AudioFormatEncoding.FLOAT -> 4; AudioFormatEncoding.PCM_16 -> 2 }
                                val frameBytes = channels * bytesPerSample
                                val frames = info.size / frameBytes
                                val bytes = ByteArray(frames * 4)
                                var outPos = 0
                                repeat(frames) {
                                    var mono = 0f
                                    repeat(channels) {
                                        mono += when (pcmEncoding) {
                                            AudioFormatEncoding.PCM_8 -> ((data.get().toInt() and 0xff) - 128) / 128f
                                            AudioFormatEncoding.FLOAT -> data.getFloat()
                                            AudioFormatEncoding.PCM_16 -> data.getShort() / 32768f
                                        }
                                    }
                                    mono /= channels.coerceAtLeast(1)
                                    processor.process(mono, params, processed)
                                    val l = (processed[0].coerceIn(-.98f, .98f) * 32767f).roundToInt().toShort()
                                    val r = (processed[1].coerceIn(-.98f, .98f) * 32767f).roundToInt().toShort()
                                    bytes[outPos++] = l.toByte(); bytes[outPos++] = (l.toInt() shr 8).toByte()
                                    bytes[outPos++] = r.toByte(); bytes[outPos++] = (r.toInt() shr 8).toByte()
                                }
                                output.write(bytes)
                                dataBytes += bytes.size
                            }
                            outputDone = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            decoder.releaseOutputBuffer(outIndex, false)
                        }
                    }
                }
                // Render the remaining delay/reverb tail after decoder EOS instead of truncating it.
                val delayTailMs = if (params.echoMix > 0f) when (params.mode) {
                    DelayMode.MS50 -> 50
                    DelayMode.MS200 -> 200
                    DelayMode.MS800 -> 800
                    DelayMode.MS3200 -> 3200
                    else -> params.delayMs.coerceIn(1, 3200)
                } else 0
                val reverbTailMs = if (params.reverbMix > 0f) (params.reverbDecay.coerceIn(.5f, 8f) * 3000f).toInt() else 0
                val tailFrames = (sampleRate.toLong() * maxOf(delayTailMs, reverbTailMs).coerceAtMost(12000) / 1000L).toInt()
                val tailProcessor = dsp ?: DspProcessor(sampleRate)
                var remainingTail = tailFrames
                while (remainingTail > 0) {
                    val chunkFrames = minOf(remainingTail, 1024)
                    val tailBytes = ByteArray(chunkFrames * 4)
                    var tailPos = 0
                    repeat(chunkFrames) {
                        tailProcessor.process(0f, params, processed)
                        val l = (processed[0].coerceIn(-.98f, .98f) * 32767f).roundToInt().toShort()
                        val r = (processed[1].coerceIn(-.98f, .98f) * 32767f).roundToInt().toShort()
                        tailBytes[tailPos++] = l.toByte(); tailBytes[tailPos++] = (l.toInt() shr 8).toByte()
                        tailBytes[tailPos++] = r.toByte(); tailBytes[tailPos++] = (r.toInt() shr 8).toByte()
                    }
                    output.write(tailBytes)
                    dataBytes += tailBytes.size
                    remainingTail -= chunkFrames
                }
                output.flush()
                output.close()
                output = null
                writeHeader(temp, dataBytes, sampleRate, 2)
                if (previewOnly) {
                    keepTemp = true
                    resultMessage = "PREVIEW_FILE:" + temp.absolutePath
                } else {
                val displayName = "NaatVoice-" + System.currentTimeMillis() + ".wav"
                if (Build.VERSION.SDK_INT >= 29) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                        put(MediaStore.Downloads.MIME_TYPE, "audio/wav")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val destination = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: error("Could not create WAV in Downloads")
                    context.contentResolver.openOutputStream(destination)?.use { sink -> temp.inputStream().use { it.copyTo(sink) } }
                        ?: error("Could not write WAV file")
                    resultMessage = "Export complete: Downloads/$displayName"
                } else {
                    val directory = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir
                    val destination = File(directory, displayName)
                    temp.copyTo(destination, overwrite = true)
                    resultMessage = "Export complete: " + destination.absolutePath
                }
                }
            } catch (t: Throwable) {
                resultMessage = "WAV export failed: " + (t.message ?: t.javaClass.simpleName)
            } finally {
                try { output?.close() } catch (_: Throwable) {}
                if (!keepTemp) temp.delete()
                try { decoder?.stop() } catch (_: Throwable) {}
                try { decoder?.release() } catch (_: Throwable) {}
                try { extractor?.release() } catch (_: Throwable) {}
            }
            Handler(Looper.getMainLooper()).post { callback(resultMessage) }
        }
    }

    private fun writeHeader(file: File, dataSize: Long, sampleRate: Int, channels: Int) {
        val byteRate = sampleRate * channels * 2
        val blockAlign = channels * 2
        RandomAccessFile(file, "rw").use { out ->
            out.seek(0)
            out.writeBytes("RIFF")
            out.writeIntLE((36 + dataSize).toInt())
            out.writeBytes("WAVE")
            out.writeBytes("fmt ")
            out.writeIntLE(16)
            out.writeShortLE(1)
            out.writeShortLE(channels)
            out.writeIntLE(sampleRate)
            out.writeIntLE(byteRate)
            out.writeShortLE(blockAlign)
            out.writeShortLE(16)
            out.writeBytes("data")
            out.writeIntLE(dataSize.toInt())
        }
    }

    private fun RandomAccessFile.writeIntLE(v: Int) {
        write(v and 255); write((v shr 8) and 255); write((v shr 16) and 255); write((v shr 24) and 255)
    }
    private fun RandomAccessFile.writeShortLE(v: Int) { write(v and 255); write((v shr 8) and 255) }
    private enum class AudioFormatEncoding { PCM_8, PCM_16, FLOAT }
}
