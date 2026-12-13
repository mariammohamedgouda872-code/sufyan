package app.sufyan

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri

/** جدولة المنبهات عن طريق AlarmManager.setAlarmClock (بيصحّي الجهاز حتى في وضع توفير الطاقة). */
object Scheduler {
    const val ACT_ALARM = "app.sufyan.ALARM"

    private fun firePending(ctx: Context, id: String): PendingIntent {
        val i = Intent(ctx, AlarmReceiver::class.java).setAction(ACT_ALARM).putExtra("id", id)
        return PendingIntent.getBroadcast(
            ctx, id.hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun schedule(ctx: Context, t: Task) {
        if (t.done) return
        if (t.at < System.currentTimeMillis() - 120000) return
        val am = ctx.getSystemService(AlarmManager::class.java)
        val show = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(t.at, show), firePending(ctx, t.id))
        } catch (e: SecurityException) {
            // لو النظام رفض الجدولة، المهمة بتفضل ظاهرة في القائمة بس من غير رنة
        }
    }

    fun cancel(ctx: Context, id: String) {
        ctx.getSystemService(AlarmManager::class.java).cancel(firePending(ctx, id))
    }

    fun rescheduleAll(ctx: Context) {
        try { Routine.ensure(ctx) } catch (e: Exception) {}
        try { Recurring.ensure(ctx) } catch (e: Exception) {}
        TaskStore.all(ctx).filter { !it.done && !it.fired }.forEach { schedule(ctx, it) }
    }
}

/** أفعال مشتركة بين الإشعار وشاشة الرنة والقائمة. */
object Actions {
    const val ACT_DONE = "app.sufyan.DONE"
    const val ACT_SNOOZE = "app.sufyan.SNOOZE"

    fun stopRinging(ctx: Context) {
        ctx.stopService(Intent(ctx, AlarmService::class.java))
    }

    fun done(ctx: Context, id: String) {
        TaskStore.find(ctx, id)?.let {
            TaskStore.update(ctx, it.copy(done = true))
            Scheduler.cancel(ctx, id)
        }
        stopRinging(ctx)
    }

    fun snooze(ctx: Context, id: String, minutes: Int = 10) {
        TaskStore.find(ctx, id)?.let {
            val t = it.copy(at = System.currentTimeMillis() + minutes * 60000L, fired = false)
            TaskStore.update(ctx, t)
            Scheduler.schedule(ctx, t)
        }
        stopRinging(ctx)
    }

    fun delete(ctx: Context, id: String) {
        Scheduler.cancel(ctx, id)
        TaskStore.delete(ctx, id)
    }

    /** يفتح شاشة الاتصال أو واتساب جاهزة. المستخدم هو اللي بيدوس اتصال أو إرسال. */
    fun openAction(ctx: Context, t: Task) {
        val intent = when (t.kind) {
            "call" -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + t.phone.replace(Regex("[^\\d+]"), "")))
            "wa" -> Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://wa.me/" + Parser.toIntl(t.phone) + (if (t.msg.isNotEmpty()) "?text=" + Uri.encode(t.msg) else ""))
            )
            else -> return
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(intent)
        } catch (e: Exception) {
        }
    }
}
