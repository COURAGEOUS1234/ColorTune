package com.gabrielmutseriwa.colortune

import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.RgbMatrix

/** Applies ColorParams to a live View (photo ImageView or video TextureView container). */
class LiveColorEffect(context: Context) {
    private val shaderSrc: String? = try {
        context.resources.openRawResource(R.raw.color_shader).bufferedReader().use { it.readText() }
    } catch (e: Exception) { null }

    /** True when gamma and vibrance are applied live (Android 13+ AGSL). */
    val fullPipeline: Boolean = Build.VERSION.SDK_INT >= 33 && shaderSrc != null

    /** Compiled once; uniforms are updated per change (typed Any to keep API<33 class loading safe). */
    private var cachedShader: Any? = null

    fun apply(view: View, p: ColorParams, bypass: Boolean) {
        if (bypass || p.isIdentity) {
            if (Build.VERSION.SDK_INT >= 31) view.setRenderEffect(null)
            view.setLayerType(View.LAYER_TYPE_NONE, null)
            return
        }
        if (fullPipeline && Build.VERSION.SDK_INT >= 33) {
            try {
                view.setLayerType(View.LAYER_TYPE_NONE, null)
                view.setRenderEffect(agslEffect(p))
                return
            } catch (e: Exception) {
                Log.w("ColorTune", "AGSL failed, falling back to ColorMatrix", e)
            }
        }
        // Fallback: linear part only (no gamma / vibrance).
        if (Build.VERSION.SDK_INT >= 31) view.setRenderEffect(null)
        view.setLayerType(View.LAYER_TYPE_HARDWARE, Paint().apply { colorFilter = ColorMatrixColorFilter(colorMatrix(p)) })
    }

    @androidx.annotation.RequiresApi(33)
    private fun agslEffect(p: ColorParams): RenderEffect {
        val a = p.affine()
        val shader = (cachedShader as? RuntimeShader) ?: RuntimeShader(shaderSrc!!).also { cachedShader = it }
        shader.setFloatUniform("row0", a[0], a[1], a[2], a[3])
        shader.setFloatUniform("row1", a[4], a[5], a[6], a[7])
        shader.setFloatUniform("row2", a[8], a[9], a[10], a[11])
        shader.setFloatUniform("vibrance", p.vibrance)
        shader.setFloatUniform("invGamma", 1f / p.gamma)
        return RenderEffect.createRuntimeShaderEffect(shader, "content")
    }

    companion object {
        fun colorMatrix(p: ColorParams): ColorMatrix {
            val a = p.affine()
            return ColorMatrix(floatArrayOf(
                a[0], a[1], a[2], 0f, a[3] * 255f,
                a[4], a[5], a[6], 0f, a[7] * 255f,
                a[8], a[9], a[10], 0f, a[11] * 255f,
                0f, 0f, 0f, 1f, 0f,
            ))
        }
    }
}

/** Media3 effect for video export: the linear part of the pipeline as a 4x4 column-major matrix. */
@OptIn(UnstableApi::class)
class VideoColorMatrix(p: ColorParams) : RgbMatrix {
    private val m: FloatArray = p.affine().let { a ->
        floatArrayOf(
            a[0], a[4], a[8], 0f,
            a[1], a[5], a[9], 0f,
            a[2], a[6], a[10], 0f,
            a[3], a[7], a[11], 1f,
        )
    }

    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray = m
}
