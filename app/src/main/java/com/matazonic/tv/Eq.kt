package com.matazonic.tv

import kotlin.math.ln

/** Equaliser presets as gain curves (dB at a few frequencies), fitted to whatever bands the device has. */
object EqPresets {
    private val points = listOf(60, 230, 910, 3600, 14000)
    private val presets = linkedMapOf(
        "Off" to null,
        "Bass boost" to listOf(6, 4, 0, 0, 0),
        "Treble boost" to listOf(0, 0, 0, 3, 6),
        "Rock" to listOf(5, 2, -2, 3, 5),
        "Pop" to listOf(-1, 2, 4, 2, -1),
        "Vocal" to listOf(-2, 0, 4, 3, 0),
        "Dance" to listOf(6, 3, 0, 2, 3),
        "Classical" to listOf(3, 1, -1, 1, 3),
        "Loudness" to listOf(5, 1, -1, 1, 4),
    )
    val names: List<String> get() = presets.keys.toList()

    /** Gain in dB for a frequency, or null when the equaliser should be off. */
    fun gain(name: String, hz: Int): Double? {
        val g = presets[name] ?: return null
        val x = ln(hz.coerceAtLeast(20).toDouble())
        val xs = points.map { ln(it.toDouble()) }
        if (x <= xs.first()) return g.first().toDouble()
        if (x >= xs.last()) return g.last().toDouble()
        val i = xs.indexOfLast { it <= x }
        val t = (x - xs[i]) / (xs[i + 1] - xs[i])
        return g[i] + (g[i + 1] - g[i]) * t
    }
}
