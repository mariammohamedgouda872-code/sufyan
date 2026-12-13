package app.sufyan

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** الذاكرة الثانية: أفكار وملاحظات ومشروعات، مشفّرة، ونقدر نبحث فيها. */
object Notes {
    private const val KEY = "notes"
    data class N(val at: Long, val project: String, val text: String)

    @Synchronized
    fun all(ctx: Context): List<N> {
        val s = Vault.dec(ctx.getSharedPreferences("sufyan", Context.MODE_PRIVATE).getString(KEY, "") ?: "").ifEmpty { "[]" }
        return try {
            val a = JSONArray(s)
            (0 until a.length()).map { val o = a.getJSONObject(it); N(o.getLong("t"), o.optString("p"), o.getString("x")) }
        } catch (e: Exception) { emptyList() }
    }

    @Synchronized
    private fun write(ctx: Context, l: List<N>) {
        val a = JSONArray()
        l.takeLast(300).forEach { a.put(JSONObject().put("t", it.at).put("p", it.project).put("x", it.text)) }
        ctx.getSharedPreferences("sufyan", Context.MODE_PRIVATE).edit().putString(KEY, Vault.enc(a.toString())).apply()
    }

    fun add(ctx: Context, project: String, text: String) = write(ctx, all(ctx) + N(System.currentTimeMillis(), project.trim(), text.trim()))
    fun clear(ctx: Context) = write(ctx, emptyList())
    fun search(ctx: Context, q: String): List<N> {
        val words = Parser.normLoose(q).split(" ").filter { it.length >= 2 }
        if (words.isEmpty()) return emptyList()
        return all(ctx).filter { n -> val t = Parser.normLoose(n.text + " " + n.project); words.all { t.contains(it) } }
    }
}

object Brain {
    private fun dayStart(): Long = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

    /** العقل الاستباقي: بيقترح الخطوة الجاية من مهامك وعاداتك. */
    fun next(ctx: Context, max: Int = 3): String {
        val now = System.currentTimeMillis()
        val out = ArrayList<String>()
        val tasks = TaskStore.all(ctx).filter { !it.done }
        tasks.filter { it.at < now && it.at > now - 2 * 86400000L }.sortedBy { it.at }.firstOrNull()?.let {
            out.add("عندك مهمة عدّى ميعادها: " + it.title + ". قوليلي أأجّلها ولا خلصتيها؟")
        }
        tasks.filter { it.at in now..(now + 3 * 3600000L) }.sortedBy { it.at }.firstOrNull()?.let {
            out.add("مهمتك الجاية " + it.title + " " + Fmt.spoken(it.at) + ".")
        }
        Habits.all(ctx).filter { !Habits.doneToday(it) }.firstOrNull()?.let { out.add("لسه ما عملتيش عادة " + it.name + " النهاردة.") }
        if (!Routine.enabled(ctx)) out.add("تحبي أنظم يومك بأذكار الصباح والمساء والقرآن؟ قولي «يومي ملخبط».")
        if (out.isEmpty()) out.add("يومك مرتب. تحبي أضيف مهمة أو أفكرك بحاجة؟")
        return out.take(max).joinToString(" ")
    }

