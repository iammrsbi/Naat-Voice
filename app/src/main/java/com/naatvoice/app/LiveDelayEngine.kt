package com.naatvoice.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.media.audiofx.AutomaticGainControl
import kotlin.math.max

/** Real-time mono delay engine. Parameters update without restarting audio. */
class LiveDelayEngine {
    @Volatile private var delayMs = 380
    @Volatile private var feedback = 0.32f
    @Volatile private var wet = 0.35f
    @Volatile private var running = false
    private var record: AudioRecord? = null
    private var track: AudioTrack? = null
    private var worker: Thread? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var agc: AutomaticGainControl? = null

    @Synchronized fun update(timeMs: Int, fb: Float, level: Float) {
        delayMs = timeMs.coerceIn(1, 1600)
        feedback = fb.coerceIn(0f, 0.85f)
        wet = level.coerceIn(0f, 1f)
    }

    @Synchronized fun start(timeMs: Int, fb: Float, level: Float): Boolean {
        if (running) return true
        update(timeMs, fb, level)
        val rate = 44100
        val inMin = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val outMin = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (inMin <= 0 || outMin <= 0) return false
        try {
            val input = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(inMin * 2, 4096))
            if (input.state != AudioRecord.STATE_INITIALIZED) { input.release(); return false }
            val output = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(max(outMin * 2, 4096)).setTransferMode(AudioTrack.MODE_STREAM).build()
            if (output.state != AudioTrack.STATE_INITIALIZED) { input.release(); output.release(); return false }
            record = input; track = output
            if (AcousticEchoCanceler.isAvailable()) aec = AcousticEchoCanceler.create(input.audioSessionId)
            if (NoiseSuppressor.isAvailable()) ns = NoiseSuppressor.create(input.audioSessionId)
            if (AutomaticGainControl.isAvailable()) agc = AutomaticGainControl.create(input.audioSessionId)
            aec?.enabled = true; ns?.enabled = true; agc?.enabled = false
            val ring = FloatArray(rate * 4)
            var write = 0
            val ins = ShortArray(512)
            val outs = ShortArray(512)
            running = true
            input.startRecording(); output.play()
            worker = Thread({
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
                while (running) {
                    val count = input.read(ins, 0, ins.size, AudioRecord.READ_BLOCKING)
                    if (count <= 0) continue
                    for (i in 0 until count) {
                        val dry = ins[i] / 32768f
                        val samples = (delayMs * rate / 1000).coerceIn(1, ring.size - 1)
                        val delayed = ring[(write - samples + ring.size) % ring.size]
                        ring[write] = (dry + delayed * feedback).coerceIn(-0.92f, 0.92f)
                        val mixed = (dry * (1f - wet * 0.55f) + delayed * wet * 0.85f).coerceIn(-0.95f, 0.95f)
                        outs[i] = (mixed * 32767f).toInt().toShort()
                        write = (write + 1) % ring.size
                    }
                    var sent = 0
                    while (sent < count && running) {
                        val n = output.write(outs, sent, count - sent, AudioTrack.WRITE_BLOCKING)
                        if (n <= 0) break
                        sent += n
                    }
                }
            }, "NaatVoice-Audio")
            worker?.start()
            return true
        } catch (_: Throwable) { stop(); return false }
    }

    @Synchronized fun stop() {
        running = false
        try { record?.stop() } catch (_: Throwable) {}
        try { worker?.join(500) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        try { track?.pause(); track?.flush(); track?.stop() } catch (_: Throwable) {}
        try { record?.release(); track?.release() } catch (_: Throwable) {}
        try { aec?.release(); ns?.release(); agc?.release() } catch (_: Throwable) {}
        record = null; track = null; worker = null; aec = null; ns = null; agc = null
    }
}
