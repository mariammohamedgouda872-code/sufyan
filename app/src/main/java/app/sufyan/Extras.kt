package app.sufyan

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** سجل العمليات اللي سفيان نفّذها. مشفّر، وآخر 60 عملية بس. */
object OpLog {
    private const val KEY = "oplog"
    @Synchronized
    fun all(ctx: Context): List<Pair<Long, String>> {
        val s = Vault.dec(ctx.getSharedPreferences("sufyan", Context.MODE_PRIVATE).getString(KEY, "") ?: "").ifEmpty { "[]" }
        return try { JSONArray(s).let { a -> (0 until a.length()).map { a.getJSONObject(it).let { o -> o.getLong("t") to o.getString("m") } } } } catch (e: Exception) { emptyList() }
    }
    @Synchronized
    fun add(ctx: Context, msg: String) {
        val a = JSONArray()
        (all(ctx) + (System.currentTimeMillis() to msg)).takeLast(60).forEach { a.put(JSONObject().put("t", it.first).put("m", it.second)) }
        ctx.getSharedPreferences("sufyan", Context.MODE_PRIVATE).edit().putString(KEY, Vault.enc(a.toString())).apply()
    }
    fun clear(ctx: Context) = ctx.getSharedPreferences("sufyan", Context.MODE_PRIVATE).edit().remove(KEY).apply()
}

/** عادات يومية مع عدّاد أيام متتالية. */
object Habits {
    private const val KEY = "habits"
    data class H(val name: String, val days: List<Int>)

    private fun stamp(c: Calendar) = c.get(Calendar.YEAR) * 10000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)

    @Synchronized
    fun all(ctx: Context): List<H> {
        val s = Vault.dec(ctx.getSharedPreferences("sufyan", Context.MODE_PRIVATE).getString(KEY, "") ?: "").ifEmpty { "[]" }
        return try {
            val a = JSONArray(s)
            (0 until a.length()).map { i -> val o = a.getJSONObject(i); val d = o.getJSONArray("d"); H(o.getString("n"), (0 until d.length()).map { d.getInt(it) }) }
        } catch (e: Exception) { emptyList() }
    }

    @Synchronized
    private fun write(ctx: Context, l: List<H>) {
        val a = JSONArray()
        l.forEach { h -> a.put(JSONObject().put("n", h.name).put("d", JSONArray(h.days.takeLast(400)))) }
        ctx.getSharedPreferences("sufyan", Context.MODE_PRIVATE).edit().putString(KEY, Vault.enc(a.toString())).apply()
    }

    fun add(ctx: Context, name: String) = write(ctx, all(ctx).filter { it.name != name } + H(name, emptyList()))
    fun remove(ctx: Context, q: String): Boolean {
        val k = Parser.normLoose(q); val l = all(ctx); val keep = l.filter { !Parser.normLoose(it.name).contains(k) }
        write(ctx, keep); return keep.size < l.size
    }

    fun find(ctx: Context, q: String): H? {
        val k = Parser.normLoose(q).trim()
        if (k.length < 2) return null
        return all(ctx).firstOrNull { val n = Parser.normLoose(it.name); n.contains(k) || k.contains(n) }
    }

    fun markToday(ctx: Context, h: H) {
        val t = stamp(Calendar.getInstance())
        write(ctx, all(ctx).map { if (it.name == h.name && t !in it.days) H(it.name, it.days + t) else it })
    }

    fun streak(h: H): Int {
        val c = Calendar.getInstance()
        if (stamp(c) !in h.days) c.add(Calendar.DAY_OF_YEAR, -1)
        var n = 0
        while (stamp(c) in h.days) { n++; c.add(Calendar.DAY_OF_YEAR, -1) }
        return n
    }

    fun doneToday(h: H) = stamp(Calendar.getInstance()) in h.days
}

object Extras {
    fun handle(ctx: Context, raw: String): String? {
        val s = Parser.normLoose(raw).trim()

        // سجل العمليات
        if (Regex("سجل\\s*(?:ال)?عمليات|ايه اللي (?:عملته|نفذته)").containsMatchIn(s)) {
            val l = OpLog.all(ctx).takeLast(5).reversed()
            return if (l.isEmpty()) "السجل فاضي." else "آخر العمليات: " + l.joinToString(". ") { Fmt.spoken(it.first) + " " + it.second }
        }
        if (Regex("^(?:امسح|امسحي)\\s*(?:سجل|ال)\\s*(?:ال)?(?:عمليات|سجل)").containsMatchIn(s)) { OpLog.clear(ctx); return "مسحت سجل العمليات." }

        // عادات
        Regex("^(?:ضيف|ضيفي|اضيف|سجل|سجلي)\\s*عاده\\s+(.+)").find(s)?.let { Habits.add(ctx, it.groupValues[1].trim()); return "ضفت عادة " + it.groupValues[1].trim() + ". قوليلي «عملت " + it.groupValues[1].trim() + "» كل يوم تخلصيها." }
        Regex("عايزه\\s*اتعود\\s*(?:علي|على)\\s+(.+)").find(s)?.let { Habits.add(ctx, it.groupValues[1].trim()); return "حلو. ضفت عادة " + it.groupValues[1].trim() + "." }
        Regex("^(?:امسح|شيل|الغي)\\s*عاده\\s+(.+)").find(s)?.let { return if (Habits.remove(ctx, it.groupValues[1])) "شيلت العادة." else "ما لقيتش العادة دي." }
        if (Regex("^(?:عاداتي|متابعه\\s*(?:ال)?عادات|اهدافي)").containsMatchIn(s)) {
            val l = Habits.all(ctx)
            return if (l.isEmpty()) "مفيش عادات متسجلة. قولي «ضيف عادة قراءة القرآن» مثلًا." else l.joinToString(". ") {
                it.name + (if (Habits.doneToday(it)) " اتعملت النهاردة" else " لسه ما اتعملتش") + "، " + Habits.streak(it) + " يوم ورا بعض"
            }
        }
        Regex("^(?:عملت|خلصت|كملت|اتممت)\\s+(?:عاده\\s+)?(.+)").find(s)?.let {
            val h = Habits.find(ctx, it.groupValues[1]) ?: return null
            Habits.markToday(ctx, h)
            val st = Habits.streak(Habits.find(ctx, h.name)!!)
            return "برافو. سجلت " + h.name + " النهاردة. " + st + " يوم ورا بعض."
        }

        // وضع التركيز
        Regex("^(?:ركزني|وضع\\s*(?:ال)?تركيز|ابدا\\s*تركيز)(?:.*?(\\d+)\\s*(?:دقيقه|دقايق|د))?").find(Parser.spokenDigits(s))?.let {
            val mins = it.groupValues[1].toIntOrNull()?.coerceIn(1, 180) ?: 25
            val t = Task(kind = "alarm", title = "خلصت فترة التركيز. خدي راحة", at = System.currentTimeMillis() + mins * 60000L)
            TaskStore.upsert(ctx, t); Scheduler.schedule(ctx, t)
            OpLog.add(ctx, "بدأت تركيز $mins دقيقة")
            return "بدأت وضع التركيز $mins دقيقة. هنبّهك لما يخلص. ركّزي."
        }
        return null
    }
}
