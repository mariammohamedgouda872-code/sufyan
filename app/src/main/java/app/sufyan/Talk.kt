package app.sufyan

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.widget.Toast

/** إشعار ثابت فيه زرار "اتكلم مع سفيان" بيظهر على شاشة القفل ويفتح التكلم من غير فك القفل. */
object TalkNotification {
    private const val CH = "sufyan_talk"
    private const val NID = 4300

    fun post(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH, "اتكلم مع سفيان", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
        val intent = Intent(ctx, TalkActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(ctx, 7, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val act = Notification.Action.Builder(
            Icon.createWithResource(ctx, android.R.drawable.ic_btn_speak_now), "اتكلم مع سفيان", pi
        ).apply {
            if (Build.VERSION.SDK_INT >= 31) setAuthenticationRequired(false)
        }.build()
        nm.notify(
            NID,
            Notification.Builder(ctx, CH)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("سفيان")
                .setContentText("دوس على الزرار واتكلم")
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setShowWhen(false)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi)
                .addAction(act)
                .build()
        )
    }
}

/**
 * بيتفتح من زرار الإشعار على شاشة القفل أو من حركة المساعد الرقمي، ويشغّل وضع المحادثة وبعدين يقفل نفسه.
 * لازم يكون ظاهر وقت التشغيل لأن أندرويد مش بيسمح تبدأ خدمة المايك من الخلفية.
 */
class TalkActivity : Activity() {
    private var started = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
    }

    override fun onResume() {
        super.onResume()
        if (started) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "افتح تطبيق سفيان ووافق على المايك الأول.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        started = true
        ConversationService.start(this)
        finish()
    }
}
