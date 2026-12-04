package com.gabrielmutseriwa.colortune

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * All colour controls. Ranges: brightness/contrast/saturation/vibrance/temperature/tint in -1..1,
 * hue in degrees -180..180, gains 0..2, gamma 0.4..2.5 (1 = unchanged).
 *
 * Pipeline (in display/sRGB-encoded values, 0..1), identical on GPU (color_shader.agsl) and CPU (export):
 *   gains·temperature·tint → brightness → contrast → saturation → hue   (one affine matrix)
 *   → clamp → vibrance → gamma
 */
data class ColorParams(
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val gamma: Float = 1f,
    val saturation: Float = 0f,
    val vibrance: Float = 0f,
    val hue: Float = 0f,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val red: Float = 1f,
    val green: Float = 1f,
    val blue: Float = 1f,
) {
    val isIdentity: Boolean get() = this == ColorParams()

    /** Row-major 3x4: [m00 m01 m02 o0, m10 m11 m12 o1, m20 m21 m22 o2], offsets in 0..1 units. */
    fun affine(): FloatArray {
        var m = identity()
        fun apply(a: DoubleArray, b: DoubleArray = DoubleArray(3)) { m = compose(a, b, m) }

        val gr = red * (1 + 0.2 * temperature)
        val gg = green * (1 - 0.15 * tint)
        val gb = blue * (1 - 0.2 * temperature)
        apply(diag(gr, gg, gb))
        apply(diag(1.0, 1.0, 1.0), DoubleArray(3) { 0.3 * brightness })
        val k = 1.0 + contrast
        apply(diag(k, k, k), DoubleArray(3) { 0.5 * (1 - k) })
        val s = 1.0 + saturation
        apply(DoubleArray(9) { i -> LUMA[i % 3] * (1 - s) + if (i / 3 == i % 3) s else 0.0 })
        val h = Math.toRadians(hue.toDouble())
        val c = cos(h); val sn = sin(h)
        val (lr, lg, lb) = Triple(LUMA[0], LUMA[1], LUMA[2])
        apply(doubleArrayOf(
            lr + c * (1 - lr) + sn * (-lr), lg + c * (-lg) + sn * (-lg), lb + c * (-lb) + sn * (1 - lb),
            lr + c * (-lr) + sn * 0.143, lg + c * (1 - lg) + sn * 0.140, lb + c * (-lb) + sn * (-0.283),
            lr + c * (-lr) + sn * (-(1 - lr)), lg + c * (-lg) + sn * lg, lb + c * (1 - lb) + sn * lb,
        ))
        return FloatArray(12) { m[it].toFloat() }
    }

    /** Applies the full pipeline to packed ARGB pixels in place (used for photo export). */
    fun applyTo(pixels: IntArray, a: FloatArray = affine()) {
        val vib = vibrance
        val invG = 1.0 / gamma
        val useGamma = gamma != 1f
        // Gamma LUT over 0..4095 input steps keeps export fast without visible banding.
        val lut = if (useGamma) IntArray(4096) { (255.0 * (it / 4095.0).pow(invG) + 0.5).toInt() } else null
        for (i in pixels.indices) {
            val p = pixels[i]
            val alpha = p ushr 24
            val r = ((p shr 16) and 0xFF) / 255f
            val g = ((p shr 8) and 0xFF) / 255f
            val b = (p and 0xFF) / 255f
            var nr = clamp(a[0] * r + a[1] * g + a[2] * b + a[3])
            var ng = clamp(a[4] * r + a[5] * g + a[6] * b + a[7])
            var nb = clamp(a[8] * r + a[9] * g + a[10] * b + a[11])
            if (vib != 0f) {
                val l = 0.2126f * nr + 0.7152f * ng + 0.0722f * nb
                val sat = max(nr, max(ng, nb)) - min(nr, min(ng, nb))
                val f = 1f + vib * (1f - sat)
                nr = clamp(l + (nr - l) * f); ng = clamp(l + (ng - l) * f); nb = clamp(l + (nb - l) * f)
            }
            val ir: Int; val ig: Int; val ib: Int
            if (lut != null) {
                ir = lut[(nr * 4095f + 0.5f).toInt()]; ig = lut[(ng * 4095f + 0.5f).toInt()]; ib = lut[(nb * 4095f + 0.5f).toInt()]
            } else {
                ir = (nr * 255f + 0.5f).toInt(); ig = (ng * 255f + 0.5f).toInt(); ib = (nb * 255f + 0.5f).toInt()
            }
            pixels[i] = (alpha shl 24) or (ir shl 16) or (ig shl 8) or ib
        }
    }

    fun encode(): String = listOf(brightness, contrast, gamma, saturation, vibrance, hue, temperature, tint, red, green, blue)
        .joinToString(",")

    companion object {
        val LUMA = doubleArrayOf(0.2126, 0.7152, 0.0722)

        fun decode(s: String): ColorParams? {
            val v = s.split(",").mapNotNull { it.toFloatOrNull() }
            if (v.size != 11) return null
            return ColorParams(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8], v[9], v[10])
        }

        private fun clamp(x: Float) = if (x < 0f) 0f else if (x > 1f) 1f else x
        private fun identity() = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0)
        private fun diag(a: Double, b: Double, c: Double) = doubleArrayOf(a, 0.0, 0.0, 0.0, b, 0.0, 0.0, 0.0, c)

        /** new = A·(M·x + o) + b, with A 3x3 row-major and M|o row-major 3x4. */
        private fun compose(a: DoubleArray, b: DoubleArray, m: DoubleArray): DoubleArray {
            val out = DoubleArray(12)
            for (r in 0 until 3) {
                for (c in 0 until 4) {
                    var sum = 0.0
                    for (k in 0 until 3) sum += a[r * 3 + k] * m[k * 4 + c]
                    out[r * 4 + c] = sum + if (c == 3) b[r] else 0.0
                }
            }
            return out
        }
    }
}

data class Preset(val name: String, val params: ColorParams, val custom: Boolean = false)

val BUILT_IN_PRESETS = listOf(
    Preset("Original", ColorParams()),
    Preset("Vivid", ColorParams(contrast = 0.12f, saturation = 0.25f, vibrance = 0.35f)),
    Preset("Cinema", ColorParams(contrast = 0.2f, gamma = 0.9f, saturation = -0.15f, temperature = 0.15f, tint = 0.1f)),
    Preset("Warm", ColorParams(temperature = 0.5f, vibrance = 0.1f)),
    Preset("Cool", ColorParams(temperature = -0.45f, contrast = 0.05f)),
    Preset("Bright", ColorParams(brightness = 0.08f, gamma = 1.3f, vibrance = 0.15f)),
    Preset("Mono", ColorParams(saturation = -1f, contrast = 0.15f)),
    Preset("Faded", ColorParams(contrast = -0.25f, brightness = 0.06f, saturation = -0.3f)),
)
