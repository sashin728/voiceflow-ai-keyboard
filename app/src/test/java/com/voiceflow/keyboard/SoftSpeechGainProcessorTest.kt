package com.voiceflow.keyboard

import com.voiceflow.keyboard.service.SoftSpeechGainProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class SoftSpeechGainProcessorTest {

    @Test
    fun softWhisperedSpeechIsBoostedCleanlyWithoutClipping() {
        val processor = SoftSpeechGainProcessor()
        val frameSize = 320
        val inputAmp = 1000.0 // ~0.030 full-scale (very quiet whisper)
        val inputRms = rmsOf(generateSine(frameSize, inputAmp))

        var lastPeak = 0f
        var outputRms = 0.0
        // Run several consecutive frames so release envelope settles smoothly.
        repeat(40) {
            val frame = generateSine(frameSize, inputAmp)
            lastPeak = processor.processInPlace(frame)
            outputRms = rmsOf(frame)
        }

        assertTrue("Expected significant boost on whispered audio ($outputRms vs $inputRms)", outputRms > inputRms * 3.0)
        assertTrue("Expected peak within valid range", lastPeak in 0.1f..1.0f)
        assertTrue("Gain must stay capped at maxGain", processor.getCurrentGain() <= 8.0)
    }

    @Test
    fun loudAudioNearFullScaleNeverOverflowsOrWraps() {
        val processor = SoftSpeechGainProcessor()
        val frame = generateSine(320, 32500.0)
        processor.processInPlace(frame)

        val maxSample = frame.maxOf { abs(it.toInt()) }
        assertTrue("Soft limiter must keep samples <= 32767, got $maxSample", maxSample <= 32767)
        assertTrue("Loud frame must not drop to silence", maxSample > 20000)
    }

    @Test
    fun veryLowNoiseFloorIsNotAmplifiedIntoHiss() {
        val processor = SoftSpeechGainProcessor()
        val faintHissAmp = 40.0 // ~0.0012 full-scale (< noiseGateRms)
        repeat(30) {
            val frame = generateSine(320, faintHissAmp)
            processor.processInPlace(frame)
        }
        assertEquals(1.0, processor.getCurrentGain(), 0.05)
    }

    @Test
    fun silenceRemainsExactZero() {
        val processor = SoftSpeechGainProcessor()
        val frame = ShortArray(320) { 0 }
        val peak = processor.processInPlace(frame)
        assertEquals(0f, peak, 0.0001f)
        assertTrue(frame.all { it == 0.toShort() })
    }

    @Test
    fun loudSpikeAfterWhisperDropsGainQuicklyWithoutOverflow() {
        val processor = SoftSpeechGainProcessor()
        repeat(30) {
            processor.processInPlace(generateSine(320, 900.0))
        }
        val boostedGain = processor.getCurrentGain()
        assertTrue("Gain should ramp up during whisper", boostedGain > 3.0)

        val loudFrame = generateSine(320, 26000.0)
        processor.processInPlace(loudFrame)
        assertTrue("Gain should duck rapidly on sudden loud sound", processor.getCurrentGain() < boostedGain)
        assertTrue(loudFrame.maxOf { abs(it.toInt()) } <= 32767)
    }

    private fun generateSine(samples: Int, amplitude: Double): ShortArray {
        return ShortArray(samples) { i ->
            (sin(2.0 * Math.PI * 440.0 * i / 16000.0) * amplitude).toInt().toShort()
        }
    }

    private fun rmsOf(samples: ShortArray): Double {
        var sumSq = 0.0
        for (s in samples) {
            val n = s / 32768.0
            sumSq += n * n
        }
        return sqrt(sumSq / samples.size)
    }
}
