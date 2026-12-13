package app.sufyan

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.ContactsContract
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** جهات الاتصال من الموبايل (اللي متزامنة مع حساب جوجل). */
object Contacts {
    fun findPhone(ctx: Context, name: String): String? {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        try {
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                ContactsContract.Contacts.DISPLAY_NAME + " LIKE ?",
                arrayOf("%" + name + "%"),
                null
            )?.use { c ->
                if (c.moveToFirst()) return c.getString(0)
            }
        } catch (e: Exception) {
        }
        return null
    }
}

data class CalEvent(val title: String, val start: Long, val end: Long, val allDay: Boolean)

/** مواعيد تقويم جوجل المتزامنة على الموبايل (قراءة فقط). */
object CalendarReader {
    fun between(ctx: Context, from: Long, to: Long): List<CalEvent> {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val b = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(b, from)
        ContentUris.appendId(b, to)
        val out = ArrayList<CalEvent>()
        try {
            ctx.contentResolver.query(
                b.build(),
                arrayOf(
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.END,
                    CalendarContract.Instances.ALL_DAY
                ),
                null, null,
                CalendarContract.Instances.BEGIN + " ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    out.add(CalEvent(c.getString(0) ?: "(بدون عنوان)", c.getLong(1), c.getLong(2), c.getInt(3) == 1))
                }
            }
        } catch (e: Exception) {
        }
        return out
    }
}

/**
 * سؤال أي حاجة عن طريق Gemini API من جوجل.
 * المفتاح بيدخله المستخدم من الإعدادات (من Google AI Studio) ومتخزن على الجهاز بس.
 * لما بتسأل، بيتبعت مع السؤال مهامك ومواعيد تقويمك عشان الرد يبقى عارف يومك.
 */
object Gemini {
    const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
    const val DEFAULT_MODEL = "gemini-3.8-flash"
    private const val PREF = "sufyan"

    fun key(ctx: Context): String =
        Vault.dec(ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("gem_key", "") ?: "")

    fun model(ctx: Context): String {
        val m = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("gem_model3", DEFAULT_MODEL) ?: DEFAULT_MODEL
        return m.ifBlank { DEFAULT_MODEL }
    }

