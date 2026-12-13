package app.sufyan

import java.util.Calendar

data class Parsed(
    val kind: String,
    val at: Long,
    val timeFound: Boolean,
    val title: String,
    val phone: String,
    val name: String,
    val msg: String
)

/** بيفهم أوامر زي: "فكرني الساعة 7 اكلم أحمد" أو "ابعت لماما واتس اني جاي بعد ساعة". */
object Parser {
    private const val L0 = "(?<![\\u0600-\\u06FF])"
    private const val L1 = "(?![\\u0600-\\u06FF])"
    private const val AR = "\\u0600-\\u06FF"

    private val R_PHONE = Regex("\\+?\\d(?:[\\s-]?\\d){7,}")
    private val R_REL1 = Regex("بعد\\s+(\\d+)\\s*(ساعه|ساعات|دقيقه|دقايق|دقائق)")
    private val R_REL2 = Regex("بعد\\s+(نص ساعه|نصف ساعه|ربع ساعه|ثلث ساعه|ساعه\\s*و\\s*نص|ساعتين|ساعه|دقيقتين|دقيقه)${L1}")
    private val R_DAY2 = Regex("${L0}بعد\\s+بكر[هاي]${L1}")
    private val R_DAY1 = Regex("${L0}(?:بكر[هاي]|غدا)${L1}")
    private val R_DAY0 = Regex("${L0}(?:النهارد[هاي]|اليوم)${L1}")
    private val R_ABS1 = Regex(
        "(?:الساعه|ساعه|عند)\\s*(\\d{1,2})(?!\\d)(?:\\s*[:.]\\s*(\\d{2})(?!\\d))?" +
            "(?:\\s*و\\s*(نص|نصف|ربع|ثلث|\\d{1,2})(?![\\d${AR}])|\\s+الا\\s+(ربع|ثلث|\\d{1,2})(?![\\d${AR}]))?"
    )
    private val R_ABS2 = Regex("(?<![\\d:.])(\\d{1,2})\\s*[:.]\\s*(\\d{2})(?!\\d)")
    private val R_ABS3 = Regex(
        "(?<![\\d:.])(\\d{1,2})(?!\\d)(?=\\s+(?:ب?ال)?(?:صبح|صباحا|فجر|ضهر|ظهر|عصر|مغرب|ليل|مساء|مسا)${L1}|\\s+بليل${L1})"
    )
    private val R_PER = Regex(
        "${L0}(?:ب)?(?:ال)?(صبح|صباحا|فجر|ضهر|ظهر|عصر|مغرب|ليل|مساء|مسا)${L1}|${L0}(بليل)${L1}"
    )
    private val R_CALL = Regex("${L0}(?:كلم|اكلم|كلمي|اتصل|اتصال|رن|رني|مكالمه|تليفون)")
    private val R_SEND = Regex("${L0}(?:ابعت|ابعتي|ارسل|ارسلي|بعت)${L1}")
    private val R_WA = Regex("واتس|whatsapp", RegexOption.IGNORE_CASE)
    private val R_NAME1 = Regex("(?:اكلم|كلمي|كلم|اتصل ب|اتصل|رن علي|رن على|ابعت ل|ابعتل|قول ل|ابعت)\\s*(?:ل|ب)?(\\S{2,})")
    private val R_NAME2 = Regex("(?:^|\\s)ل(\\S{2,})")
    private val R_LEAD = Regex("^(?:فكرني|ذكرني|نبهني|صحيني|ظبطلي|ظبط لي|ظبط|حطلي|حط)(?:\\s+(?:ان|اني|ب|ف|في))?\\s*")
    private val STOP = setOf(
        "واتس", "واتساب", "الواتس", "علي", "على", "ع", "ان", "اني", "انه", "انها", "الساعه", "بكره",
        "بعد", "في", "ف", "لي", "لو", "ده", "دي", "كده", "ب", "ل",
        "رساله", "رسايل", "مسج", "ميسج", "لحد", "حد", "حدا", "رسالة", "واتسب"
    )

