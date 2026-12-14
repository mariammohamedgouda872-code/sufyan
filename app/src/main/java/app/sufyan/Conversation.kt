package app.sufyan

import java.util.Calendar
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.speech.SpeechRecognizer
import android.telecom.TelecomManager

/**
 * وضع المحادثة: سفيان بيسمعك، بيرد بصوت عالي، وبيسمعك تاني، لحد ما تقولي "خلاص" أو يعدي 3 دقايق من غير كلام.
 * بيشتغل حتى والشاشة مقفولة، وبينفذ: اتصال مباشر، إرسال واتساب، تسجيل أرقام، مواعيد، وأسئلة لجوجل.
 */
class ConversationService : Service() {

    companion object {
        const val CH = "sufyan_conv"
        const val NID = 4400
        const val ACT_STOP = "app.sufyan.STOP_CONV"
        private const val IDLE_MS = 12 * 60 * 60 * 1000L

        @Volatile
        var running = false

        fun start(ctx: Context) {
            if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
            try {
                ctx.startForegroundService(Intent(ctx, ConversationService::class.java))
            } catch (e: Exception) {
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, ConversationService::class.java))
        }
    }

    private enum class Mode { NORMAL, CONFIRM_WA, ASK_MSG, ASK_NUMBER, ASK_WHO, ASK_TIME, ASK_WAKE, ASK_SLEEP }

    private val handler = Handler(Looper.getMainLooper())
    private var speaker: Speaker? = null
    private var recognizer: SpeechRecognizer? = null
    private var wake: PowerManager.WakeLock? = null
    private var lastHeard = 0L
    private var errors = 0
    private var sayToken = 0
    private var mode = Mode.NORMAL
    private val history = ArrayList<Pair<String, String>>()

    // حالة الطلب اللي مستني معلومة ناقصة
    private var pKind = ""
    private var pName = ""
    private var pPhone = ""
    private var pMsg = ""
    private var pParsed: Parsed? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (running) return START_NOT_STICKY
        running = true
        startAsForeground()
        wake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sufyan:conv").apply { acquire(12 * 60 * 60 * 1000L) }
        speaker = Speaker(this)
        lastHeard = System.currentTimeMillis()
        listen()  // ساكت لحد ما تنادي «سفيان»
        return START_NOT_STICKY
    }

    /** بيكتب في الإشعار آخر حاجة سمعها وفهمها، عشان نعرف نصلّح لو حصل لخبطة. */
    private fun note(text: String) {
        try {
            val stop = PendingIntent.getBroadcast(
                this, 31, Intent(this, ActionReceiver::class.java).setAction(ACT_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = Notification.Builder(this, CH)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("سفيان سامعك")
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .addAction(Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_pause), "إيقاف", stop).build())
                .build()
            getSystemService(NotificationManager::class.java).notify(NID, n)
        } catch (e: Exception) {
        }
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "المحادثة مع سفيان", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getBroadcast(
            this, 31, Intent(this, ActionReceiver::class.java).setAction(ACT_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("سفيان سامعك")
            .setContentText("نادي «سفيان» وقولي أمرك. قولي «سفيان خلاص» عشان أقفل")
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_pause), "إيقاف", stop).build())
            .build()
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NID, n)
        }
    }

    /* ---------- كلام وسمع ---------- */

    private fun say(text: String, then: (() -> Unit)? = null) {
        muteBeeps(false)
        val token = ++sayToken
        var fired = false
        val fire = {
            if (!fired && token == sayToken && running) {
                fired = true
                then?.invoke()
            }
        }
        speaker?.say(text, AudioAttributes.USAGE_ASSISTANT) { handler.post { fire() } }
        // لو الصوت العربي مش منزّل أو التنطق وقف، منفضلش مستنيين للأبد
        handler.postDelayed({ fire() }, 6000L + text.length * 110L)
    }

    private var wd: Runnable? = null
    private var muted = false

    /** بنكتم صوت «بيب» بتاع بدء التسجيل وإحنا بنسمع، ونرجّعه قبل ما سفيان يتكلم. */
    private fun muteBeeps(on: Boolean) {
        if (muted == on) return
        val am = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val dir = if (on) android.media.AudioManager.ADJUST_MUTE else android.media.AudioManager.ADJUST_UNMUTE
        val streams = mutableListOf(android.media.AudioManager.STREAM_NOTIFICATION, android.media.AudioManager.STREAM_SYSTEM)
        for (st in streams) {
            try { am.adjustStreamVolume(st, dir, 0) } catch (e: Exception) {}
        }
        muted = on
    }

    private fun clearWd() {
        wd?.let { handler.removeCallbacks(it) }
        wd = null
    }

    private fun dropRecognizer() {
        clearWd()
        try { recognizer?.destroy() } catch (e: Exception) {}
        recognizer = null
    }

    private fun listen() {
        if (!running) return
        if (System.currentTimeMillis() - lastHeard > IDLE_MS) {
            say("هقفل المحادثة دلوقتي. دوس على الزرار لما تحتاجني.") { stopSelf() }
            return
        }
        if (mode == Mode.NORMAL && chain.isNotEmpty()) {
            val nxt = chain.removeFirst()
            awakeUntil = System.currentTimeMillis() + 20000
            handler.postDelayed({ handle(nxt) }, 300)
            return
        }
        try {
            // بنستخدم نفس المتعرّف كل مرة (أخف بكتير من إنشاء واحد جديد)، ونعمل واحد جديد بس لو حصل تعليق
            val r = recognizer ?: createRecognizer(this).also { nr ->
                nr.setRecognitionListener(object : SimpleListener() {
                    override fun onResults(results: Bundle?) {
                        clearWd()
                        val t = results.allResults().firstOrNull()
                        if (t.isNullOrBlank()) {
                            handler.postDelayed({ listen() }, 150)
                            return
                        }
                        errors = 0
                        handle(t)
                    }

                    override fun onError(error: Int) {
                        clearWd()
                        when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                                errors = 0
                                handler.postDelayed({ listen() }, 150)
                            }
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> stopSelf()
                            else -> {
                                errors++
                                dropRecognizer()
                                if (errors >= 8) {
                                    say("الصوت مش شغال دلوقتي. هقفل المحادثة.") { stopSelf() }
                                } else {
                                    handler.postDelayed({ listen() }, if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1000 else 1200)
                                }
                            }
                        }
                    }
                })
                recognizer = nr
            }
            // لو المتعرّف سكت ومرجعش ولا نتيجة ولا خطأ، نعيد تشغيله بدل ما نعلق
            val w = Runnable {
                wd = null
                dropRecognizer()
                if (running) listen()
            }
            wd = w
            handler.postDelayed(w, 15000)
            muteBeeps(true)
            r.startListening(recognizerIntent())
        } catch (e: Exception) {
            errors++
            dropRecognizer()
            if (errors >= 8) stopSelf() else handler.postDelayed({ listen() }, 1500)
        }
    }

    private fun reply(text: String) = say(text) { listen() }

    /* ---------- فهم الأوامر ---------- */

    private var awakeUntil = 0L
    private var numTries = 0
    private val chain = ArrayDeque<String>()
    private var wakeMin = 6 * 60
    private fun lev(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]; d[0] = i
            for (j in 1..b.length) {
                val t = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = t
            }
        }
        return d[b.length]
    }

    /** بيقبل نُطق قريب من «سفيان» عشان التعرف ما يضيّعش النداء. */
    private fun isName(tok: String): Boolean {
        val t = tok.trim('،', ',', '.', '؟', '?', '!').lowercase()
        if (t.length !in 3..8) return false
        if (t.startsWith("يا") && t.length > 4) return isName(t.substring(2))
        return listOf("سفيان", "سوفيان", "sufyan", "sufian", "sofian").any { lev(t, it) <= 1 }
    }

    private val nameRe = Regex("(?:يا\\s+)?(?:سفيان|سفين|سوفيان|سفيآن|sufyan|sufian|sofian)", RegexOption.IGNORE_CASE)

    private fun handle(input: String) {
        var raw = input
        note("سمعت: " + input)
        if (Wa.scrolling) {
            // وإحنا بنقلّب، بنسمع كلمة الإيقاف بس (عشان صوت الفيديو ما يتفهمش أوامر)
            if (Regex("وقف|وقفي|كفايه|كفاية|اقف|ستوب|stop|خلاص").containsMatchIn(Parser.normLoose(input))) {
                Wa.stopScroll()
                reply("وقفت.")
            } else {
                handler.postDelayed({ listen() }, 200)
            }
            return
        }
        if (mode == Mode.NORMAL) {
            val now = System.currentTimeMillis()
            val loose = Parser.normLoose(input)
            val called = nameRe.containsMatchIn(loose) || loose.split(Regex("\\s+")).any { isName(it) }
            if (!called && now > awakeUntil) {
                // مش بيتكلم غير لما تنادي عليه
                note("سمعت: «" + input + "» وتجاهلته لأنك ما قلتيش «سفيان».")
                handler.postDelayed({ listen() }, 200)
                return
            }
            lastHeard = now
            awakeUntil = now + 20000
            if (called) raw = loose.replace(nameRe, " ").split(Regex("\\s+")).filter { !isName(it) }.joinToString(" ").trim()
            if (raw.isBlank()) {
                say("أيوه؟") { listen() }
                return
            }
            // سلسلة أوامر: «... وبعدين ...»
            val parts = raw.split(Regex("\\s+(?:وبعدين|وبعد كده|بعد كده|وبعدها|ثم)\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size >= 2) {
                chain.clear()
                parts.drop(1).forEach { chain.addLast(it) }
                raw = parts[0]
            }
        } else lastHeard = System.currentTimeMillis()
        when (mode) {
            Mode.CONFIRM_WA -> {
                if (Parser.isNo(raw)) {
                    mode = Mode.NORMAL
                    reply("تمام، الغيت الرسالة.")
                } else if (Parser.isYes(raw)) {
                    mode = Mode.NORMAL
                    sendWa()
                } else {
                    reply("قول ابعت أو لا.")
                }
                return
            }
            Mode.ASK_MSG -> {
                if (Parser.isNo(raw) || Parser.isStop(raw)) {
                    mode = Mode.NORMAL
                    reply("تمام، الغيت.")
                    return
                }
                pMsg = raw.trim()
                confirmWa()
                return
            }
            Mode.ASK_NUMBER -> {
                val ph = Parser.findPhone(raw)
                if (ph != null) {
                    if (pName.isNotEmpty()) ContactBook.upsert(this, pName, ph)
                    pPhone = ph
                    mode = Mode.NORMAL
                    continuePending()
                } else if (Parser.isNo(raw) || Parser.isStop(raw)) {
                    mode = Mode.NORMAL
                    reply("تمام، الغيت.")
                } else {
                    if (++numTries >= 2) {
                        mode = Mode.NORMAL
                        reply("مش قادر أفهم الرقم. سجّليه من زرار الأسماء في التطبيق.")
                    } else reply("ما فهمتش الرقم. قوليه رقم رقم، أو قولي لا.")
                }
                return
            }
            Mode.ASK_WHO -> {
                if (Parser.isNo(raw) || Parser.isStop(raw)) {
                    mode = Mode.NORMAL
                    reply("تمام، الغيت.")
                    return
                }
                pName = raw.trim().trimEnd('.', '،', '؟', '?')
                pPhone = ContactBook.phoneFor(this, pName) ?: ""
                mode = Mode.NORMAL
                continuePending()
                return
            }
            Mode.ASK_TIME -> {
                val base = pParsed
                mode = Mode.NORMAL
                val p2 = Parser.parse(raw, { ContactBook.phoneFor(this, it) })
                if (base != null && p2.timeFound) saveTask(base.copy(at = p2.at, timeFound = true))
                else reply("مفهمتش الميعاد. قول المهمة تاني مع الساعة.")
                return
            }
            Mode.ASK_WAKE -> {
                if (Parser.isNo(raw) || Parser.isStop(raw)) { mode = Mode.NORMAL; reply("تمام، الغيت."); return }
                val m = timeOfDay(raw)
                if (m == null) { reply("ما فهمتش. قوليلي الساعة كام بتصحي، زي: ست الصبح.") } else {
                    wakeMin = m
                    mode = Mode.ASK_SLEEP
                    reply("وبتنامي الساعة كام؟")
                }
                return
            }
            Mode.ASK_SLEEP -> {
                if (Parser.isNo(raw) || Parser.isStop(raw)) { mode = Mode.NORMAL; reply("تمام، الغيت."); return }
                val m = timeOfDay(raw)
                if (m == null) { reply("ما فهمتش. قوليلي الساعة كام بتنامي، زي: إحدى عشر بالليل.") } else {
                    mode = Mode.NORMAL
                    Routine.apply(this, wakeMin, m)
                    reply("تمام، نظمت يومك. " + Routine.summary(this) + ". وهتتكرر كل يوم من غير ما تعمليها تاني.")
                }
                return
            }
            Mode.NORMAL -> {}
        }

        if (Parser.isStop(raw)) {
            say("حاضر. مع السلامة.") { stopSelf() }
            return
        }
        Parser.parseContact(raw)?.let { (name, phone) ->
            ContactBook.upsert(this, name, phone)
            reply("سجلت رقم $name.")
            return
        }
        if (Regex("سكرين\\s*شوت|سكرينشوت|لقطه\\s*(?:ل)?(?:ل)?شاشه|صور\\s*(?:ال)?شاشه|screenshot", RegexOption.IGNORE_CASE).containsMatchIn(Parser.normLoose(raw))) {
            when {
                !Wa.enabled() -> reply("محتاج تفعّلي سفيان من إمكانية الوصول عشان أصوّر الشاشة.")
                Wa.isLocked(this) -> reply("الموبايل مقفول. افتحيه الأول وأنا أصوّر.")
                else -> say("حاضر.") {
                    handler.postDelayed({
                        val ok = Wa.screenshot()
                        if (!ok) reply("ما قدرتش أصوّر الشاشة على الموبايل ده.") else listen()
                    }, 700)
                }
            }
            return
        }
        if (Regex("(?:اقرا|اقري|اقرى|اسمعني|سمعني|قولي).{0,12}(?:رساله|رسايل|رسائل|مسج|الواتس|ميسج)|مين.{0,12}(?:بعتلي|بعت لي|بعت)|الرساله دي من مين|وصلني ايه").containsMatchIn(Parser.normLoose(raw))) {
            readInbox()
            return
        }
        val nr = Parser.normLoose(raw)
        if (Regex("يومي\\s*(?:ملخبط|ملغبط|مبهدل|زحمه|مش منظم)|نظم(?:لي|ي)?\\s*(?:ال)?يوم|رتب(?:لي)?\\s*(?:ال)?يوم|اظبط(?:لي)?\\s*(?:ال)?يوم|روتين\\s*يومي").containsMatchIn(nr)) {
            mode = Mode.ASK_WAKE
            reply("حاضر، هنظم يومك بأذكار الصباح والمساء والقرآن. بتصحي الساعة كام؟")
            return
        }
        if (Regex("(?:الغي|الغى|شيل|وقف).{0,6}(?:الروتين|الاذكار|الورد)").containsMatchIn(nr)) {
            Routine.clear(this)
            reply("الغيت الروتين اليومي.")
            return
        }
        Regex("^(?:امسح|امسحي)\\s*سجل\\s*(?:ال)?محادثات").containsMatchIn(Parser.normLoose(raw)).let { if (it) { ChatLog.clearHistoryOnly(this); history.clear(); reply("مسحت سجل المحادثات."); return } }
        if (Regex("^سجل\\s*(?:ال)?محادثات|اخر\\s*(?:اسئله|ما سالت)").containsMatchIn(Parser.normLoose(raw))) {
            val l = ChatLog.all(this).takeLast(3).reversed()
            reply(if (l.isEmpty()) "السجل فاضي." else "آخر أسئلتك: " + l.joinToString(". ") { it.second })
            return
        }
        if (tryMedia(raw)) return
        Extras2.handle(this, raw)?.let { reply(it); return }
        Study.handle(this, raw)?.let { reply(it); return }
        Brain.whatIf(this, raw)?.let { reply(it); return }
        Brain.notes(this, raw)?.let { reply(it); return }
        if (Regex("(?:اللي علي الشاشه|الشاشه دي|الشاشه)").containsMatchIn(Parser.normLoose(raw)) &&
            Regex("لخص|اشرح|فهمني|ساعدني|رد|ايه|اقرا|اقري|فيها").containsMatchIn(Parser.normLoose(raw))) { readScreen(raw); return }
        Regex("^اكتب(?:لي|ي)?\\s*رساله\\s*(.*?)\\s*(?:ل|لـ)\\s*(\\S+)(.*)$").find(Parser.normLoose(raw))?.let { cm ->
            val nm = cm.groupValues[2]
            val who = ContactBook.find(this, nm)
            val phone = who?.phone ?: Contacts.findPhone(this, nm)
            if (phone.isNullOrEmpty()) { reply("مش لاقي رقم $nm. سجّليه الأول."); return }
            if (Gemini.key(this).isBlank()) { reply("محتاج مفتاح جوجل عشان أكتب الرسالة."); return }
            val kind = cm.groupValues[1].ifBlank { "" }
            val details = cm.groupValues[3].trim()
            val prompt = "اكتب رسالة واتساب قصيرة بالعامية المصرية " + (if (kind.isNotBlank()) "من نوع $kind " else "") + "موجهة لـ ${who?.name ?: nm}. " +
                (if (details.isNotBlank()) "التفاصيل: $details. " else "") + "اكتب نص الرسالة فقط من غير أي شرح أو علامات تنصيص."
            Gemini.ask(this, prompt) { ok, text ->
                if (!running) return@ask
                if (!ok) { reply(text); return@ask }
                pKind = "wa"; pName = who?.name ?: nm; pPhone = phone; pMsg = text.trim().trim('"', '«', '»')
                mode = Mode.CONFIRM_WA
                reply("كتبت: " + pMsg + ". أبعتها؟")
            }
            return
        }
        if (tryOpen(raw)) return
        Life.handle(this, raw)?.let { reply(it); return }
        Extras.handle(this, raw)?.let { reply(it); return }
        Regex("(?:اطلب|اتصل ب|رن علي|كلم)\\s*(?:ال)?(?:اسعاف|الاسعاف|شرطه|الشرطه|مطافي|المطافي)").find(Parser.normLoose(raw))?.let {
            val t = it.value
            pKind = "call"; pMsg = ""
            when {
                t.contains("اسعاف") -> { pName = "الإسعاف"; pPhone = "123" }
                t.contains("شرط") -> { pName = "الشرطة"; pPhone = "122" }
                else -> { pName = "المطافي"; pPhone = "180" }
            }
            placeCall()
            return
        }
        var p = Parser.parse(raw, { ContactBook.phoneFor(this, it) })
        if (p.kind != "alarm" && p.phone.isEmpty()) {
            ContactBook.findIn(this, raw)?.let { who ->
                val nm = Regex("(?:^|\\s)[لب]?" + Regex.escape(who.name) + "(?=\\s|$)")
                p = p.copy(name = who.name, phone = who.phone, msg = p.msg.replace(nm, " ").replace(Regex("\\s+"), " ").trim())
            }
        }
        val reminder = p.timeFound || Parser.hasReminderWord(raw)
        note("سمعت: «" + raw + "» ← نوع: " + p.kind + "، اسم: " + p.name + "، رقم: " + (if (p.phone.isEmpty()) "مش لاقي" else "لاقي"))
        when {
            p.kind == "call" && !reminder -> {
                pKind = "call"; pName = p.name; pPhone = p.phone; pMsg = ""
                continuePending()
            }
            p.kind == "wa" && !reminder -> {
                pKind = "wa"; pName = p.name; pPhone = p.phone; pMsg = p.msg
                continuePending()
            }
            p.kind != "alarm" || reminder -> {
                if (p.timeFound) saveTask(p)
                else {
                    pParsed = p
                    mode = Mode.ASK_TIME
                    reply("الساعة كام؟")
                }
            }
            else -> answer(raw)
        }
    }

    /** بيكمّل الطلب (اتصال أو واتساب) ويسأل عن أي معلومة ناقصة. */
    private fun continuePending() {
        if (pName.isEmpty() && pPhone.isEmpty()) {
            mode = Mode.ASK_WHO
            reply(if (pKind == "call") "أكلم مين؟" else "أبعت لمين؟")
            return
        }
        if (pPhone.isEmpty()) {
            mode = Mode.ASK_NUMBER
            numTries = 0
            reply("مش لاقي رقم $pName. قولي الرقم أرقام، وأنا هسجله.")
            return
        }
        if (pKind == "call") {
            placeCall()
        } else {
            if (pMsg.isEmpty()) {
                mode = Mode.ASK_MSG
                reply("أقوله إيه؟")
            } else confirmWa()
        }
    }

    private fun confirmWa() {
        mode = Mode.NORMAL
        say("ببعت ${if (pName.isNotEmpty()) "لـ $pName" else "الرسالة"}.") { sendWa() }
    }

    /* ---------- التنفيذ ---------- */

    private fun placeCall() {
        val who = if (pName.isNotEmpty()) pName else pPhone
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            reply("محتاج صلاحية الاتصال. فعّلها من التطبيق.")
            return
        }
        val number = pPhone.replace(Regex("[^\\d+]"), "")
        OpLog.add(this, "اتصلت بـ $who")
        say("بكلم $who.") {
            try {
                getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", number, null), Bundle())
            } catch (e: Exception) {
            }
            // المكالمة هتاخد المايك، فبنقفل المحادثة
            handler.postDelayed({ stopSelf() }, 1500)
        }
    }

    private fun sendWa() {
        val phone = pPhone
        val msg = pMsg
        if (!Wa.enabled()) {
            say("خاصية الإرسال التلقائي مش مفعلة. هفتحلك المحادثة وإنتي دوسي إرسال.") {
                Wa.send(this, phone, msg) { }
                listen()
            }
            return
        }
        val wasLocked = Wa.isLocked(this)
        if (wasLocked) {
            say("الموبايل مقفول. افتحه وأنا هبعت الرسالة.") {
                Wa.promptUnlock(this)
                waitUnlock(60) { ok ->
                    if (ok) doSend(phone, msg, true)
                    else reply("مفتحتش القفل. الغيت الرسالة.")
                }
            }
        } else doSend(phone, msg, false)
    }

    private fun waitUnlock(secondsLeft: Int, done: (Boolean) -> Unit) {
        if (!running) return
        if (!Wa.isLocked(this)) {
            Wa.clearPrompts(this)
            handler.postDelayed({ done(true) }, 700)
            return
        }
        if (secondsLeft <= 0) {
            Wa.clearPrompts(this)
            done(false)
            return
        }
        handler.postDelayed({ waitUnlock(secondsLeft - 1, done) }, 1000)
    }

    private fun doSend(phone: String, msg: String, relock: Boolean) {
        if (!Settings.canDrawOverlays(this)) {
            say("محتاج صلاحية الظهور فوق التطبيقات عشان أفتح واتساب بنفسي. دلوقتي دوسي على الإشعار.") { }
        }
        Wa.send(this, phone, msg) { ok ->
            if (ok) {
                OpLog.add(this, "بعت واتساب لـ " + (if (pName.isNotEmpty()) pName else phone))
                handler.postDelayed({
                    Wa.goHome()
                    if (relock) handler.postDelayed({ Wa.lockScreen() }, 700)
                }, 800)
                reply("اتبعتت.")
            } else {
                Wa.clearPrompts(this)
                reply("ما قدرتش أدوس إرسال. الرسالة جاهزة في واتساب لو عايزة تبعتيها بإيدك.")
            }
        }
    }

    private fun saveTask(p: Parsed) {
        val t = Task(kind = p.kind, title = p.title, at = p.at, phone = p.phone, name = p.name, msg = p.msg)
        TaskStore.upsert(this, t)
        Scheduler.schedule(this, t)
        OpLog.add(this, "ضفت مهمة: " + p.title)
        val noPhone = p.kind != "alarm" && p.phone.isEmpty()
        reply(
            "تمام، ${p.title}. هفكرك ${Fmt.day(p.at)} ${Fmt.spoken(p.at)}" +
                (if (noPhone) ". بس مفيش رقم، سجّله من التطبيق." else ".")
        )
    }

    private fun answer(q: String) {
        LocalAnswers.tryAnswer(this, q)?.let {
            reply(it)
            return
        }
        if (Weather.isWeather(q)) {
            Weather.answer(this, q) { w ->
                if (!running) return@answer
                if (w != null) reply(w) else askGemini(q)
            }
            return
        }
        askGemini(q)
    }

    private val APP_ALIAS = mapOf(
        "واتساب" to "whatsapp", "واتس" to "whatsapp", "واتساب" to "whatsapp", "يوتيوب" to "youtube", "يوتوب" to "youtube", "فيسبوك" to "facebook", "فيسبك" to "facebook", "ماسنجر" to "messenger", "ميسنجر" to "messenger", "جوجل" to "google", "كلاود" to "claude", "نتفلكس" to "netflix", "زوم" to "zoom", "تويتر" to "twitter", "اكس" to "x", "لينكدان" to "linkedin", "اوبر" to "uber", "كريم" to "careem", "بنك" to "bank", "فودافون" to "vodafone", "ملاحظات" to "notes", "الملاحظات" to "notes", "الحاسبه" to "calculator", "الة حاسبه" to "calculator", "معرض" to "gallery", "المعرض" to "gallery", "الرسايل" to "messages", "رسايل" to "messages", "الهاتف" to "phone", "تليفون" to "phone", "الاتصال" to "phone", "كروم" to "chrome", "كاميرا" to "camera",
        "فيسبوك" to "facebook", "انستجرام" to "instagram", "انستا" to "instagram", "تليجرام" to "telegram",
        "جيميل" to "gmail", "خرائط" to "maps", "الخرائط" to "maps", "اعدادات" to "settings", "الاعدادات" to "settings",
        "صور" to "photos", "الصور" to "photos", "تيك توك" to "tiktok", "سناب" to "snapchat", "الحاسبه" to "calculator",
        "اله حاسبه" to "calculator", "الساعه" to "clock", "التقويم" to "calendar", "موسيقي" to "music", "سبوتيفاي" to "spotify"
    )

    private fun afterUnlock(act: () -> Unit) {
        if (Wa.isLocked(this)) {
            say("الموبايل مقفول. افتحه وأنا هفتح.") {
                Wa.promptUnlock(this)
                waitUnlock(60) { ok -> if (ok) { act(); listen() } else reply("مفتحتش القفل. الغيت.") }
            }
        } else {
            act()
            listen()
        }
    }

    /** «افتح شات أحمد» / «افتح يوتيوب». بيرجع true لو الجملة كانت أمر فتح. */
    private fun tryOpen(raw: String): Boolean {
        val s = Parser.normLoose(raw).trim()
        val m = Regex("^(?:لو سمحت\\s+)?(?:افتح|افتحي|افتحلي|شغل|شغلي|روح(?:\\s+(?:علي|على))?)\\s+(.+)$").find(s) ?: return false
        val target = m.groupValues[1].trim().replace(Regex("^(?:تطبيق|برنامج|اب|ابلكيشن|app)\\s+(?:ال)?"), "").trim()
        val chat = Regex("^(?:ال)?(?:شات|محادثه|محادثة|دردشه|واتس(?:اب)?)\\s*(?:مع|بتاع|بتاعه|ل|لـ)?\\s*(.*)$").find(target)
        if (chat != null && (chat.groupValues[1].isNotBlank())) {
            val nm = chat.groupValues[1].trim()
            val who = ContactBook.find(this, nm) ?: ContactBook.findIn(this, nm)
            val phone = who?.phone ?: Contacts.findPhone(this, nm)
            if (phone.isNullOrEmpty()) {
                reply("مش لاقي رقم $nm. سجّليه الأول وقولي «سجل رقم $nm» ومعاه الرقم.")
            } else {
                say("بفتح محادثة ${who?.name ?: nm}.") { afterUnlock { Wa.openChat(this, phone) } }
            }
            return true
        }
        val bare = target.removePrefix("ال").replace(" ", "")
        val key = APP_ALIAS[target] ?: APP_ALIAS[bare] ?: APP_ALIAS[target.removePrefix("ال")] ?: bare
        val pm = packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val hit = apps.firstOrNull { it.loadLabel(pm).toString().let { l -> l.equals(key, true) } }
            ?: apps.firstOrNull { it.activityInfo.packageName.lowercase().contains(key.lowercase().replace(" ", "")) && key.length >= 4 }
            ?: apps.firstOrNull { it.loadLabel(pm).toString().lowercase().contains(key.lowercase()) || Parser.normLoose(it.loadLabel(pm).toString()).contains(key) }
        if (hit == null) {
            reply("مش لاقي تطبيق اسمه $target.")
            return true
        }
        val launch = pm.getLaunchIntentForPackage(hit.activityInfo.packageName)
        if (launch == null) { reply("مقدرتش أفتحه."); return true }
        say("بفتح " + hit.loadLabel(pm) + ".") {
            afterUnlock {
                try { startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
            }
        }
        return true
    }

    /** بيطلّع الساعة (بالدقايق من أول اليوم) من جملة زي «ستة الصبح». */
    private fun timeOfDay(raw: String): Int? {
        val p = Parser.parse(raw, { null }, System.currentTimeMillis())
        if (!p.timeFound) return null
        val c = Calendar.getInstance().apply { timeInMillis = p.at }
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    }

    private val SOCIAL = mapOf(
        "يوتيوب" to "com.google.android.youtube", "يوتوب" to "com.google.android.youtube",
        "فيسبوك" to "com.facebook.katana", "فيس" to "com.facebook.katana", "انستجرام" to "com.instagram.android",
        "انستا" to "com.instagram.android", "تيك توك" to "com.zhiliaoapp.musically", "تويتر" to "com.twitter.android", "اكس" to "com.twitter.android"
    )

    /** «ابحث عن كذا في اليوتيوب» و«قلّب في الفيس». */
    private fun tryMedia(raw: String): Boolean {
        val s = Parser.normLoose(raw).trim()
        var srch = Regex("^(?:افتح|افتحي|شغل)\\s*(?:تطبيق\\s*)?(?:ال)?(يوتيوب|يوتوب|فيسبوك|فيس|جوجل|انستجرام)\\s*(?:و|وبعدين|وبعد كده)?\\s*(?:ابحث|ابحثي|دور|دوري)\\s*(?:عن|علي|على)?\\s*(.+)$").find(s)
            ?.let { Triple(it.groupValues[2], it.groupValues[1], 0) }
        if (srch == null) srch = Regex("^(?:ابحث|ابحثي|دور|دوري)\\s*(?:في|علي|ع)\\s*(?:ال)?(يوتيوب|يوتوب|فيسبوك|فيس|جوجل|انستجرام)\\s*(?:عن|علي|على)\\s*(.+)$").find(s)
            ?.let { Triple(it.groupValues[2], it.groupValues[1], 0) }
        if (srch == null) srch = Regex("^(?:ابحث|ابحثي|دور|دوري)\\s*(?:عن|علي|على)?\\s*(.+?)\\s+(?:في|علي|ع)\\s*(?:ال)?(يوتيوب|يوتوب|فيسبوك|فيس|جوجل|انستجرام)$").find(s)
            ?.let { Triple(it.groupValues[1], it.groupValues[2], 0) }
        if (srch != null) {
            val q = srch.first.trim()
            val where = srch.second
            val enc = java.net.URLEncoder.encode(q, "UTF-8")
            val url = when {
                where.startsWith("يو") -> "https://www.youtube.com/results?search_query=$enc"
                where.startsWith("جوجل") -> "https://www.google.com/search?q=$enc"
                where.startsWith("انست") -> "https://www.instagram.com/explore/search/keyword/?q=$enc"
                else -> "https://www.facebook.com/search/top?q=$enc"
            }
            say("بدوّر على $q في $where.") {
                afterUnlock {
                    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
                }
            }
            return true
        }
        val open2 = Regex("^(?:افتح|افتحي|شغل)\\s*(?:تطبيق\\s*)?(?:ال)?(فيسبوك|فيس|يوتيوب|يوتوب|انستجرام|انستا|تيك توك|تويتر|اكس)\\s*(?:و|وبعدين|وبعد كده)?\\s*(?:قلب|قلبي|اسكرول|سكرول|اسكرولي|تصفح|تصفحي)(?:\\s.*)?$").find(s)
        val sc = Regex("^(?:قلب|قلبي|اسكرول|سكرول|اسكرولي|تصفح|تصفحي)(?:\\s*(?:في|علي|ع))?\\s*(?:ال)?(فيسبوك|فيس|يوتيوب|يوتوب|انستجرام|انستا|تيك توك|تويتر|اكس)?\\s*$").find(s) ?: open2 ?: return false
        if (!Wa.enabled()) { reply("محتاج تفعّلي سفيان من إمكانية الوصول عشان أقلّب."); return true }
        val app = sc.groupValues[1]
        val pkg = SOCIAL[app]
        say(if (app.isNotEmpty()) "بقلّب في $app. قولي وقف لما تحبي." else "بقلّب. قولي وقف لما تحبي.") {
            afterUnlock {
                if (pkg != null) {
                    packageManager.getLaunchIntentForPackage(pkg)?.let { try { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {} }
                }
                handler.postDelayed({ Wa.startScroll() }, if (pkg != null) 3500 else 500)
            }
        }
        return true
    }

    private fun readScreen(question: String) {
        if (!Wa.enabled()) { reply("محتاج تفعّلي سفيان من إمكانية الوصول عشان أشوف الشاشة."); return }
        if (Wa.isLocked(this)) { reply("الموبايل مقفول. افتحيه وافتحي اللي عايزاني أشوفه."); return }
        val txt = Wa.service?.screenText()
        if (txt.isNullOrBlank()) { reply("مش شايف نص على الشاشة دي. جرّبي من تطبيق تاني."); return }
        val q = Parser.normLoose(question)
        if (Regex("^اقرا|^اقري").containsMatchIn(q)) { reply(txt.take(700)); return }
        if (Gemini.key(this).isBlank()) { reply("محتاج مفتاح جوجل عشان أفهم الشاشة. ودي اللي مكتوب: " + txt.take(400)); return }
        Gemini.ask(this, "ده نص ظاهر دلوقتي على شاشة موبايلي:\n\"\"\"\n" + txt + "\n\"\"\"\nطلبي: " + question + "\nجاوب باختصار بالعامية المصرية.") { ok, t ->
            if (running) reply(t)
        }
    }

    private fun readInbox() {
        if (!Inbox.enabled(this)) {
            reply("محتاج تفعّلي «الوصول للإشعارات» لسفيان من التطبيق عشان أقرا رسايلك.")
            return
        }
        val fresh = Inbox.unread()
        if (fresh.isEmpty()) {
            reply("مفيش رسايل جديدة وصلتلك.")
            return
        }
        val pick = fresh.takeLast(3)
        pick.forEach { it.read = true }
        val body = pick.joinToString(" ") {
            "رسالة من " + it.sender + (if (it.group.isNotEmpty()) " في " + it.group else "") + ": " + it.text + "."
        }
        val more = fresh.size - pick.size
        reply((if (pick.size > 1) "وصلك " + pick.size + " رسايل. " else "") + body + (if (more > 0) " وفي $more رسايل تانية قبلهم." else ""))
    }

    private fun askGemini(q: String) {
        if (Gemini.key(this).isBlank()) {
            reply("محتاج مفتاح جوجل عشان أجاوب. ادخله من إعدادات التطبيق.")
            return
        }
        Gemini.ask(this, q, history.toList()) { ok, text ->
            if (!running) return@ask
            if (ok) {
                ChatLog.add(this, q, text)
                history.add("user" to q)
                history.add("model" to text)
                while (history.size > 24) history.removeAt(0)
            }
            reply(text)
        }
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacksAndMessages(null)
        try {
            recognizer?.destroy()
        } catch (e: Exception) {
        }
        speaker?.shutdown()
        try {
            muteBeeps(false)
            wake?.let { if (it.isHeld) it.release() }
        } catch (e: Exception) {
        }
        super.onDestroy()
    }
}