    fun save(ctx: Context, key: String, model: String) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("gem_key", Vault.enc(key.trim())).putString("gem_model3", model.trim()).apply()
    }

    private fun systemPrompt(ctx: Context): String {
        val now = System.currentTimeMillis()
        val sb = StringBuilder()
        sb.append("إنت سفيان، مساعد صوتي ذكي ومصري، وبتجاوب على أي موضوع: معلومات، علوم، تاريخ، دين، صحة عامة، قانون عام، فلوس، طبخ، سفر، دراسة، شغل، برمجة، حساب، ترجمة، نصايح، أو دردشة عادية. ")
        sb.append("فكّر كويس قبل ما تجاوب وادّي الإجابة الصح والكاملة. اتكلم بالعامية المصرية الواضحة، لأن الرد هيتقرا بصوت عالي، فمن غير رموز أو نقاط أو جداول أو تنسيق. ")
        sb.append("السؤال البسيط جاوبه في جملة أو اتنين، والسؤال اللي محتاج شرح اشرحه بالقدر اللي يفهّم (لحد حوالي ست جمل) ورتّب الكلام بالتدريج. ")
        sb.append("لو سؤال طبي أو قانوني أو مالي، اديها معلومة مفيدة وقول بجملة قصيرة إنك مش بديل للمختص. لو مش متأكد من حاجة قول إنك مش متأكد ومتألفش معلومة. لو الطلب مش واضح اسأل سؤال واحد قصير. ")
        sb.append("لو السؤال عن يومها استخدم المعلومات اللي تحت. ")
        sb.append("اتكلم مع مستخدمة (مؤنث).\n")
        val nts = Notes.all(ctx).takeLast(15)
        if (nts.isNotEmpty()) {
            sb.append("ملاحظات وأفكار دونتها المستخدمة (استخدمها لو السؤال عنها):\n")
            nts.forEach { sb.append("- ").append(if (it.project.isNotEmpty()) "[" + it.project + "] " else "").append(it.text).append("\n") }
        }
        if (Memory.enabled(ctx)) {
            val mem = Memory.all(ctx).takeLast(30)
            if (mem.isNotEmpty()) {
                sb.append("معلومات طلبت المستخدمة تفتكرها (استخدمها لما تفيد):\n")
                mem.forEach { sb.append("- ").append(it).append("\n") }
            }
        }
        sb.append("الوقت دلوقتي: ").append(Fmt.dateLong(now)).append("، ").append(Fmt.time(now)).append("\n")
        val tasks = TaskStore.all(ctx).filter { !it.done }.sortedBy { it.at }.take(20)
        sb.append("مهام المستخدم:\n")
        if (tasks.isEmpty()) sb.append("- مفيش\n")
        tasks.forEach { sb.append("- ").append(Fmt.day(it.at)).append(" ").append(Fmt.time(it.at)).append(": ").append(it.title).append("\n") }
        val events = CalendarReader.between(ctx, now, now + 2 * 86400000L).take(20)
        sb.append("مواعيد التقويم (48 ساعة جاية):\n")
        if (events.isEmpty()) sb.append("- مفيش أو مفيش صلاحية للتقويم\n")
        events.forEach { sb.append("- ").append(Fmt.day(it.start)).append(" ").append(Fmt.time(it.start)).append(": ").append(it.title).append("\n") }
        return sb.toString()
    }

    /** البحث في جوجل بيبطّئ الرد، فبنستخدمه بس للأسئلة اللي محتاجة معلومات حالية. */
    private fun needsSearch(q: String): Boolean {
        val s = Parser.normLoose(q)
        return Regex("صلاه|اذان|الضهر|العصر|المغرب|الفجر|العشاء|الجو|طقس|حراره|امطار|اخبار|خبر|سعر|اسعار|بكام|دولار|ذهب|نتيجه|مباراه|ماتش|ترند|حاليا|اخر |الان|دلوقتي|مين رئيس|مين فاز|رمضان|عيد|مواعيد|مفتوح|فين اقرب|اقرب|الحقيقه|صحيح ان|فيلم|مسلسل|اغنيه|رياضه|بورصه|عمله|امتي|اتحدث|تحديث|اصدار|جديد").containsMatchIn(s)
    }

    /** onDone بيتنده على الـ UI thread. لو مفيش مفتاح بيرجع ok=false والنص "NO_KEY". */
    fun ask(
        ctx: Context,
        question: String,
        history: List<Pair<String, String>> = emptyList(),
        onDone: (ok: Boolean, text: String) -> Unit
    ) {
        val app = ctx.applicationContext
        val main = Handler(Looper.getMainLooper())
        Thread {
            var ok = false
            var out = ""
            try {
                val k = key(app)
                if (k.isBlank()) throw IllegalStateException("NO_KEY")
                val contents = JSONArray()
                history.forEach { (role, text) ->
                    contents.put(
                        JSONObject().put("role", role)
                            .put("parts", JSONArray().put(JSONObject().put("text", text)))
                    )
                }
                contents.put(
                    JSONObject().put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", question)))
                )

                fun buildBody(search: Boolean): JSONObject {
                    val body = JSONObject()
                        .put(
                            "systemInstruction",
                            JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt(app))))
                        )
                        .put("contents", contents)
                    if (search) body.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
                    return body
                }

                fun post(search: Boolean, mdl: String = model(app)): Pair<Int, String> {
                    val url = URL("https://generativelanguage.googleapis.com/v1beta/models/" + mdl + ":generateContent")
                    val c = url.openConnection() as HttpURLConnection
                    c.requestMethod = "POST"
                    c.connectTimeout = 10000
                    c.readTimeout = if (search) 20000 else if (mdl == FALLBACK_MODEL) 30000 else 22000
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json")
                    c.setRequestProperty("x-goog-api-key", k)
                    c.outputStream.use { it.write(buildBody(search).toString().toByteArray(Charsets.UTF_8)) }
                    val code = c.responseCode
                    val stream = if (code in 200..299) c.inputStream else c.errorStream
                    return Pair(code, stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: "")
                }

                // نجرّب مع البحث في جوجل (للجو والأخبار)، ولو اترفض نسأل من غيره
                var (code, txt) = try {
                    if (needsSearch(question)) {
                        try {
                            post(true)
                        } catch (e: Exception) {
                            Pair(0, "")
                        }
                    } else {
                        post(false)
                    }
                } catch (e: Exception) {
                    Pair(-1, e.javaClass.simpleName)
                }
                if (code !in 200..299 && needsSearch(question)) {
                    val second = post(false)
                    code = second.first
                    txt = second.second
                }
                // لو الموديل الأقوى مرفوض على مفتاحك، نرجع للموديل الخفيف تلقائيًا
                if (code !in 200..299 && model(app) != FALLBACK_MODEL) {
                    try {
                        val third = post(false, FALLBACK_MODEL)
                        if (third.first in 200..299) { code = third.first; txt = third.second }
                    } catch (e: Exception) {
                        if (code == -1) txt = e.javaClass.simpleName
                    }
                }
                if (code !in 200..299) {
                    val msg = try {
                        JSONObject(txt).getJSONObject("error").getString("message")
                    } catch (e: Exception) {
                        txt.take(200)
                    }
                    throw RuntimeException("HTTP " + code + ": " + msg)
                }
                val parts = JSONObject(txt).getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts")
                val sb = StringBuilder()
                for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text"))
                out = sb.toString().trim()
                ok = out.isNotEmpty()
                if (!ok) out = "ما جاليش رد."
            } catch (e: Exception) {
                val m = e.message ?: ""
                out = when {
                    m == "NO_KEY" -> "NO_KEY"
                    m.startsWith("HTTP 429") -> "وصلتي للحد المسموح من جوجل دلوقتي. جرّبي بعد دقيقة، أو غيّري المفتاح."
                    m.startsWith("HTTP 403") || m.startsWith("HTTP 401") || m.contains("API key", true) -> "مفتاح جوجل مش شغال أو مش مسموح له. اعملي مفتاح جديد من الإعدادات."
                    m.startsWith("HTTP 400") -> "جوجل رفض الطلب. تأكدي من المفتاح في الإعدادات."
                    m.startsWith("HTTP 404") -> "الموديل ده مش متاح لمفتاحك. غيّريه من الإعدادات."
                    m.startsWith("HTTP -1") && (m.contains("UnknownHost") || m.contains("ConnectException")) -> "مفيش نت دلوقتي. اتأكدي من الاتصال."
                    m.startsWith("HTTP -1") -> "جوجل اتأخر في الرد. جرّبي تاني، أو غيّري الموديل لخفيف من الإعدادات."
                    m.startsWith("HTTP 5") -> "خدمة جوجل مشغولة دلوقتي. جرّبي تاني."
                    e is java.net.UnknownHostException || e is java.net.ConnectException -> "مفيش نت دلوقتي. اتأكدي من الاتصال."
                    e is java.net.SocketTimeoutException -> "جوجل اتأخر في الرد. جرّبي تاني."
                    else -> "حصلت مشكلة: " + m.take(120)
                }
            }
            main.post { onDone(ok, out) }
        }.start()
    }
}

