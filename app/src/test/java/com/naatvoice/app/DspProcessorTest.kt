package com.naatvoice.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DspProcessorTest {
    private fun process(processor: DspProcessor, input: Float, params: AudioParameters): Pair<Float, Float> {
        val output = FloatArray(2)
        processor.process(input, params, output)
        return output[0] to output[1]
    }

    @Test
    fun pingPongDelayAlternatesEchoBetweenLeftAndRightChannels() {
        val processor = DspProcessor(8_000)
        val params = AudioParameters(
            delayMs = 50,
            feedback = 0.35f,
            echoMix = 1f,
            reverbMix = 0f,
            compressor = false,
            noiseGate = false,
            pingPong = true,
            masterGain = 1f
        )

        var firstLeftEcho = 0f
        var firstRightEcho = 0f
        var secondLeftEcho = 0f
        var secondRightEcho = 0f

        for (sample in 0..800) {
            val input = if (sample == 0) 1f else 0f
            val output = process(processor, input, params)
            if (sample == 400) {
                firstLeftEcho = output.first
                firstRightEcho = output.second
            }
            if (sample == 800) {
                secondLeftEcho = output.first
                secondRightEcho = output.second
            }
        }

        assertEquals(1f, firstLeftEcho, 0.001f)
        assertEquals(0f, firstRightEcho, 0.001f)
        assertEquals(0f, secondLeftEcho, 0.001f)
        assertEquals(0.35f, secondRightEcho, 0.001f)
    }

    @Test
    fun bypassReturnsDrySignalOnBothChannels() {
        val processor = DspProcessor(8_000)
        val output = process(processor, 0.25f, AudioParameters(bypass = true, masterGain = 1f))

        assertEquals(0.25f, output.first, 0.001f)
        assertEquals(0.25f, output.second, 0.001f)
    }

    @Test
    fun holdRepeatsPreviouslyCapturedDelayBuffer() {
        val processor = DspProcessor(8_000)
        val normal = AudioParameters(
            delayMs = 50, feedback = 0f, echoMix = 1f,
            reverbMix = 0f, compressor = false, noiseGate = false,
            masterGain = 1f
        )
        for (sample in 0 until 400) {
            process(processor, if (sample == 0) 1f else 0f, normal)
        }

        val hold = normal.copy(mode = DelayMode.HOLD)
        val firstHeld = process(processor, 0f, hold)
        repeat(399) { process(processor, 0f, hold) }
        val repeatedHeld = process(processor, 0f, hold)

        assertEquals(1f, firstHeld.first, 0.001f)
        assertEquals(1f, repeatedHeld.first, 0.001f)
    }

    @Test
    fun reverbProducesDelayedStereoTail() {
        val processor = DspProcessor(8_000)
        val params = AudioParameters(
            delayMs = 50, echoMix = 0f, reverbMix = 1f,
            reverbSize = 0.75f, reverbDecay = 2.8f,
            compressor = false, noiseGate = false, masterGain = 1f
        )

        var tail = 0f
        repeat(1_321) { sample ->
            val output = process(processor, if (sample == 0) 1f else 0f, params)
            if (sample == 1_320) tail = kotlin.math.abs(output.first) + kotlin.math.abs(output.second)
        }

        org.junit.Assert.assertTrue("Reverb tail should be audible", tail > 0.01f)
    }

    @Test
    fun noiseReductionAttenuatesLowLevelNoiseInProcessedFiles() {
        fun output(noiseReduction: Boolean): Float {
            val processor = DspProcessor(8_000)
            val params = AudioParameters(
                delayMs = 50, echoMix = 0f, reverbMix = 0f,
                compressor = false, noiseGate = false,
                noiseReduction = noiseReduction, masterGain = 1f
            )
            return process(processor, 0.006f, params).first
        }

        assertTrue(
            "Noise reduction should attenuate low-level background noise",
            kotlin.math.abs(output(true)) < kotlin.math.abs(output(false)) * 0.5f
        )
    }

    @Test
    fun nonFiniteInputDoesNotPoisonDspState() {
        val processor = DspProcessor(8_000)
        val params = AudioParameters(noiseReduction = true, masterGain = 1f)
        val output = process(processor, Float.NaN, params)
        assertTrue(output.first.isFinite())
        assertTrue(output.second.isFinite())
        val next = process(processor, 0.1f, params)
        assertTrue(next.first.isFinite())
        assertTrue(next.second.isFinite())
    }

    @Test
    fun eqGainChangesSteadyToneLevel() {
        fun rms(gain: Float): Float {
            val processor = DspProcessor(8_000)
            val params = AudioParameters(
                echoMix = 0f, reverbMix = 0f, compressor = false,
                noiseGate = false, eq = listOf(0f, 0f, gain, 0f, 0f),
                masterGain = 1f
            )
            var sum = 0.0
            var count = 0
            repeat(4_000) { sample ->
                val input = kotlin.math.sin(2.0 * Math.PI * 1_000.0 * sample / 8_000.0).toFloat() * 0.2f
                val output = process(processor, input, params).first
                if (sample >= 2_000) {
                    sum += output * output
                    count++
                }
            }
            return kotlin.math.sqrt(sum / count).toFloat()
        }

        assertTrue("Positive EQ gain should raise the test tone", rms(6f) > rms(0f) * 1.2f)
    }

}
