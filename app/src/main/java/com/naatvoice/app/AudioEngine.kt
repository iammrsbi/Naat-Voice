package com.naatvoice.app

import android.media.*
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.media.audiofx.AutomaticGainControl
import kotlin.math.*

data class AudioParameters(
    val delayMs: Int = 380,
    val feedback: Float = .35f,
    val echoMix: Float = .40f,
    val mode: DelayMode = DelayMode.STANDARD,
    val reverbMix: Float = .30f,
    val reverbSize: Float = .75f,
    val reverbDecay: Float = 2.8f,
    val eq: List<Float> = listOf(0f, 0f, 0f, 0f, 0f),
    val compressor: Boolean = true,
    val noiseGate: Boolean = false,
    val masterGain: Float = .85f,
    val bypass: Boolean = false
)

enum class DelayMode { MS50, MS200, MS800, MS3200, MODULATE, ANALOG, HOLD, STANDARD }

class AudioEngine {
    @Volatile private var params = AudioParameters()
    @Volatile private var running = false
    private var input: AudioRecord? = null
    private var output: AudioTrack? = null
    private var thread: Thread? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var agc: AutomaticGainControl? = null
    @Volatile var lastError: String = "Ready"
        private set

    fun update(value: AudioParameters) { params = value }

    @Synchronized fun start(): Boolean {
        if (running) return true
        val rate = 44100
        val inMin = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val outMin = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        if (inMin <= 0 || outMin <= 0) { lastError = "Unsupported audio buffer"; return false }
        try {
            val recorder = AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
                .setBufferSizeInBytes(max(inMin * 2, 8192)).build()
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release(); lastError = "Microphone initialization failed"; return false
            }
            val player = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(max(outMin * 2, 16384)).setTransferMode(AudioTrack.MODE_STREAM).build()
            if (player.state != AudioTrack.STATE_INITIALIZED) {
                recorder.release(); player.release(); lastError = "Speaker output initialization failed"; return false
            }
            input = recorder; output = player
            if (AcousticEchoCanceler.isAvailable()) aec = AcousticEchoCanceler.create(recorder.audioSessionId)
            if (NoiseSuppressor.isAvailable()) ns = NoiseSuppressor.create(recorder.audioSessionId)
            if (AutomaticGainControl.isAvailable()) agc = AutomaticGainControl.create(recorder.audioSessionId)
            aec?.enabled = true; ns?.enabled = true; agc?.enabled = false
            running = true
            recorder.startRecording(); player.play()
            thread = Thread({ audioLoop(recorder, player, rate) }, "NaatVoice-DSP")
            thread?.priority = Thread.MAX_PRIORITY
            thread?.start()
            lastError = "Live audio running"
            return true
        } catch (t: Throwable) {
            lastError = t.message ?: "Audio start failed"
            stop()
            return false
        }
    }

    private fun audioLoop(rec: AudioRecord, track: AudioTrack, rate: Int) {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
        val dsp = DspProcessor(rate)
        val src = ShortArray(256)
        val dst = ShortArray(512)
        while (running) {
            val count = rec.read(src, 0, src.size, AudioRecord.READ_BLOCKING)
            if (count <= 0) continue
            for (i in 0 until count) {
                val p = params
                val mono = src[i] / 32768f
                val pair = dsp.process(mono, p)
                dst[i * 2] = (pair.first.coerceIn(-.98f, .98f) * 32767f).toInt().toShort()
                dst[i * 2 + 1] = (pair.second.coerceIn(-.98f, .98f) * 32767f).toInt().toShort()
            }
            var sent = 0
            val total = count * 2
            while (sent < total && running) {
                val n = track.write(dst, sent, total - sent, AudioTrack.WRITE_BLOCKING)
                if (n <= 0) break
                sent += n
            }
        }
    }

    @Synchronized fun stop() {
        running = false
        try { input?.stop() } catch (_: Throwable) {}
        try { thread?.join(700) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        try { output?.pause(); output?.flush(); output?.stop() } catch (_: Throwable) {}
        try { input?.release(); output?.release() } catch (_: Throwable) {}
        try { aec?.release(); ns?.release(); agc?.release() } catch (_: Throwable) {}
        input = null; output = null; thread = null; aec = null; ns = null; agc = null
    }
}

private class DspProcessor(private val rate: Int) {
    private val left = FloatArray(rate * 4)
    private val right = FloatArray(rate * 4)
    private val revL = FloatArray(rate / 5)
    private val revR = FloatArray(rate / 4)
    private var pos = 0
    private var revPosL = 0
    private var revPosR = 0
    private var holdActive = false
    private var heldSample = 0f
    private val filters = Array(5) { Biquad() }
    private val frequencies = floatArrayOf(80f, 250f, 1000f, 4000f, 10000f)
    private var previousEq = List(5) { 999f }
    private var envelope = 0f
    private var lfo = 0

