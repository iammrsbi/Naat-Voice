package com.naatvoice.app

import org.junit.Assert.assertEquals
import org.junit.Test

class DspProcessorTest {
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
            val output = processor.process(input, params)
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
        val output = processor.process(
            0.25f,
            AudioParameters(bypass = true, masterGain = 1f)
        )

        assertEquals(0.25f, output.first, 0.001f)
        assertEquals(0.25f, output.second, 0.001f)
    }
}
