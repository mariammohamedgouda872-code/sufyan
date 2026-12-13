package app.sufyan

import android.content.Context
import java.util.Calendar

/** روتين يومي ثابت: أذكار الصباح، ورد القرآن، أذكار المساء، أذكار النوم. بيتجدد لوحده 14 يوم قدّام. */
object Routine {
    private const val PREF = "sufyan"
    private const val PREFIX = "routine-"

    private data class Item(val key: String, val title: String, val min: Int)

    fun enabled(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("routine_on", false)
    fun wake(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt("routine_wake", 6 * 60)
    fun sleep(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt("routine_sleep", 23 * 60)

    private fun items(wake: Int, sleep: Int): List<Item> {
        val list = ArrayList<Item>()
        list.add(Item("morning", "أذكار الصباح", wake + 10))
        list.add(Item("quran", "ورد القرآن الكريم", wake + 30))
        list.add(Item("evening", "أذكار المساء", 17 * 60 + 30))
        list.add(Item("sleep", "أذكار النوم", (sleep - 15 + 1440) % 1440))
        return list
    }

    fun apply(ctx: Context, wakeMin: Int, sleepMin: Int) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putBoolean("routine_on", true).putInt("routine_wake", wakeMin).putInt("routine_sleep", sleepMin).apply()
        removeFuture(ctx)
        ensure(ctx)
    }

    fun clear(ctx: Context) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean("routine_on", false).apply()
        removeFuture(ctx)
    }

    private fun removeFuture(ctx: Context) {
        val now = System.currentTimeMillis()
        TaskStore.all(ctx).filter { it.id.startsWith(PREFIX) && it.at > now }.forEach {
            Scheduler.cancel(ctx, it.id)
            TaskStore.delete(ctx, it.id)
        }
    }

    fun ensure(ctx: Context) {
        if (!enabled(ctx)) return
        val now = System.currentTimeMillis()
        val have = TaskStore.all(ctx).map { it.id }.toHashSet()
        val its = items(wake(ctx), sleep(ctx))
        for (d in 0..13) {
            val day = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, d)
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val stamp = day.get(Calendar.YEAR) * 10000 + (day.get(Calendar.MONTH) + 1) * 100 + day.get(Calendar.DAY_OF_MONTH)
            for (it in its) {
                val id = PREFIX + it.key + "-" + stamp
                // أذكار النوم اللي بعد منتصف الليل بتتحسب لنفس اليوم
                val at = day.timeInMillis + it.min * 60000L
                if (at <= now || id in have) continue
                val t = Task(id = id, kind = "alarm", title = it.title, at = at)
                TaskStore.upsert(ctx, t)
                Scheduler.schedule(ctx, t)
            }
        }
    }

    fun summary(ctx: Context): String {
        val its = items(wake(ctx), sleep(ctx))
        return its.joinToString("، ") { it.title + " " + Fmt.spoken(Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, it.min / 60 % 24); set(Calendar.MINUTE, it.min % 60) }.timeInMillis) }
    }
}
