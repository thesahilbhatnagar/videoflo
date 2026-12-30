package com.abstractforge

import java.security.MessageDigest
import java.util.Random

val MODES = listOf("Auto", "Fluid Flow", "Raymarched SDF", "Particle Swarm", "Kaleidoscope Fractal")

class Params(val mode: Int, val palette: FloatArray, val freq: Float, val flow: Float,
             val speed: Float, val beat: Float, val sym: Float, val offset: Float,
             val grain: Float, val vignette: Float, val intensity: Float)

/** Plug-in slot for a future on-device video model (ONNX, ExecuTorch, MediaPipe). */
interface FrameGenerator {
    val name: String
    fun isAvailable(): Boolean
    /** Returns width*height ARGB pixels. Not called by the built-in shader engine. */
    fun frame(prompt: String, seed: Long, timeSec: Float, width: Int, height: Int): IntArray
}

object PromptParser {
    // Cosine palette phases for R, G, B
    private val themes = mapOf(
        "fire|lava|sun|warm" to floatArrayOf(0f, .12f, .22f),
        "ocean|water|ice|rain|cold" to floatArrayOf(.55f, .42f, .3f),
        "forest|nature|leaf|green" to floatArrayOf(.35f, .05f, .5f),
        "neon|cyber|electric|city" to floatArrayOf(.8f, .2f, .5f),
        "space|galaxy|night|dream" to floatArrayOf(.7f, .6f, .35f))

    fun parse(prompt: String, seed: Long, style: Int, intensity: Float): Params {
        val text = prompt.trim().lowercase(java.util.Locale.US)
        val hash = MessageDigest.getInstance("SHA-256").digest("$text|$seed".toByteArray())
        val r = Random(hash.take(8).fold(0L) { a, b -> (a shl 8) or (b.toLong() and 255) })
        fun range(a: Float, b: Float) = a + r.nextFloat() * (b - a)
        val words = text.split(Regex("[^a-z]+")).toSet()
        fun has(keys: String) = keys.split("|").any { it in words }
        val phase = themes.entries.firstOrNull { has(it.key) }?.value
            ?: FloatArray(3) { r.nextFloat() }
        val palette = floatArrayOf(
            .5f, .5f, .5f,  .5f, .5f, .5f,
            range(.7f, 1.3f), range(.7f, 1.3f), range(.7f, 1.3f),
            phase[0], phase[1], phase[2])
        val auto = when {
            has("fluid|flow|water|ocean|smoke") -> 1
            has("crystal|geometry|sphere|cube|tunnel") -> 2
            has("particle|particles|stars|swarm|galaxy") -> 3
            has("fractal|kaleidoscope|mandala") -> 4
            else -> 1 + r.nextInt(4)
        }
        val pace = if (has("calm|slow|gentle")) .5f else if (has("fast|storm|energetic")) 1.7f else 1f
        return Params(if (style == 0) auto else style, palette, range(1.5f, 4.5f), range(.5f, 2f),
            range(.6f, 1.2f) * pace, range(.5f, 2f) * pace, (3 + r.nextInt(8)).toFloat(),
            range(0f, 50f), range(.01f, .04f), range(.2f, .7f), intensity)
    }
}
