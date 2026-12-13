package app.sufyan

import android.content.Context
import java.util.Calendar

/** مساعد دراسي: «عندي امتحان فيزياء بعد 10 أيام» ← تذكيرات مذاكرة يومية وتذكيرات قبل الامتحان. */
object Study {
    private val MONTHS = listOf("يناير", "فبراير", "مارس", "ابريل", "مايو", "يونيو", "يوليو", "اغسطس", "سبتمبر", "اكتوبر", "نوفمبر", "ديسمبر")

    private fun midnight(offsetDays: Int): Calendar = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, offsetDays)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }

    /** بيرجّع (الميعاد، الجملة بعد شيل التاريخ) أو null. */
    private fun findDate(s: String): Pair<Calendar, String>? {
        Regex("بعد\\s+(\\d+)\\s*(يوم|ايام|اسبوع|اسابيع)").find(s)?.let {
            val n = it.groupValues[1].toInt() * (if (it.groupValues[2].startsWith("اسبوع") || it.groupValues[2].startsWith("اسابيع")) 7 else 1)
            return midnight(n) to s.removeRange(it.range)
        }
        Regex("بعد\\s*بكره").find(s)?.let { return midnight(2) to s.removeRange(it.range) }
        Regex("بكره").find(s)?.let { return midnight(1) to s.removeRange(it.range) }
        Regex("(\\d{1,2})\\s*/\\s*(\\d{1,2})").find(s)?.let {
            return fixed(it.groupValues[1].toInt(), it.groupValues[2].toInt())?.let { c -> c to s.removeRange(it.range) }
        }
        Regex("(\\d{1,2})\\s+(" + MONTHS.joinToString("|") + ")").find(s)?.let {
            return fixed(it.groupValues[1].toInt(), MONTHS.indexOf(it.groupValues[2]) + 1)?.let { c -> c to s.removeRange(it.range) }
        }
        return null
    }

    private fun fixed(day: Int, month: Int): Calendar? {
        if (day !in 1..31 || month !in 1..12) return null
        val c = midnight(0).apply { set(Calendar.MONTH, month - 1); set(Calendar.DAY_OF_MONTH, day) }
        if (c.timeInMillis < midnight(0).timeInMillis) c.add(Calendar.YEAR, 1)
        return c
    }

    fun handle(ctx: Context, raw: String): String? {
        val s = Parser.normLoose(raw).trim()
        val m = Regex("(?:عندي|عندى)\\s+(?:امتحان|اختبار)\\s*(.*)").find(s) ?: return null
        val (date, rest) = findDate(m.groupValues[1]) ?: return "امتى الامتحان؟ قولي مثلًا: عندي امتحان فيزياء بعد عشرة أيام، أو يوم 15 ديسمبر."
        val subject = rest.replace(Regex("\\b(?:يوم|في|ال|مادة|مادّة)\\b"), " ").replace(Regex("\\s+"), " ").trim().ifEmpty { "المادة" }
        val now = System.currentTimeMillis()
        var count = 0
        fun add(day: Calendar, hour: Int, title: String) {
            val at = (day.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, hour) }.timeInMillis
            if (at <= now) return
            val t = Task(kind = "alarm", title = title, at = at)
            TaskStore.upsert(ctx, t); Scheduler.schedule(ctx, t); count++
        }
        add(date, 8, "امتحان $subject النهاردة. بالتوفيق")
        add((date.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }, 20, "امتحان $subject بكرة. راجعي وارتاحي بدري")
        // مذاكرة يومية قبل الامتحان بحد أقصى 7 أيام
        for (back in 2..8) {
            val d = (date.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -back) }
            add(d, 17, "ذاكري $subject")
        }
        OpLog.add(ctx, "جهّزت خطة مذاكرة $subject")
        if (count == 0) return "الامتحان قريب جدًا والمواعيد عدّت. ذاكري دلوقتي."
        return "جهّزت خطة $subject. $count تذكير: مذاكرة كل يوم الساعة 5 قبل الامتحان بأسبوع، وتذكير الليلة اللي قبله، وتذكير صباح الامتحان."
    }
}
