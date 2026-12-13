package app.sufyan

import android.content.Context
import android.media.AudioManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** ذاكرة سفيان: حاجات تطلبي منه يفتكرها. متخزنة مشفّرة على الموبايل بس. */
object Memory {
    private const val PREF = "sufyan"
    private const val KEY = "memory"

    @Synchronized
    fun all(ctx: Context): List<String> {
        val s = Vault.dec(ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "") ?: "").ifEmpty { "[]" }
        return try { JSONArray(s).let { a -> (0 until a.length()).map { a.getString(it) } } } catch (e: Exception) { emptyList() }
    }

    @Synchronized
    private fun write(ctx: Context, l: List<String>) {
        val a = JSONArray(); l.forEach { a.put(it) }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, Vault.enc(a.toString())).apply()
    }

    fun add(ctx: Context, t: String) = write(ctx, (all(ctx) + t.trim()).takeLast(100))
    fun forget(ctx: Context, q: String): Int {
        val k = Parser.normLoose(q)
        val l = all(ctx)
        val keep = l.filter { !Parser.normLoose(it).contains(k) }
        write(ctx, keep)
        return l.size - keep.size
    }
    fun clear(ctx: Context) = write(ctx, emptyList())
    fun enabled(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("memory_on", true)
    fun setEnabled(ctx: Context, on: Boolean) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean("memory_on", on).apply()
}

/** مصروفات بسيطة. */
object Spend {
    private const val PREF = "sufyan"
    private const val KEY = "spend"

    data class E(val at: Long, val amount: Double, val cat: String)

    @Synchronized
    fun all(ctx: Context): List<E> {
        val s = Vault.dec(ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "") ?: "").ifEmpty { "[]" }
        return try {
            val a = JSONArray(s)
            (0 until a.length()).map { val o = a.getJSONObject(it); E(o.getLong("at"), o.getDouble("amount"), o.getString("cat")) }
        } catch (e: Exception) { emptyList() }
    }

    @Synchronized
    fun add(ctx: Context, e: E) {
        val a = JSONArray()
        (all(ctx) + e).forEach { a.put(JSONObject().put("at", it.at).put("amount", it.amount).put("cat", it.cat)) }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, Vault.enc(a.toString())).apply()
    }

    fun budget(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getFloat("budget", 0f).toDouble()
    fun setBudget(ctx: Context, v: Double) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putFloat("budget", v.toFloat()).apply()

    fun monthStart(): Long = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun monthTotal(ctx: Context) = all(ctx).filter { it.at >= monthStart() }.sumOf { it.amount }
}

/** أوامر الحياة اليومية بالصوت. بترجع الرد المنطوق، أو null لو الجملة مش منها. */
object Life {
    private fun fmt(d: Double) = if (d == Math.floor(d)) d.toLong().toString() else String.format("%.1f", d)

    private fun dayRange(): Pair<Long, Long> {
        val s = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        return s to s + 86400000L
    }

