package app.sufyan

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** تنسيق الأوقات والتواريخ بالعامية المصرية. */
object Fmt {
    private val loc: Locale = Locale.forLanguageTag("ar-EG-u-nu-latn")

    fun time(ms: Long): String = SimpleDateFormat("h:mm a", loc).format(Date(ms))

    fun dateLong(ms: Long): String = SimpleDateFormat("EEEE d MMMM", loc).format(Date(ms))

    private fun key(c: Calendar) = c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)

    fun day(ms: Long): String {
        val d = Calendar.getInstance().apply { timeInMillis = ms }
        val today = Calendar.getInstance()
        val tomorrow = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
        val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        return when (key(d)) {
            key(today) -> "النهاردة"
            key(tomorrow) -> "بكرة"
            key(yesterday) -> "إمبارح"
            else -> dateLong(ms)
        }
    }

    private fun plural(n: Int, one: String, two: String, few: String, many: String): String = when {
        n == 1 -> one
        n == 2 -> two
        n in 3..10 -> "$n $few"
        else -> "$n $many"
    }

    fun mins(n: Int) = plural(n, "دقيقة", "دقيقتين", "دقايق", "دقيقة")
    fun hrs(n: Int) = plural(n, "ساعة", "ساعتين", "ساعات", "ساعة")

    fun span(ms: Long): String {
        val m = Math.round(ms / 60000.0).toInt()
        if (m < 60) return mins(maxOf(m, 1))
        val h = m / 60
        val r = m % 60
        if (h >= 24) {
            val d = h / 24
            val rh = h % 24
            return plural(d, "يوم", "يومين", "أيام", "يوم") + (if (rh > 0) " و" + hrs(rh) else "")
        }
        return hrs(h) + (if (r > 0) " و" + mins(r) else "")
    }

    fun rel(at: Long): String {
        val diff = at - System.currentTimeMillis()
        if (Math.abs(diff) < 45000) return "دلوقتي"
        return if (diff > 0) "بعد " + span(diff) else "فاتت من " + span(-diff)
    }

    /** الوقت بشكل يتنطق كويس: "الساعة 7 ونص الصبح". */
    fun spoken(ms: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        val h24 = c.get(Calendar.HOUR_OF_DAY)
        val m = c.get(Calendar.MINUTE)
        var h = h24 % 12
        if (h == 0) h = 12
        val period = when {
            h24 < 4 -> "بالليل"
            h24 < 12 -> "الصبح"
            h24 < 15 -> "الضهر"
            h24 < 18 -> "العصر"
            else -> "بالليل"
        }
        val minPart = when (m) {
            0 -> ""
            15 -> " وربع"
            30 -> " ونص"
            else -> " و$m دقيقة"
        }
        return "الساعة $h$minPart $period"
    }
}