    /** «ماذا لو»: بيجرّب الميعاد على جدولك من غير ما يغيّر حاجة. */
    fun whatIf(ctx: Context, raw: String): String? {
        val s = Parser.normLoose(raw).trim()
        if (!Regex("^(?:ماذا لو|لو|ايه اللي هيحصل لو|هيحصل ايه لو|طيب لو|تخيل لو)\\s+").containsMatchIn(s)) return null
        // تأجيل مهمة
        Regex("(?:اجلت|اجل|نقلت|اخرت|اجلنا)\\s+(.+?)\\s+(?:ب|لمده\\s*)?(ساعتين|نص ساعه|ساعه|\\d+\\s*(?:ساعات|ساعه|دقيقه|دقايق))").find(s)?.let { m ->
            val key = Parser.normLoose(m.groupValues[1]).replace(Regex("^(?:ال)?(?:مهمه|ميعاد|موعد)\\s+"), "")
            val t = TaskStore.all(ctx).filter { !it.done && Parser.normLoose(it.title).contains(key) }.minByOrNull { Math.abs(it.at - System.currentTimeMillis()) }
                ?: return "ما لقيتش مهمة بالاسم ده."
            val d = m.groupValues[2]
            val mins = when {
                d.contains("ساعتين") -> 120
                d.contains("نص") -> 30
                d.contains("دقيق") || d.contains("دقايق") -> Regex("\\d+").find(d)?.value?.toInt() ?: 30
                else -> 60 * (Regex("\\d+").find(d)?.value?.toInt() ?: 1)
            }
            return check(ctx, t.at + mins * 60000L, t.id, "لو أجّلت " + t.title + " " + d)
        }
        // إضافة مهمة في ميعاد
        val p = Parser.parse(s.replace(Regex("^(?:ماذا لو|لو|ايه اللي هيحصل لو|هيحصل ايه لو|طيب لو|تخيل لو)\\s+"), ""), { null })
        if (!p.timeFound) return "قوليلي الميعاد. مثلًا: لو حطيت مهمة بكرة الساعة 5."
        return check(ctx, p.at, null, "لو ضفتي مهمة " + Fmt.spoken(p.at))
    }

    private fun check(ctx: Context, at: Long, ignoreId: String?, label: String): String {
        val win = 45 * 60000L
        val clash = TaskStore.all(ctx).filter { !it.done && it.id != ignoreId && Math.abs(it.at - at) <= win }
        val ev = try { CalendarReader.between(ctx, at - win, at + win) } catch (e: Exception) { emptyList() }
        val names = clash.map { it.title + " " + Fmt.spoken(it.at) } + ev.map { it.title + " " + Fmt.spoken(it.start) }
        return if (names.isEmpty()) "$label: الميعاد فاضي، ومفيش تعارض. وأنا ما غيّرتش حاجة في جدولك."
        else "$label: هيتعارض مع " + names.take(3).joinToString("، ") + ". وأنا ما غيّرتش حاجة في جدولك."
    }

    fun notes(ctx: Context, raw: String): String? {
        val s = Parser.normLoose(raw).trim()
        Regex("^(?:سجل|سجلي|دون|دوني|اكتب|اكتبي|ضيف|ضيفي)\\s*(?:فكره|فكرة|ملاحظه|نوته)\\s*(?:جديده)?\\s*(?:في\\s*مشروع\\s+(\\S+))?\\s*[:،]?\\s*(.+)").find(s)?.let {
            Notes.add(ctx, it.groupValues[1], it.groupValues[2])
            return "دونتها" + (if (it.groupValues[1].isNotEmpty()) " في مشروع " + it.groupValues[1] else "") + "."
        }
        Regex("^(?:دور|ابحث|دوري)\\s*في\\s*(?:ملاحظاتي|افكاري|ملاحظات)\\s*(?:عن|علي|على)?\\s*(.+)").find(s)?.let {
            val r = Notes.search(ctx, it.groupValues[1])
            return if (r.isEmpty()) "ما لقيتش حاجة عن " + it.groupValues[1] + " في ملاحظاتك." else "لقيت " + r.size + ": " + r.takeLast(4).joinToString(". ") { n -> n.text }
        }
        Regex("^(?:ملاحظاتي|افكاري|اعرض\\s*(?:ال)?(?:افكار|ملاحظات))(?:\\s*(?:في\\s*)?مشروع\\s+(\\S+))?").find(s)?.let {
            val proj = it.groupValues[1]
            val l = Notes.all(ctx).filter { n -> proj.isEmpty() || Parser.normLoose(n.project).contains(Parser.normLoose(proj)) }.takeLast(5)
            return if (l.isEmpty()) "مفيش ملاحظات" + (if (proj.isNotEmpty()) " في مشروع $proj" else "") + "." else l.joinToString(". ") { n -> n.text }
        }
        if (Regex("^(?:امسح|امسحي)\\s*(?:كل)?\\s*(?:ملاحظاتي|افكاري)").containsMatchIn(s)) { Notes.clear(ctx); return "مسحت كل ملاحظاتك." }
        if (Regex("^(?:اقترح|اقترحي|الخطوه الجايه|اعمل ايه دلوقتي|ايه الجاي|اعمل ايه|ايه اللي ورايا)").containsMatchIn(s)) return next(ctx)
        return null
    }
}
