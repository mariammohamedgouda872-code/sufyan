package app.sufyan

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView

/** فقاعة مايك صغيرة بتفضل فوق كل التطبيقات. ضغطة عليها = بدء المحادثة مع سفيان. */
class BubbleService : Service() {
    private var view: View? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("sufyan_bubble", "فقاعة سفيان", NotificationManager.IMPORTANCE_MIN))
        val n = Notification.Builder(this, "sufyan_bubble")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("فقاعة سفيان شغالة")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(4500, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(4500, n)
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY }
        if (view == null) show()
        return START_STICKY
    }

    private fun show() {
        val wm = getSystemService(WindowManager::class.java)
        val size = (56 * resources.displayMetrics.density).toInt()
        val v = TextView(this).apply {
            text = "🎙"
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(getColor(R.color.accent)) }
            elevation = 12f
        }
        val lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 16; y = 400 }
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - sx).toInt(); val dy = (e.rawY - sy).toInt()
                    if (Math.abs(dx) + Math.abs(dy) > 12) moved = true
                    lp.x = ox + dx; lp.y = oy + dy
                    try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
                }
                MotionEvent.ACTION_UP -> if (!moved) ConversationService.start(this)
            }
            true
        }
        try { wm.addView(v, lp); view = v } catch (_: Exception) { stopSelf() }
    }

    override fun onDestroy() {
        view?.let { try { getSystemService(WindowManager::class.java).removeView(it) } catch (_: Exception) {} }
        view = null
        super.onDestroy()
    }

    companion object {
        fun setEnabled(ctx: Context, on: Boolean) {
            ctx.getSharedPreferences("sufyan", Context.MODE_PRIVATE).edit().putBoolean("bubble", on).apply()
            val i = Intent(ctx, BubbleService::class.java)
            if (on) ctx.startForegroundService(i) else ctx.stopService(i)
        }
        fun enabled(ctx: Context) = ctx.getSharedPreferences("sufyan", Context.MODE_PRIVATE).getBoolean("bubble", false)
    }
}
