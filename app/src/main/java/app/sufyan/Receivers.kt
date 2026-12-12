package app.sufyan

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        val t = TaskStore.find(ctx, id) ?: return
        if (t.done) return
        try {
            ctx.startForegroundService(Intent(ctx, AlarmService::class.java).putExtra("id", id))
        } catch (e: Exception) {
            // لو النظام منع تشغيل الخدمة، نظهر إشعار بشاشة كاملة وصوت عادي
            AlarmService.fallbackNotify(ctx, t)
        }
    }
}

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == ConversationService.ACT_STOP) {
            ConversationService.stop(ctx)
            return
        }
        val id = intent.getStringExtra("id") ?: return
        when (intent.action) {
            Actions.ACT_DONE -> Actions.done(ctx, id)
            Actions.ACT_SNOOZE -> Actions.snooze(ctx, id)
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Scheduler.rescheduleAll(ctx)
        TalkNotification.post(ctx)
    }
}
