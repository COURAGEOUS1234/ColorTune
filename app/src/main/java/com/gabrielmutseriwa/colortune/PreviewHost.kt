package com.gabrielmutseriwa.colortune

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.Gravity
import android.view.TextureView
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout

/**
 * The view the colour effect is applied to. Holds either a photo (ImageView) or a video (TextureView,
 * which — unlike SurfaceView — is drawn inside the view hierarchy, so RenderEffect / layer paint reach it).
 */
@SuppressLint("ViewConstructor")
@OptIn(UnstableApi::class)
class PreviewHost(context: Context) : FrameLayout(context) {
    private val image = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        adjustViewBounds = false
    }
    private val aspect = AspectRatioFrameLayout(context).apply {
        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
    private val texture = TextureView(context)
    private var player: ExoPlayer? = null

    private val sizeListener = object : Player.Listener {
        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.height > 0) {
                aspect.setAspectRatio(videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height)
            }
        }
    }

    init {
        addView(image, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        aspect.addView(texture, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(aspect, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER))
        aspect.visibility = GONE
    }

    fun showImage(bitmap: Bitmap?) {
        detachPlayer()
        aspect.visibility = GONE
        image.visibility = VISIBLE
        image.setImageBitmap(bitmap)
    }

    fun showVideo(p: ExoPlayer) {
        if (player === p) return
        detachPlayer()
        image.setImageBitmap(null)
        image.visibility = GONE
        aspect.visibility = VISIBLE
        player = p
        p.setVideoTextureView(texture)
        p.addListener(sizeListener)
        if (p.videoSize.height > 0) sizeListener.onVideoSizeChanged(p.videoSize)
    }

    fun detachPlayer() {
        player?.let {
            it.removeListener(sizeListener)
            it.clearVideoTextureView(texture)
        }
        player = null
    }
}
