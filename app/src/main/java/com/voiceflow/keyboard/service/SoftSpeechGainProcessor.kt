package com.voiceflow.keyboard.service

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure Kotlin real-time dynamic gain booster with noise-floor gating and soft limiter.
 * Amplifies soft/whispered speech (dheemi aawaz) safely without blowing up faint room hiss
 * or introducing harsh digital clipping.
 */
class SoftSpeechGainProcessor(
    private val targetRms: Double = 0.16,
    private val maxGain: Double = 8.0,
    private val noiseGateRms: Double = 0.0025,
    private val speechFullRms: Double = 0.012,
    private val attackAlpha: Double = 0.45,
    private val releaseAlpha: Double = 0.08,
    private val limiterThreshold: Double = 0.78
) {
    private var currentGain: Double = 1.0

    fun reset() {
        currentGain = 1.0
    }

    /**
     * Processes a PCM 16-bit mono frame in place and returns normalized peak amplitude [0f, 1f].
     */
    fun processInPlace(samples: ShortArray, count: Int = samples.size): Float {
        if (count <= 0) return 0f
        val safeCount = min(count, samples.size)

        var sumSquares = 0.0
        for (i in 0 until safeCount) {
            val normalized = samples[i] / 32768.0
            sumSquares += normalized * normalized
        }
        val rms = sqrt(sumSquares / safeCount)

        val desiredGain = computeTargetGain(rms)
        val alpha = if (desiredGain < currentGain) attackAlpha else releaseAlpha
        currentGain += (desiredGain - currentGain) * alpha
        currentGain = currentGain.coerceIn(1.0, maxGain)

        var outputPeak = 0.0
        for (i in 0 until safeCount) {
            val boosted = (samples[i] / 32768.0) * currentGain
            val limited = softLimit(boosted)
            outputPeak = max(outputPeak, abs(limited))
            val quantized = (limited * 32767.0).toInt().coerceIn(-32767, 32767)
            samples[i] = quantized.toShort()
        }

        return (outputPeak * 1.4).toFloat().coerceIn(0f, 1f)
    }

    internal fun computeTargetGain(rms: Double): Double {
        if (rms <= 0.0) return 1.0
        if (rms < noiseGateRms) {
            // Very faint silence/room hiss: keep gain near unity to avoid hiss pumping.
            return 1.0
        }
        val idealGain = (targetRms / rms).coerceIn(1.0, maxGain)
        if (rms < speechFullRms) {
            // Smooth ramp across low-energy transition zone so whispers enter cleanly without clicks.
            val t = ((rms - noiseGateRms) / (speechFullRms - noiseGateRms)).coerceIn(0.0, 1.0)
            return 1.0 + (idealGain - 1.0) * t
        }
        return idealGain
    }

    /**
     * Smooth soft-knee saturation curve: linear below [limiterThreshold], asymptotically
     * compressed into [-0.99, 0.99] above it to eliminate harsh digital clipping.
     */
    internal fun softLimit(sample: Double): Double {
        val magnitude = abs(sample)
        if (magnitude <= limiterThreshold) return sample
        val sign = if (sample >= 0.0) 1.0 else -1.0
        val excess = magnitude - limiterThreshold
        val headroom = 1.0 - limiterThreshold
        val compressed = limiterThreshold + headroom * (excess / (excess + headroom))
        return sign * compressed.coerceAtMost(0.995)
    }

    fun getCurrentGain(): Double = currentGain
}