    /** توحيد الحروف بدون ما يتغير طول النص، عشان المواضع تفضل متطابقة مع النص الأصلي. */
    fun norm(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            sb.append(
                when (ch) {
                    in '٠'..'٩' -> '0' + (ch - '٠')
                    'إ', 'أ', 'آ' -> 'ا'
                    'ى' -> 'ي'
                    'ة' -> 'ه'
                    else -> ch
                }
            )
        }
        return sb.toString()
    }

    /** للأوامر الصوتية: نفس norm وزيادة شيل التشكيل. */
    fun normLoose(s: String): String = norm(s).replace(Regex("[\\u064B-\\u0652\\u0640]"), "")

    fun toIntl(phone: String): String {
        val p = phone.replace(Regex("[^\\d+]"), "")
        return when {
            p.startsWith("+") -> p.substring(1)
            p.startsWith("00") -> p.substring(2)
            p.startsWith("0") -> "20" + p.substring(1)
            else -> p
        }
    }

    fun parse(text: String, lookup: (String) -> String?, nowMs: Long = System.currentTimeMillis()): Parsed {
        var o = text
        var n = norm(o)

        fun take(re: Regex): MatchResult? {
            val m = re.find(n) ?: return null
            val s = m.range.first
            val e = m.range.last + 1
            o = o.substring(0, s) + " " + o.substring(e)
            n = n.substring(0, s) + " " + n.substring(e)
            return m
        }

        fun atDay(off: Int, hh: Int, mi: Int): Long {
            val c = Calendar.getInstance()
            c.timeInMillis = nowMs
            c.add(Calendar.DAY_OF_YEAR, off)
            c.set(Calendar.HOUR_OF_DAY, hh)
            c.set(Calendar.MINUTE, mi)
            c.set(Calendar.SECOND, 0)
            c.set(Calendar.MILLISECOND, 0)
            return c.timeInMillis
        }

        var phone = ""
        take(R_PHONE)?.let { phone = it.value.replace(Regex("[^\\d+]"), "") }

        var dayOff = -1
        if (take(R_DAY2) != null) dayOff = 2
        else if (take(R_DAY1) != null) dayOff = 1
        else if (take(R_DAY0) != null) dayOff = 0

        var rel = -1
        var m = take(R_REL1)
        if (m != null) {
            rel = m.groupValues[1].toInt() * (if (m.groupValues[2].startsWith("ساع")) 60 else 1)
        }
        if (rel < 0) {
            m = take(R_REL2)
            if (m != null) {
                val s = m.groupValues[1]
                rel = when {
                    Regex("^ساعه\\s*و").containsMatchIn(s) -> 90
                    s.contains("نص") -> 30
                    s.contains("ربع") -> 15
                    s.contains("ثلث") -> 20
                    s.contains("ساعتين") -> 120
                    s.contains("ساعه") -> 60
                    s.contains("دقيقتين") -> 2
                    else -> 1
                }
            }
        }

        var h = -1
        var min = 0
        if (rel < 0) {
            m = take(R_ABS1)
            if (m != null) {
                h = m.groupValues[1].toInt()
                min = m.groupValues[2].ifEmpty { "0" }.toInt()
                val plus = m.groupValues[3]
                val minus = m.groupValues[4]
                if (plus.isNotEmpty()) {
                    min += when (plus) {
                        "نص", "نصف" -> 30
                        "ربع" -> 15
                        "ثلث" -> 20
                        else -> plus.toInt()
                    }
                }
                if (minus.isNotEmpty()) {
                    min -= when (minus) {
                        "ربع" -> 15
                        "ثلث" -> 20
                        else -> minus.toInt()
                    }
                }
            } else {
                m = take(R_ABS2)
                if (m != null) {
                    h = m.groupValues[1].toInt()
                    min = m.groupValues[2].toInt()
                } else {
                    m = take(R_ABS3)
                    if (m != null) {
                        h = m.groupValues[1].toInt()
                        min = 0
                    }
                }
            }
            if (h >= 0) {
                val tot = h * 60 + min
                if (tot < 0 || h > 24 || min > 119) {
                    h = -1
                } else {
                    h = tot / 60
                    min = tot % 60
                }
            }
        }

        var period = ""
        val pm = take(R_PER)
        if (pm != null) {
            val w = pm.groupValues[1].ifEmpty { "ليل" }
            period = when {
                Regex("صبح|صباحا|فجر").containsMatchIn(w) -> "am"
                Regex("ضهر|ظهر").containsMatchIn(w) -> "noon"
                Regex("عصر|مغرب|مساء|مسا").containsMatchIn(w) -> "pm"
                else -> "night"
            }
        }

        var timeFound = false
        var at = 0L
        if (rel >= 0) {
            at = nowMs + rel * 60000L
            timeFound = true
        } else if (h >= 0) {
            timeFound = true
            val off0 = if (dayOff < 0) 0 else dayOff
            if (period.isNotEmpty()) {
                val hh = when (period) {
                    "am" -> if (h == 12) 0 else h
                    "noon" -> if (h in 1..5) h + 12 else h
                    "pm" -> if (h < 12) h + 12 else h
                    else -> if (h == 12) 0 else if (h in 6..11) h + 12 else h
                }
                at = atDay(off0, hh % 24, min)
                if (dayOff < 0 && at <= nowMs) at = atDay(1, hh % 24, min)
            } else {
                val cands = if (h == 0 || h > 12) listOf(h % 24) else if (h == 12) listOf(0, 12) else listOf(h, h + 12)
                val pref = if (h == 12) 12 else cands[0]
                if (dayOff >= 1) {
                    at = atDay(dayOff, pref, min)
                } else {
                    var found = -1L
                    for (c in cands) {
                        val x = atDay(off0, c, min)
                        if (x > nowMs) {
                            found = x
                            break
                        }
                    }
                    at = if (found >= 0) found else if (dayOff == 0) atDay(0, cands.last(), min) else atDay(1, pref, min)
                }
            }
        } else if (dayOff >= 0) {
            at = atDay(dayOff, 9, 0)
        } else {
            val c = Calendar.getInstance()
            c.timeInMillis = nowMs + 3600000L
            c.set(Calendar.SECOND, 0)
            c.set(Calendar.MILLISECOND, 0)
            c.set(Calendar.MINUTE, ((c.get(Calendar.MINUTE) + 4) / 5) * 5)
            at = c.timeInMillis
        }

        var kind = "alarm"
        if (R_WA.containsMatchIn(n)) kind = "wa"
        else if (R_CALL.containsMatchIn(n)) kind = "call"
        else if (R_SEND.containsMatchIn(normLoose(n))) kind = "wa"

        var name = ""
        if (kind != "alarm") {
            for (re in listOf(R_NAME1, R_NAME2)) {
                val mm = re.find(n)
                if (mm != null) {
                    val g = mm.groups[1]!!
                    if (g.value !in STOP) {
                        name = o.substring(g.range.first, g.range.last + 1).replace(Regex("[،,.!؟?]+\\z"), "")
                        break
                    }
                }
            }
            if (phone.isEmpty() && name.isNotEmpty()) {
                lookup(name)?.let { phone = it.replace(Regex("[^\\d+]"), "") }
            }
        }

        var rest = o.replace(Regex("\\s+"), " ").trim()
        R_LEAD.find(norm(rest))?.let { rest = rest.substring(it.value.length) }

        var msg = ""
        if (kind == "wa") {
            var s = rest
            fun strip(re: Regex) {
                val mm = re.find(norm(s))
                if (mm != null) s = s.substring(0, mm.range.first) + " " + s.substring(mm.range.last + 1)
            }
            strip(Regex("${L0}(?:ع|علي|على)?\\s*(?:ال)?واتس(?:اب)?${L1}"))
            strip(Regex("${L0}(?:و)?ابعت(?:ل\\S*|ه|ها)?${L1}"))
            if (name.isNotEmpty()) strip(Regex("${L0}ل?" + Regex.escape(norm(name))))
            strip(Regex("${L0}(?:رساله|رسالة|مسج|ميسج)${L1}"))
            strip(Regex("${L0}(?:و?قول(?:ه|ها|و|له|لها)?)${L1}"))
            msg = s.replace(Regex("\\s+"), " ").replace(Regex("^[\\s،,.]+|[\\s،,.]+\\z"), "")
        }

        var title = when (kind) {
            "call" -> if (name.isNotEmpty()) "كلّم ${name}" else rest.ifEmpty { "مكالمة" }
            "wa" -> if (name.isNotEmpty()) "ابعت واتساب لـ ${name}" else "ابعت رسالة واتساب"
            else -> rest.ifEmpty { "منبه" }
        }
        title = title.replace(Regex("^[\\s،,.]+|[\\s،,.!؟?]+\\z"), "")
            .ifEmpty { if (kind == "call") "مكالمة" else "منبه" }

        return Parsed(kind, at, timeFound, title, phone, name, msg)
    }

    private val R_SAVE = Regex("${L0}(?:سجل|سجلي|ضيف|ضيفي|احفظ|احفظي|خزن|خزني|اضف|اضيف)${L1}")
    private val R_REMINDER = Regex("${L0}(?:فكرني|ذكرني|نبهني|صحيني|اصحيني|منبه|اضبط|ظبط|ظبطلي|حطلي)${L1}")
    private val R_YES = Regex("${L0}(?:ايوه|ايوا|ايو|اه|تمام|ابعت|ابعتها|ابعتيها|اوك|اوكي|اكيد|ماشي|نعم|صح|yes|ok)${L1}")
    private val R_NO = Regex("${L0}(?:لا|الغي|الغيها|الغاء|بلاش|ماتبعتش|مش عايز|مش عايزه|no)${L1}")
    private val R_STOP = Regex("${L0}(?:خلاص|سلام|مع السلامه|اقفل|اقفلي|كفايه|باي|bye|انهي المحادثه|وقف المحادثه|وقفي المحادثه)${L1}")
    private val CONTACT_STOP = setOf(
        "سجل", "سجلي", "ضيف", "ضيفي", "احفظ", "احفظي", "خزن", "خزني", "اضف", "اضيف", "رقم", "الرقم", "اسم", "اسمه",
        "اسمها", "باسم", "ده", "دي", "هو", "هي", "جديد", "في", "على", "علي", "دفتر", "الاسماء", "الارقام", "عندي",
        "ليا", "لي", "ب", "ل", "من", "جهه", "اتصال"
    )

    /** "سجل رقم أحمد 01012345678" بيرجع (أحمد، 01012345678). */
    private val NUM_WORDS = mapOf(
        "صفر" to "0", "زيرو" to "0", "واحد" to "1", "واحده" to "1", "اتنين" to "2", "اثنين" to "2", "تنين" to "2",
        "تلاته" to "3", "ثلاثه" to "3", "تلات" to "3", "اربعه" to "4", "اربع" to "4", "خمسه" to "5", "خمس" to "5",
        "سته" to "6", "ست" to "6", "سبعه" to "7", "سبع" to "7", "تمانيه" to "8", "ثمانيه" to "8", "تمان" to "8",
        "تسعه" to "9", "تسع" to "9"
    )

    /** لو الموبايل كتب الرقم كلمات («صفر واحد صفر…») بنحوّلها أرقام. */
    fun spokenDigits(text: String): String {
        val toks = text.split(Regex("\\s+"))
        val cnt = toks.count { NUM_WORDS.containsKey(normLoose(it)) }
        if (cnt < 8) return text
        return toks.joinToString(" ") { NUM_WORDS[normLoose(it)] ?: it }
    }

    fun parseContact(textIn: String): Pair<String, String>? {
        val text = spokenDigits(textIn)
        if (!R_SAVE.containsMatchIn(normLoose(text))) return null
        val n = norm(text)
        val pm = R_PHONE.find(n) ?: return null
        val phone = pm.value.replace(Regex("[^\\d+]"), "")
        val rest = text.removeRange(pm.range.first, pm.range.last + 1)
        val tokens = rest.split(Regex("\\s+"))
            .map { it.trim('،', ',', '.', '؟', '?') }
            .filter { it.isNotEmpty() && normLoose(it) !in CONTACT_STOP }
        val name = tokens.take(3).joinToString(" ")
        if (name.isEmpty()) return null
        return Pair(name, phone)
    }

    /** أول رقم تليفون في الجملة، أو null. */
    fun findPhone(text: String): String? =
        R_PHONE.find(norm(spokenDigits(text)))?.value?.replace(Regex("[^\\d+]"), "")

    fun hasReminderWord(text: String): Boolean = R_REMINDER.containsMatchIn(normLoose(text))
    fun isNo(text: String): Boolean = R_NO.containsMatchIn(normLoose(text))
    fun isYes(text: String): Boolean = !isNo(text) && R_YES.containsMatchIn(normLoose(text))
    fun isStop(text: String): Boolean = R_STOP.containsMatchIn(normLoose(text))

    /** هل الجملة أمر لمهمة؟ أي حاجة غير كده بتتعامل كسؤال. */
    fun looksLikeTask(text: String, p: Parsed): Boolean {
        if (p.kind != "alarm") return true
        val s = normLoose(text)
        return Regex("(?:^|\\s)(?:فكرني|ذكرني|نبهني|صحيني|اصحيني|منبه|اضبط|ظبط|ظبطلي|حطلي)").containsMatchIn(s)
    }

    /** هل الجملة سؤال (مش مهمة)؟ */
    fun looksLikeQuestion(text: String): Boolean {
        val s = normLoose(text).trim()
        if (s.endsWith("؟") || s.endsWith("?")) return true
        return Regex("^(?:سفيان\\s+)?(?:ايه|مين|ازاي|امتي|امتى|فين|كام|هل|ليه|لييه|قولي|اشرحلي|اسال|عايز اعرف|ما )").containsMatchIn(s)
    }
}
