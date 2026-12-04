package com.silentcall.p0.audio

/**
 * Lightweight energy-based voice activity detector.
 * Noise floor is estimated from the lower 20th percentile of a rolling window.
 */
class VadDetector {
    private val window = ArrayDeque<Float>()
    private val windowSize = 60

    @Synchronized
    fun reset() {
        window.clear()
    }

    @Synchronized
    fun addSample(db: Float) {
        window.addLast(db)
        while (window.size > windowSize) {
            window.removeFirst()
        }
    }

    @Synchronized
    fun noiseFloorDb(): Float {
        if (window.isEmpty()) return -60f
        val sorted = window.sorted()
        val index = (sorted.size * 0.2f).toInt().coerceIn(0, sorted.lastIndex)
        return sorted[index]
    }

    fun thresholdDb(): Float = maxOf(noiseFloorDb() + 8f, -52f)

    fun isVoice(db: Float): Boolean = db > thresholdDb()
}
