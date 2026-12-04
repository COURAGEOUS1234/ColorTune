package com.gabrielmutseriwa.colortune

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object MediaExport {

    private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    /** Decodes a preview-sized bitmap (longest side ≤ maxSide). */
    fun loadPreview(context: Context, uri: Uri, maxSide: Int = 2048): Bitmap {
        val src = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(src) { d, info, _ ->
            val w = info.size.width; val h = info.size.height
            val scale = maxSide.toFloat() / maxOf(w, h)
            if (scale < 1f) d.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
            d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
    }

    /** Full-resolution export through the exact same pipeline as the live preview. Runs on a worker thread. */
    fun exportPhoto(context: Context, uri: Uri, p: ColorParams): Uri {
        val src = ImageDecoder.createSource(context.contentResolver, uri)
        var bmp = ImageDecoder.decodeBitmap(src) { d, _, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.isMutableRequired = true
            d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
        if (bmp.config != Bitmap.Config.ARGB_8888) {
            bmp = bmp.copy(Bitmap.Config.ARGB_8888, true)
        }
        val w = bmp.width; val h = bmp.height
        val a = p.affine()
        val band = 64
        val buf = IntArray(w * band)
        var y = 0
        while (y < h) {
            val rows = minOf(band, h - y)
            bmp.getPixels(buf, 0, w, 0, y, w, rows)
            p.applyTo(buf, a)
            bmp.setPixels(buf, 0, w, 0, y, w, rows)
            y += rows
        }

        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "ColorTune_${stamp()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ColorTune")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val out = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create the output file")
        resolver.openOutputStream(out)!!.use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(out, values, null, null)
        bmp.recycle()
        return out
    }

    /**
     * Video export with Media3 Transformer. Must be called on the main thread.
     * Applies the linear part of the pipeline (everything except gamma and vibrance).
     */
    @OptIn(UnstableApi::class)
    fun exportVideo(context: Context, uri: Uri, p: ColorParams, onDone: (Uri?, String?) -> Unit): Transformer {
        val app = context.applicationContext
        val tmp = File(app.cacheDir, "export.mp4").also { it.delete() }
        val effects = Effects(emptyList<AudioProcessor>(), listOf<Effect>(VideoColorMatrix(p)))
        val item = EditedMediaItem.Builder(MediaItem.fromUri(uri)).setEffects(effects).build()
        val transformer = Transformer.Builder(app)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    Thread {
                        val result = runCatching { publishVideo(app, tmp) }
                        tmp.delete()
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            onDone(result.getOrNull(), result.exceptionOrNull()?.message)
                        }
                    }.start()
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    tmp.delete()
                    onDone(null, exportException.message ?: "Export failed")
                }
            })
            .build()
        transformer.start(item, tmp.absolutePath)
        return transformer
    }

    private fun publishVideo(context: Context, file: File): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "ColorTune_${stamp()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ColorTune")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val out = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create the output file")
        resolver.openOutputStream(out)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
        values.clear(); values.put(MediaStore.Video.Media.IS_PENDING, 0)
        resolver.update(out, values, null, null)
        return out
    }
}