/** إجابات بسيطة من غير إنترنت ولا مفتاح: الوقت والتاريخ ومهام وتقويم النهاردة وبكرة. */
object LocalAnswers {
    private fun dayStart(offset: Int): Long {
        val c = java.util.Calendar.getInstance()
        c.add(java.util.Calendar.DAY_OF_YEAR, offset)
        c.set(java.util.Calendar.HOUR_OF_DAY, 0)
        c.set(java.util.Calendar.MINUTE, 0)
        c.set(java.util.Calendar.SECOND, 0)
        c.set(java.util.Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    fun tryAnswer(ctx: Context, q: String): String? {
        val s = Parser.normLoose(q)
        val now = System.currentTimeMillis()
        val daySay = Regex("النهارد|اليوم|بكر")
        if (Regex("عندي|جدول|مواعيد|مهام|ورايا|هعمل|اجتماع").containsMatchIn(s) && daySay.containsMatchIn(s)) {
            val off = if (Regex("بكر[هاي]").containsMatchIn(s)) 1 else 0
            val from = dayStart(off)
            val to = from + 86400000L
            val tasks = TaskStore.all(ctx).filter { !it.done && it.at >= from && it.at < to }.sortedBy { it.at }
            val events = CalendarReader.between(ctx, if (off == 0) now else from, to)
            val label = if (off == 0) "النهاردة" else "بكرة"
            val parts = ArrayList<String>()
            tasks.forEach { parts.add(Fmt.spoken(it.at) + ": " + it.title) }
            events.forEach { parts.add((if (it.allDay) "طول اليوم" else Fmt.spoken(it.start)) + ": " + it.title + " (تقويم)") }
            val noCal = ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED
            if (parts.isEmpty()) {
                return "مفيش حاجة عندك " + label + "." + (if (noCal) " ومقدرش أشوف التقويم من غير صلاحية." else "")
            }
            return "عندك " + label + " " + parts.size + " حاجات. " + parts.joinToString(". ") + "."
        }
        if (!Regex("ضهر|ظهر|عصر|مغرب|فجر|عشاء|اذان|صلاه|ميعاد|موعد").containsMatchIn(s) &&
            Regex("الساعه\\s*(?:كام|دلوقتي|الان)|كام الساعه|الوقت كام").containsMatchIn(s)) {
            return "دلوقتي " + Fmt.spoken(now) + "."
        }
        if (Regex("(?:مميزاتك|ايه مميزاتك|بتعمل ايه|تقدر تعمل ايه|ايه اللي تقدر|ايه اللي بتعمله|عايز ايه منك|اوامرك|ازاي استخدمك)").containsMatchIn(s)) {
            return "أنا سفيان. أقدر أرن على الناس وأبعتلهم واتساب، وأفتح محادثات وتطبيقات، وأقراكي الرسايل اللي بتوصلك، " +
                "وأظبطلك المنبهات والتذكيرات، وأنظّم يومك بأذكار الصباح والمساء والقرآن، وأتابع عاداتك ومصروفاتك، " +
                "وأجهّزلك خطة مذاكرة، وأجاوب على أسئلتك وأبحث في جوجل، وأقولك الطقس وجدول يومك. قولي «سفيان» الأول وبعدين اطلبي."
        }
        if (Regex("تاريخ|انهي يوم|النهارده ايه|اليوم ايه|النهارده كام").containsMatchIn(s)) {
            return "النهاردة " + Fmt.dateLong(now) + "."
        }
        return null
    }
}