    fun handle(ctx: Context, raw: String): String? {
        val s = Parser.normLoose(raw).trim()
        val digits = Parser.spokenDigits(s)

        // صوت
        if (Regex("^(?:ارفع|علي|زود)\\s*(?:ال)?صوت").containsMatchIn(s)) return vol(ctx, +3, "رفعت الصوت.")
        if (Regex("^(?:وطي|وطى|اخفض|قلل|نزل)\\s*(?:ال)?صوت").containsMatchIn(s)) return vol(ctx, -3, "وطيت الصوت.")
        if (Regex("^(?:اكتم|كتم)\\s*(?:ال)?صوت").containsMatchIn(s)) return vol(ctx, -100, "كتمت الصوت.")

        // ذاكرة
        if (Regex("(?:ايه|اي)\\s*(?:اللي|الي)\\s*(?:حفظت|فاكر|طلبت)|اللي\\s*(?:حفظته|طلبت منك تفتكره)|ايه اللي فاكره").containsMatchIn(s)) {
            val l = Memory.all(ctx)
            return if (l.isEmpty()) "مفيش حاجة محفوظة عندي." else "حافظ " + l.size + " حاجات. " + l.takeLast(8).joinToString(". ")
        }
        if (Regex("^(?:امسح|امسحي|انسي|انسى)\\s*(?:كل)?\\s*(?:ال)?(?:ذاكره|الذاكرة)").containsMatchIn(s)) { Memory.clear(ctx); return "مسحت كل اللي كنت حافظه." }
        Regex("^(?:انسي|انسى|امسح|امسحي)\\s+(?:ان\\s+|انه\\s+)?(.+)").find(s)?.let {
            val n = Memory.forget(ctx, it.groupValues[1])
            return if (n > 0) "نسيت $n حاجة." else "ما لقيتش حاجة بالاسم ده في الذاكرة."
        }
        if (Regex("^(?:وقف|اقفل|ايقاف)\\s*(?:ال)?ذاكره").containsMatchIn(s)) { Memory.setEnabled(ctx, false); return "وقفت الذاكرة. مش هحفظ حاجة جديدة." }
        if (Regex("^(?:شغل|فعل)\\s*(?:ال)?ذاكره").containsMatchIn(s)) { Memory.setEnabled(ctx, true); return "شغّلت الذاكرة." }
        Regex("^(?:افتكر|افتكري|احفظ|احفظي)\\s+(?:ان\\s+|انه\\s+|اني\\s+|ان\\s+)?(.+)").find(s)?.let {
            if (!Memory.enabled(ctx)) return "الذاكرة موقوفة. قولي «شغّل الذاكرة» الأول."
            Memory.add(ctx, it.groupValues[1])
            return "تمام، هفتكر إن " + it.groupValues[1] + "."
        }

        // ميزانية
        Regex("(?:ميزانيت?ي|الميزانيه)\\s*(?:الشهريه)?\\s*(?:هي|ب)?\\s*(\\d+)").find(digits)?.let {
            Spend.setBudget(ctx, it.groupValues[1].toDouble())
            return "حطيت ميزانيتك الشهرية " + it.groupValues[1] + " جنيه."
        }
        // مصروف
        Regex("(?:سجل|سجلي|ضيف|ضيفي)?\\s*(?:مصروف|مصاريف)?\\s*(?:صرفت|دفعت|خسرت|مصروف)\\s*(\\d+(?:\\.\\d+)?)\\s*(?:جنيه|ج|جنية)?\\s*(?:علي|على|في|ل|لـ|عشان)?\\s*(.*)").find(digits)?.let {
            val amt = it.groupValues[1].toDouble()
            val cat = it.groupValues[2].trim().ifEmpty { "متنوع" }
            Spend.add(ctx, Spend.E(System.currentTimeMillis(), amt, cat))
            val tot = Spend.monthTotal(ctx)
            val b = Spend.budget(ctx)
            val warn = if (b > 0 && tot >= b) " انتبهي، عديتي ميزانية الشهر." else if (b > 0 && tot >= b * 0.8) " انتبهي، قربتي من ميزانية الشهر." else ""
            return "سجلت " + fmt(amt) + " جنيه على " + cat + ". إجمالي الشهر " + fmt(tot) + "." + warn
        }
        if (Regex("(?:صرفت|مصروفاتي|مصاريفي).{0,15}(?:كام|ايه|الشهر)|تقرير\\s*(?:ال)?مصروفات").containsMatchIn(s)) {
            val m = Spend.all(ctx).filter { it.at >= Spend.monthStart() }
            if (m.isEmpty()) return "ما سجلتيش مصروفات الشهر ده."
            val byCat = m.groupBy { it.cat }.mapValues { e -> e.value.sumOf { it.amount } }.entries.sortedByDescending { it.value }.take(4)
            val b = Spend.budget(ctx)
            return "صرفتي الشهر ده " + fmt(m.sumOf { it.amount }) + " جنيه. أكتر حاجة: " +
                byCat.joinToString("، ") { it.key + " " + fmt(it.value) } + (if (b > 0) ". الميزانية " + fmt(b) + "." else ".")
        }

        // ملخص صباحي وتقرير اليوم
        if (Regex("^(?:صباح الخير|ملخص\\s*(?:ال)?يوم|ملخص اليوم|ايه نظام يومي)").containsMatchIn(s)) return briefing(ctx)
        if (Regex("تقرير\\s*(?:ال)?يوم|تقرير اليوم|خلصت ايه النهارده|انجزت ايه").containsMatchIn(s)) return report(ctx)
        return null
    }

    private fun vol(ctx: Context, steps: Int, ok: String): String {
        return try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, (cur + steps).coerceIn(0, max), 0)
            ok
        } catch (e: Exception) { "مقدرتش أغيّر الصوت." }
    }

    private fun briefing(ctx: Context): String {
        val (from, to) = dayRange()
        val now = System.currentTimeMillis()
        val tasks = TaskStore.all(ctx).filter { !it.done && it.at in from until to }.sortedBy { it.at }
        val ev = try { CalendarReader.between(ctx, from, to) } catch (e: Exception) { emptyList() }
        val parts = ArrayList<String>()
        tasks.forEach { parts.add(Fmt.spoken(it.at) + " " + it.title) }
        ev.forEach { parts.add((if (it.allDay) "طول اليوم" else Fmt.spoken(it.start)) + " " + it.title) }
        val late = tasks.count { it.at < now }
        return "صباح النور. النهاردة " + Fmt.dateLong(now) + ". " +
            (if (parts.isEmpty()) "مفيش عندك مواعيد ولا مهام." else "عندك " + parts.size + " حاجات: " + parts.take(8).joinToString("، ") + ".") +
            (if (late > 0) " وفي $late مهمة عدّى ميعادها ولسه ما اتعلّمتش تمت." else "") + " " + Brain.next(ctx, 1)
    }

    private fun report(ctx: Context): String {
        val (from, to) = dayRange()
        val all = TaskStore.all(ctx).filter { it.at in from until to }
        val done = all.filter { it.done }
        val late = all.filter { !it.done && it.at < System.currentTimeMillis() }
        val next = TaskStore.all(ctx).filter { !it.done && it.at >= to && it.at < to + 86400000L }.sortedBy { it.at }
        val spent = Spend.all(ctx).filter { it.at in from until to }.sumOf { it.amount }
        return "تقرير النهاردة. خلصتي " + done.size + " مهمة" + (if (done.isNotEmpty()) ": " + done.take(5).joinToString("، ") { it.title } else "") + ". " +
            (if (late.isEmpty()) "ومفيش مهام متأجلة. " else "ومتأجل " + late.size + ": " + late.take(5).joinToString("، ") { it.title } + ". ") +
            (if (spent > 0) "صرفتي " + fmt(spent) + " جنيه. " else "") +
            (if (next.isEmpty()) "ومفيش مهام بكرة لسه." else "بكرة عندك " + next.size + " مهام، أولها " + next.first().title + ".")
    }
}
