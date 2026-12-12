package app.sufyan

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * خدمة المنبه: بتشتغل والجهاز مقفول، بتشغل نغمة قصيرة، وبعدها بتنطق المهمة بصوت عالي،
 * وبعد النطق بتبلّغ شاشة الرنة عشان تسمع ردك ("تم" أو "أجّل" أو "اتصل").
 * بتكرر الدورة كل 14 ثانية لمدة 3 دقايق تقريباً.
 */
class AlarmService : Service() {

    companion object {
        const val CH = "sufyan_alarm"
        const val CH_FALLBACK = "sufyan_alarm_fallback"
        const val NID = 4242

        @Volatile
        var speechDoneListener: (() -> Unit)? = null

        @Volatile
        var stopListener: (() -> Unit)? = null

        fun ensureChannels(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            val quiet = NotificationChannel(CH, "المنبه", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            val loud = NotificationChannel(CH_FALLBACK, "منبه احتياطي", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
                )
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(quiet)
            nm.createNotificationChannel(loud)
        }

        fun spokenText(t: Task): String {
            val what = when (t.kind) {
                "call" -> "ميعاد مكالمة: "
                "wa" -> "ميعاد رسالة واتساب: "
                else -> "منبه: "
            }
            return what + t.title + ". قول تم، أو أجّل."
        }

        private fun ringIntent(ctx: Context, t: Task): PendingIntent {
            val i = Intent(ctx, RingActivity::class.java).putExtra("id", t.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
            return PendingIntent.getActivity(ctx, 1, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        private fun actionIntent(ctx: Context, t: Task, action: String, req: Int): PendingIntent {
            val i = Intent(ctx, ActionReceiver::class.java).setAction(action).putExtra("id", t.id)
            return PendingIntent.getBroadcast(
                ctx, t.id.hashCode() + req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun build(ctx: Context, t: Task, channel: String, ongoing: Boolean): Notification {
            val label = when (t.kind) {
                "call" -> "مكالمة"
                "wa" -> "واتساب"
                else -> "منبه"
            }
            val full = ringIntent(ctx, t)
            return Notification.Builder(ctx, channel)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(t.title)
                .setContentText(label + " · " + Fmt.time(t.at))
                .setCategory(Notification.CATEGORY_ALARM)
                .setOngoing(ongoing)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setFullScreenIntent(full, true)
                .setContentIntent(full)
                .addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(ctx, android.R.drawable.ic_menu_agenda), "تم",
                        actionIntent(ctx, t, Actions.ACT_DONE, 1)
                    ).build()
                )
                .addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(ctx, android.R.drawable.ic_menu_recent_history), "أجّل 10 دقايق",
                        actionIntent(ctx, t, Actions.ACT_SNOOZE, 2)
                    ).build()
                )
                .build()
        }

        /** لو الخدمة ماقدرتش تشتغل: إشعار بشاشة كاملة ونغمة المنبه العادية. */
        fun fallbackNotify(ctx: Context, t: Task) {
            ensureChannels(ctx)
            ctx.getSystemService(NotificationManager::class.java)
                .notify(NID + 1, build(ctx, t, CH_FALLBACK, false))
        }
    }

    private var speaker: Speaker? = null
    private var player: MediaPlayer? = null
    private var wake: PowerManager.WakeLock? = null
    private var task: Task? = null
    private var cycles = 0
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra("id")
        val t = id?.let { TaskStore.find(this, it) }
        if (t == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        // لو في منبه قبله شغال، نوقفه ونبدأ بالجديد
        cleanup(keepForeground = true)
        task = t
        cycles = 0
        ensureChannels(this)
        val n = build(this, t, CH, true)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NID, n)
        }
        TaskStore.update(this, t.copy(fired = true))
        wake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sufyan:alarm").apply { acquire(4 * 60 * 1000L) }
        speaker = Speaker(this)
        vibrate()
        handler.post { cycle() }
        return START_NOT_STICKY
    }

    private fun cycle() {
        val t = task ?: return
        if (cycles++ >= 12) {
            missed(t)
            return
        }
        playBeep()
        handler.postDelayed({
            stopBeep()
            speaker?.say(spokenText(t), AudioAttributes.USAGE_ALARM) { speechDoneListener?.invoke() }
        }, 3000)
        handler.postDelayed({ cycle() }, 14000)
    }

    private fun missed(t: Task) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(
            NID + 2,
            Notification.Builder(this, CH)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("فاتك: " + t.title)
                .setContentText(Fmt.time(t.at))
                .setContentIntent(ringIntent(this, t))
                .setAutoCancel(true)
                .build()
        )
        stopSelf()
    }

    private fun playBeep() {
        stopBeep()
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            val p = MediaPlayer()
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            p.setDataSource(this, uri)
            p.setOnPreparedListener { it.start() }
            p.prepareAsync()
            player = p
        } catch (e: Exception) {
        }
    }

    private fun stopBeep() {
        try {
            player?.stop()
        } catch (e: Exception) {
        }
        try {
            player?.release()
        } catch (e: Exception) {
        }
        player = null
    }

    private fun vibrate() {
        try {
            val pattern = longArrayOf(0, 500, 300, 500, 300, 800)
            val effect = VibrationEffect.createWaveform(pattern, 0)
            if (Build.VERSION.SDK_INT >= 31) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).vibrate(effect)
            }
        } catch (e: Exception) {
        }
    }

    private fun stopVibrate() {
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator.cancel()
            } else {
                @Suppress("DEPRECATION")
                (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).cancel()
            }
        } catch (e: Exception) {
        }
    }

    private fun cleanup(keepForeground: Boolean) {
        handler.removeCallbacksAndMessages(null)
        stopBeep()
        stopVibrate()
        speaker?.shutdown()
        speaker = null
        try {
            wake?.let { if (it.isHeld) it.release() }
        } catch (e: Exception) {
        }
        wake = null
        if (!keepForeground) stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        cleanup(keepForeground = false)
        stopListener?.invoke()
        speechDoneListener = null
        stopListener = null
        super.onDestroy()
    }
}
