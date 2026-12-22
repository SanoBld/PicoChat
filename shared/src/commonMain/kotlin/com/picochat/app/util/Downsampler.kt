package com.picochat.app.util

/** Lowers the rate of a microphone (often 44.1 or 48 kHz) by averaging the samples. Keeps its place between two calls. */
class Downsampler(from: Double, to: Double) {
    private val step = from / to // input samples in one output sample
    private var sum = 0.0
    private var filled = 0.0

    init {
        require(step >= 1.0) { "only lowers the rate" }
    }

    fun process(input: FloatArray): FloatArray {
        val out = FloatArray((input.size / step).toInt() + 2)
        var n = 0
        for (v in input) {
            var left = 1.0 // part of this sample that is not used yet
            while (filled + left >= step - EPSILON) {
                val part = step - filled
                out[n++] = ((sum + v * part) / step).toFloat()
                left -= part
                sum = 0.0
                filled = 0.0
            }
            sum += v * left
            filled += left
        }
        return out.copyOf(n)
    }

    private companion object {
        const val EPSILON = 1e-9
    }
}