    fun process(input: Float, p: AudioParameters): Pair<Float, Float> {
        var dry = input
        if (p.noiseGate) {
            val level = abs(dry)
            envelope = envelope * .995f + level * .005f
            if (envelope < .009f) dry = 0f
        }
        for (i in 0..4) {
            val gain = p.eq.getOrElse(i) { 0f }
            if (previousEq[i] != gain) {
                filters[i].setPeaking(rate.toFloat(), frequencies[i], 1.0f, gain)
                previousEq = previousEq.toMutableList().also { it[i] = gain }
            }
            dry = filters[i].process(dry)
        }
        if (p.compressor) {
            val a = abs(dry)
            val threshold = .42f
            if (a > threshold) dry = sign(dry) * (threshold + (a - threshold) * .42f)
        }
        val delay = when (p.mode) {
            DelayMode.MS50 -> 50
            DelayMode.MS200 -> 200
            DelayMode.MS800 -> 800
            DelayMode.MS3200 -> 3200
            else -> p.delayMs.coerceIn(1, 3200)
        }
        val wobble = if (p.mode == DelayMode.MODULATE) (sin(lfo * .012) * 12.0).toInt() else 0
        lfo++
        val samples = ((delay + wobble) * rate / 1000).coerceIn(1, left.size - 1)
        val read = (pos - samples + left.size) % left.size
        val dl = left[read]
        val dr = right[read]
        if (p.mode == DelayMode.HOLD) {
            if (!holdActive) { heldSample = (dl + dr) * .5f; holdActive = true }
            left[pos] = heldSample
            right[pos] = heldSample
        } else {
            holdActive = false
            val fb = p.feedback.coerceIn(0f, .88f)
            if (p.mode == DelayMode.STANDARD || p.mode == DelayMode.ANALOG) {
                left[pos] = dry + dl * fb
                right[pos] = dry + dr * fb
            } else {
                left[pos] = dry + dr * fb
                right[pos] = dry + dl * fb
            }
        }
        val delayedL = dl
        val delayedR = dr
        var wetL = if (p.mode == DelayMode.ANALOG) delayedL * .92f else delayedL
        var wetR = if (p.mode == DelayMode.ANALOG) delayedR * .92f else delayedR
        val revReadL = revL[revPosL]
        val revReadR = revR[revPosR]
        val decay = (.48f + p.reverbDecay / 10f).coerceIn(.48f, .82f)
        revL[revPosL] = (dry + revReadR * decay).coerceIn(-1f, 1f)
        revR[revPosR] = (dry + revReadL * decay).coerceIn(-1f, 1f)
        revPosL = (revPosL + 1) % revL.size
        revPosR = (revPosR + 1) % revR.size
        val reverb = p.reverbMix.coerceIn(0f, 1f) * p.reverbSize.coerceIn(0f, 1f)
        val echo = p.echoMix.coerceIn(0f, 1f)
        val master = p.masterGain.coerceIn(0f, 1.5f)
        var outL = (dry * (1f - echo * .45f) + wetL * echo + revReadL * reverb) * master
        var outR = (dry * (1f - echo * .45f) + wetR * echo + revReadR * reverb) * master
        if (p.bypass) { outL = input * master; outR = input * master }
        pos = (pos + 1) % left.size
        return Pair(outL, outR)
    }
}

private class Biquad {
    private var b0 = 1f; private var b1 = 0f; private var b2 = 0f
    private var a1 = 0f; private var a2 = 0f
    private var x1 = 0f; private var x2 = 0f; private var y1 = 0f; private var y2 = 0f
    fun setPeaking(sr: Float, freq: Float, q: Float, db: Float) {
        val a = 10.0.pow((db.coerceIn(-12f, 12f) / 40f).toDouble()).toFloat()
        val w = (2.0 * Math.PI * freq / sr).toFloat()
        val alpha = sin(w) / (2f * q)
        val c = cos(w)
        val a0 = 1f + alpha / a
        b0 = (1f + alpha * a) / a0
        b1 = (-2f * c) / a0
        b2 = (1f - alpha * a) / a0
        a1 = (-2f * c) / a0
        a2 = (1f - alpha / a) / a0
    }
    fun process(x: Float): Float {
        val y = b0*x + b1*x1 + b2*x2 - a1*y1 - a2*y2
        x2=x1; x1=x; y2=y1; y1=y
        return y
    }
}
