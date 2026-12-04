package com.gabrielmutseriwa.colortune

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/** Screen-wide colour filter settings. The overlay can only blend a colour over the screen (tint + dim). */
data class OverlaySettings(
    val hue: Float = 30f,          // 0..360
    val intensity: Float = 0.3f,   // 0..0.8 tint strength
    val dim: Float = 0f,           // 0..0.8 darkening
) {
    /** Android blocks touches through overlays above 80% window opacity, so the combined alpha is capped. */
    fun windowAlpha(): Float = (1f - (1f - intensity) * (1f - dim)).coerceIn(0f, MAX_ALPHA)

    /** Opaque colour to draw; window alpha does the blending. tint then dim == lerp(screen, colour, alpha). */
    fun drawColor(): Int {
        val a = 1f - (1f - intensity) * (1f - dim)
        if (a <= 0.0001f) return Color.BLACK
        val tint = Color.HSVToColor(floatArrayOf(hue, 0.85f, 1f))
        val k = (intensity * (1f - dim) / a).coerceIn(0f, 1f)
        return Color.rgb((Color.red(tint) * k).toInt(), (Color.green(tint) * k).toInt(), (Color.blue(tint) * k).toInt())
    }

    companion object {
        const val MAX_ALPHA = 0.8f
        private const val PREFS = "overlay"

        fun load(ctx: Context): OverlaySettings {
            val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return OverlaySettings(sp.getFloat("hue", 30f), sp.getFloat("intensity", 0.3f), sp.getFloat("dim", 0f))
        }

        fun save(ctx: Context, s: OverlaySettings) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putFloat("hue", s.hue).putFloat("intensity", s.intensity).putFloat("dim", s.dim).apply()
        }

        fun isOn(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("on", false)
        fun setOn(ctx: Context, on: Boolean) =
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("on", on).apply()
    }
}

val OVERLAY_PRESETS = listOf(
    "Night" to OverlaySettings(hue = 28f, intensity = 0.35f, dim = 0.2f),
    "Reading" to OverlaySettings(hue = 40f, intensity = 0.2f, dim = 0f),
    "Red night" to OverlaySettings(hue = 0f, intensity = 0.5f, dim = 0.3f),
    "Cool" to OverlaySettings(hue = 215f, intensity = 0.15f, dim = 0f),
    "Dim only" to OverlaySettings(hue = 0f, intensity = 0f, dim = 0.4f),
)

class OverlayService : Service() {
    private var view: View? = null
    private val wm by lazy { getSystemService(WINDOW_SERVICE) as WindowManager }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !Settings.canDrawOverlays(this)) {
            OverlaySettings.setOn(this, false)
            removeView()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        startInForeground()
        OverlaySettings.setOn(this, true)
        show(OverlaySettings.load(this))
        return START_STICKY
    }

    fun show(s: OverlaySettings) {
        val alpha = s.windowAlpha()
        val v = view ?: View(this).also { view = it }
        v.setBackgroundColor(s.drawColor())
        val params = (v.layoutParams as? WindowManager.LayoutParams) ?: newParams()
        params.alpha = alpha
        if (v.isAttachedToWindow) wm.updateViewLayout(v, params) else wm.addView(v, params)
    }

    private fun newParams(): WindowManager.LayoutParams {
        // Oversize the window so it also covers the status and navigation bars.
        val (w, h) = if (Build.VERSION.SDK_INT >= 30) {
            wm.maximumWindowMetrics.bounds.let { it.width() to it.height() }
        } else {
            @Suppress("DEPRECATION")
            DisplayMetrics().also { wm.defaultDisplay.getRealMetrics(it) }.let { it.widthPixels to it.heightPixels }
        }
        val side = maxOf(w, h) + 400
        return WindowManager.LayoutParams(
            side, side,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
    }

    private fun removeView() {
        view?.let { if (it.isAttachedToWindow) wm.removeViewImmediate(it) }
        view = null
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Screen filter", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 1),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, OverlayService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_glyph)
            .setContentTitle("Screen filter on")
            .setContentText("Tap to adjust")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Turn off", stop).build())
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        removeView()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "stop"
        private const val CHANNEL = "overlay"
        private const val NOTIF_ID = 7

        @Volatile var instance: OverlayService? = null

        fun start(ctx: Context) { ctx.startForegroundService(Intent(ctx, OverlayService::class.java)) }

        /** Live update while running; no service restart per slider tick. */
        fun update(ctx: Context) { instance?.show(OverlaySettings.load(ctx)) }
        fun stop(ctx: Context) {
            OverlaySettings.setOn(ctx, false)
            ctx.startService(Intent(ctx, OverlayService::class.java).setAction(ACTION_STOP))
        }
    }
}
