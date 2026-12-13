package app.sufyan

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.SpeechRecognizer
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Calendar

class MainActivity : Activity() {
    private lateinit var dateText: TextView
    private lateinit var banner: LinearLayout
    private lateinit var listBox: LinearLayout
    private lateinit var input: EditText
    private lateinit var micBtn: Button
    private var recognizer: SpeechRecognizer? = null
    private var speaker: Speaker? = null
    private val ui = Handler(Looper.getMainLooper())
    private val tickRun = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, 30000)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun round(fill: Int, r: Int, stroke: Int = 0): GradientDrawable = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(r).toFloat()
        if (stroke != 0) setStroke(dp(1), stroke)
    }

    private fun pill(text: String, fill: Int, textColor: Int, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 14f
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(14), dp(8), dp(14), dp(8))
        setTextColor(textColor)
        background = round(fill, 12)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { marginEnd = dp(8) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE, android.view.WindowManager.LayoutParams.FLAG_SECURE)
        speaker = Speaker(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(getColor(R.color.bg))
        }

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(8))
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        dateText = TextView(this).apply {
            setTextColor(getColor(R.color.muted))
            textSize = 14f
        }
        titles.addView(dateText)
        titles.addView(TextView(this).apply {
            text = "سفيان"
            textSize = 34f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.ink))
        })
        head.addView(titles, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(pill("التقويم", getColor(R.color.surface), getColor(R.color.ink)) { startActivity(Intent(this, PlannerActivity::class.java)) })
        head.addView(pill("الأسماء", getColor(R.color.surface), getColor(R.color.ink)) { openBook() })
        head.addView(pill("الإعدادات", getColor(R.color.surface), getColor(R.color.ink)) { openSettings() })
        root.addView(head)

        val talk = pill("🎙  ابدأ المحادثة مع سفيان", getColor(R.color.accent), getColor(R.color.surface)) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) requestPerms()
            else {
                ConversationService.start(this)
                Toast.makeText(this, "سفيان سامعك. قول «خلاص» عشان يقفل.", Toast.LENGTH_SHORT).show()
            }
        }.apply {
            textSize = 18f
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { setMargins(dp(16), dp(4), dp(16), dp(8)) }
        }
        root.addView(talk)
        val faith = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(16), 0, dp(16), dp(8))
        }
        fun openUrl(u: String) {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) }
            catch (e: Exception) { Toast.makeText(this, "مقدرتش أفتح الرابط.", Toast.LENGTH_SHORT).show() }
        }
        faith.addView(pill("📖 القرآن الكريم", getColor(R.color.surface), getColor(R.color.ink)) { openUrl("https://quran.com/ar") },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        faith.addView(pill("🤲 الأذكار", getColor(R.color.surface), getColor(R.color.ink)) { openUrl("https://www.hisnmuslim.com/") },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(faith)

        val bubble = pill(if (BubbleService.enabled(this)) "🎙 فقاعة المايك: شغالة (اضغطي للإيقاف)" else "🎙 شغّلي فقاعة المايك فوق التطبيقات",
            getColor(R.color.surface), getColor(R.color.ink)) {}
        bubble.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)))
            } else {
                val on = !BubbleService.enabled(this)
                BubbleService.setEnabled(this, on)
                bubble.text = if (on) "🎙 فقاعة المايك: شغالة (اضغطي للإيقاف)" else "🎙 شغّلي فقاعة المايك فوق التطبيقات"
            }
        }
        root.addView(bubble, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { setMargins(dp(16), 0, dp(16), dp(8)) })

        banner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), 0)
        }
        root.addView(banner)

        listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(16))
        }
        root.addView(ScrollView(this).apply { addView(listBox) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(getColor(R.color.bg))
        }
        input = EditText(this).apply {
            hint = "اكتب أو قول: فكرني الساعة 7 اكلم أحمد"
            textSize = 16f
            maxLines = 3
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_SEND
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = round(getColor(R.color.surface), 26, getColor(R.color.line))
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    submit(text.toString())
                    true
                } else false
            }
        }
        micBtn = pill("🎤", getColor(R.color.accent), getColor(R.color.surface)) { startListening() }.apply {
            textSize = 20f
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginEnd = dp(8) }
        }
        val send = pill("ابعت", getColor(R.color.accent), getColor(R.color.surface)) { submit(input.text.toString()) }
        bar.addView(micBtn)
        bar.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        bar.addView(send)
        root.addView(bar)

        setContentView(root)
        root.padForSystemBars()
        requestPerms()
    }

    override fun onResume() {
        super.onResume()
        if (AppLock.needsUnlock(this)) AppLock.prompt(this, findViewById(android.R.id.content)) { }
        updateBanner()
        ui.removeCallbacks(tickRun)
        ui.post(tickRun)
        // لو كان في منبه مفوّت من قبل إعادة التشغيل، نتأكد إن كله متجدول
        Scheduler.rescheduleAll(this)
    }

    override fun onPause() {
        AppLock.onLeave()
        ui.removeCallbacks(tickRun)
        super.onPause()
    }

    override fun onDestroy() {
        try {
            recognizer?.destroy()
        } catch (e: Exception) {
        }
        speaker?.shutdown()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        updateBanner()
        refresh()
    }

    /* ---------- الصلاحيات ---------- */

    private fun missingPerms(): List<String> {
        val want = ArrayList<String>()
        want.add(Manifest.permission.RECORD_AUDIO)
        want.add(Manifest.permission.READ_CONTACTS)
        want.add(Manifest.permission.READ_CALENDAR)
        want.add(Manifest.permission.CALL_PHONE)
        if (Build.VERSION.SDK_INT >= 33) want.add(Manifest.permission.POST_NOTIFICATIONS)
        return want.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
    }

    private fun requestPerms() {
        val m = missingPerms()
        if (m.isNotEmpty()) requestPermissions(m.toTypedArray(), 11)
    }

    private fun updateBanner() {
        banner.removeAllViews()
        fun add(text: String, onClick: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = round(getColor(R.color.surface), 14, getColor(R.color.alarm))
            }
            row.addView(TextView(this).apply {
                this.text = text
                setTextColor(getColor(R.color.ink))
                textSize = 14f
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(pill("فعّل", getColor(R.color.alarm), getColor(R.color.surface)) { onClick() })
            banner.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(8) })
        }
        if (Build.VERSION.SDK_INT >= 34) {
            val nm = getSystemService(NotificationManager::class.java)
            if (!nm.canUseFullScreenIntent()) {
                add("عشان المنبه يظهر ويتكلم والموبايل مقفول") {
                    startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + packageName)))
                }
            }
        }
        if (missingPerms().isNotEmpty()) {
            add("محتاج صلاحيات: المايك والإشعارات والتقويم وجهات الاتصال") { requestPerms() }
        }
        val pm = getSystemService(android.os.PowerManager::class.java)
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            add("أوبو وريلمي وفيفو بيقفلوا التطبيقات في الخلفية. اختار سفيان وبعدها «بدون قيود» عشان المنبه يرنّ") {
                try {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                } catch (e: Exception) {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + packageName)))
                }
            }
        }
        if (!Wa.enabled()) {
            add("عشان سفيان يدوس إرسال في واتساب بدالك: فعّل «سفيان» من إمكانية الوصول") {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        if (!Inbox.enabled(this)) {
            add("عشان سفيان يقرالك الرسايل اللي بتوصلك: فعّل «الوصول للإشعارات» لسفيان") {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }
        if (!Settings.canDrawOverlays(this)) {
            add("عشان يفتح واتساب بنفسه: فعّل «الظهور فوق التطبيقات» لسفيان") {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)))
            }
        }
        val assistant = Settings.Secure.getString(contentResolver, "assistant") ?: ""
        if (!assistant.contains(packageName)) {
            add("خلّي سفيان مساعدك الرقمي (زي Google Assistant) عشان تناديه بالضغطة الطويلة على زرار الباور حتى والموبايل مقفول") {
                try {
                    startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
                } catch (e: Exception) {
                    startActivity(Intent(Settings.ACTION_SETTINGS))
                }
            }
        }
        TalkNotification.post(this)
    }

    /* ---------- القائمة ---------- */

    private fun refresh() {
        val now = System.currentTimeMillis()
        dateText.text = Fmt.dateLong(now)
        listBox.removeAllViews()
        val all = TaskStore.all(this).sortedBy { it.at }
        val pending = all.filter { !it.done }
        val late = pending.filter { it.at < now - 45000 }
        val upcoming = pending.filter { it.at >= now - 45000 }
        val done = all.filter { it.done }.sortedByDescending { it.at }.take(5)
        val events = CalendarReader.between(this, now, now + 2 * 86400000L)

        if (all.isEmpty() && events.isEmpty()) {
            listBox.addView(TextView(this).apply {
                text = "يومك فاضي.\nاكتب تحت أو دوس على المايك وقول مثلاً:\n• فكرني الساعة 7 اكلم أحمد\n• ابعت لماما واتس اني جاي بعد ساعة\n• صحيني بكرة 6 الصبح\n• إيه الجو النهاردة؟ (سؤال لجوجل)"
                setTextColor(getColor(R.color.muted))
                textSize = 16f
                setPadding(dp(4), dp(24), dp(4), dp(24))
                setLineSpacing(0f, 1.3f)
            })
            return
        }
        section("فاتت", late)
        section("الجاي", upcoming)
        if (events.isNotEmpty()) {
            listBox.addView(header("من تقويم جوجل"))
            events.forEach { listBox.addView(eventCard(it)) }
        }
        section("خلصت", done)
    }

    private fun header(text: String) = TextView(this).apply {
        this.text = text
        textSize = 17f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(getColor(R.color.ink))
        setPadding(dp(2), dp(14), dp(2), dp(8))
    }

    private fun section(title: String, items: List<Task>) {
        if (items.isEmpty()) return
        listBox.addView(header(title))
        items.forEach { listBox.addView(taskCard(it)) }
    }

    private fun kindColor(kind: String) = getColor(
        when (kind) {
            "call" -> R.color.call
            "wa" -> R.color.wa
            else -> R.color.alarm
        }
    )

    private fun kindLabel(kind: String) = when (kind) {
        "call" -> "مكالمة"
        "wa" -> "واتساب"
        else -> "منبه"
    }

    private fun cardBox(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = round(getColor(R.color.surface), 16, getColor(R.color.line))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = dp(10) }
    }

    private fun taskCard(t: Task): View {
        val late = !t.done && t.at < System.currentTimeMillis() - 45000
        val card = cardBox().apply { alpha = if (t.done) 0.55f else 1f }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(TextView(this).apply {
            text = Fmt.time(t.at)
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.accent))
            minWidth = dp(76)
        })
        top.addView(TextView(this).apply {
            text = t.title
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.ink))
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(top)
        card.addView(TextView(this).apply {
            text = kindLabel(t.kind) + " · " + (if (t.done) "خلصت" else Fmt.day(t.at) + " · " + Fmt.rel(t.at)) +
                (if (t.kind != "alarm" && t.phone.isNotEmpty()) " · " + t.phone else "")
            textSize = 13f
            setTextColor(if (late) getColor(R.color.alarm) else kindColor(t.kind))
            setPadding(0, dp(4), 0, dp(6))
        })
        if (t.kind == "wa" && t.msg.isNotEmpty()) {
            card.addView(TextView(this).apply {
                text = "«" + t.msg + "»"
                textSize = 14f
                setTextColor(getColor(R.color.muted))
                setPadding(0, 0, 0, dp(6))
            })
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (!t.done) {
            if (t.kind == "call" && t.phone.isNotEmpty()) {
                row.addView(pill("اتصل", getColor(R.color.call), getColor(R.color.surface)) { Actions.openAction(this, t) })
            }
            if (t.kind == "wa" && t.phone.isNotEmpty()) {
                row.addView(pill("ابعت واتساب", getColor(R.color.wa), getColor(R.color.surface)) { Actions.openAction(this, t) })
            }
            row.addView(pill("تم", getColor(R.color.line), getColor(R.color.ink)) {
                Actions.done(this, t.id)
                refresh()
            })
        }
        row.addView(pill("تعديل", getColor(R.color.line), getColor(R.color.ink)) { openEditor(t, false, true) })
        card.addView(row)
        return card
    }

    private fun eventCard(e: CalEvent): View {
        val card = cardBox()
        card.addView(TextView(this).apply {
            text = e.title
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.ink))
        })
        card.addView(TextView(this).apply {
            text = Fmt.day(e.start) + (if (e.allDay) " · طول اليوم" else " · " + Fmt.time(e.start))
            textSize = 13f
            setTextColor(getColor(R.color.muted))
            setPadding(0, dp(2), 0, 0)
        })
        return card
    }

    /* ---------- الأوامر والأسئلة ---------- */

    private fun submit(textIn: String) {
        val s = textIn.trim()
        if (s.isEmpty()) return
        val p = Parser.parse(s, { name -> Contacts.findPhone(this, name) })
        if (!p.timeFound && !Parser.looksLikeTask(s, p)) {
            input.setText("")
            ask(s)
            return
        }
        input.setText("")
        openEditor(Task(kind = p.kind, title = p.title, at = p.at, phone = p.phone, name = p.name, msg = p.msg), true, p.timeFound)
    }

    private fun showAnswer(q: String, text: String) {
        speaker?.say(text)
        val tv = TextView(this).apply {
            this.text = text
            textSize = 17f
            setTextColor(getColor(R.color.ink))
            setLineSpacing(0f, 1.3f)
            setPadding(dp(22), dp(10), dp(22), dp(10))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        AlertDialog.Builder(this)
            .setTitle(q)
            .setView(ScrollView(this).apply { addView(tv) })
            .setPositiveButton("تمام") { _, _ -> speaker?.stop() }
            .show()
    }

    private fun ask(q: String) {
        LocalAnswers.tryAnswer(this, q)?.let {
            showAnswer(q, it)
            return
        }
        if (Gemini.key(this).isBlank()) {
            AlertDialog.Builder(this)
                .setTitle("محتاج مفتاح Gemini")
                .setMessage("أقدر أجاوب لوحدي على: الساعة كام، التاريخ، وعندي إيه النهاردة أو بكرة. أي سؤال تاني محتاج مفتاح Gemini من Google AI Studio (مجاني). ادخله من الإعدادات.")
                .setPositiveButton("الإعدادات") { _, _ -> openSettings() }
                .setNegativeButton("إلغاء", null)
                .show()
            return
        }
        Toast.makeText(this, "بسأل جوجل…", Toast.LENGTH_SHORT).show()
        Gemini.ask(this, q) { _, text ->
            if (!isFinishing) showAnswer(q, text)
        }
    }

    private fun startListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPerms()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "التعرف على الصوت مش متاح على الجهاز ده. اكتب بدله.", Toast.LENGTH_LONG).show()
            return
        }
        try {
            recognizer?.destroy()
            val r = createRecognizer(this)
            r.setRecognitionListener(object : SimpleListener() {
                override fun onReadyForSpeech(params: Bundle?) {
                    micBtn.text = "…"
                    input.hint = "بسمعك… اتكلم"
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    partialResults.allResults().firstOrNull()?.let { input.setText(it) }
                }

                override fun onResults(results: Bundle?) {
                    micBtn.text = "🎤"
                    input.hint = "اكتب أو قول: فكرني الساعة 7 اكلم أحمد"
                    results.allResults().firstOrNull()?.let {
                        input.setText(it)
                        submit(it)
                    }
                }

                override fun onError(error: Int) {
                    micBtn.text = "🎤"
                    input.hint = "اكتب أو قول: فكرني الساعة 7 اكلم أحمد"
                    if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        Toast.makeText(this@MainActivity, "الصوت مش شغال دلوقتي. اكتب بدله.", Toast.LENGTH_SHORT).show()
                    }
                }
            })
            recognizer = r
            r.startListening(recognizerIntent().putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
        } catch (e: Exception) {
            Toast.makeText(this, "الصوت مش شغال دلوقتي. اكتب بدله.", Toast.LENGTH_SHORT).show()
        }
    }

    /* ---------- شاشة التأكيد والتعديل ---------- */

    private fun openEditor(t: Task, isNew: Boolean, timeFound: Boolean) {
        val cal = Calendar.getInstance().apply { timeInMillis = t.at }
        var kind = t.kind
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val title = EditText(this).apply {
            setText(t.title)
            hint = "العنوان"
        }
        val timeBtn = Button(this).apply { isAllCaps = false }
        fun refreshTime() {
            timeBtn.text = Fmt.day(cal.timeInMillis) + "، " + Fmt.time(cal.timeInMillis)
        }
        refreshTime()
        timeBtn.setOnClickListener {
            DatePickerDialog(this, { _, y, m, d ->
                cal.set(y, m, d)
                TimePickerDialog(this, { _, hh, mm ->
                    cal.set(Calendar.HOUR_OF_DAY, hh)
                    cal.set(Calendar.MINUTE, mm)
                    cal.set(Calendar.SECOND, 0)
                    refreshTime()
                }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), false).show()
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
        }
        val phone = EditText(this).apply {
            setText(t.phone)
            hint = "رقم الموبايل"
            inputType = InputType.TYPE_CLASS_PHONE
        }
        val msg = EditText(this).apply {
            setText(t.msg)
            hint = "الرسالة اللي هتتبعت"
        }
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val kinds = listOf("alarm" to "منبه", "call" to "مكالمة", "wa" to "واتساب")
        fun updateVis() {
            phone.visibility = if (kind == "alarm") View.GONE else View.VISIBLE
            msg.visibility = if (kind == "wa") View.VISIBLE else View.GONE
        }
        kinds.forEach { (k, label) ->
            val rb = RadioButton(this).apply {
                text = label
                id = View.generateViewId()
                isChecked = (k == kind)
                setOnClickListener {
                    kind = k
                    updateVis()
                }
            }
            group.addView(rb)
        }
        form.addView(group)
        form.addView(title)
        form.addView(timeBtn)
        form.addView(phone)
        form.addView(msg)
        updateVis()
        if (isNew && !timeFound) {
            form.addView(TextView(this).apply {
                text = "ما لقيتش ميعاد في كلامك. حدده من الزرار."
                setTextColor(getColor(R.color.alarm))
                textSize = 13f
            })
        }

        val builder = AlertDialog.Builder(this)
            .setTitle(if (isNew) "تأكيد المهمة" else "تعديل المهمة")
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("حفظ", null)
            .setNegativeButton("إلغاء", null)
        if (!isNew) builder.setNeutralButton("مسح", null)
        val dialog = builder.create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val ttl = title.text.toString().trim()
            val ph = phone.text.toString().trim()
            if (ttl.isEmpty()) {
                title.error = "اكتب عنوان"
                return@setOnClickListener
            }
            if (kind != "alarm" && ph.isEmpty()) {
                phone.error = "اكتب رقم الموبايل"
                return@setOnClickListener
            }
            val at = cal.timeInMillis
            val saved = t.copy(
                kind = kind, title = ttl, at = at,
                phone = if (kind == "alarm") "" else ph,
                msg = if (kind == "wa") msg.text.toString().trim() else "",
                fired = if (at == t.at) t.fired else false
            )
            TaskStore.upsert(this, saved)
            Scheduler.cancel(this, saved.id)
            Scheduler.schedule(this, saved)
            dialog.dismiss()
            refresh()
            if (isNew) {
                Toast.makeText(this, "اتحفظ", Toast.LENGTH_SHORT).show()
                speaker?.say("تمام، هفكرك " + Fmt.day(at) + " " + Fmt.spoken(at))
            }
        }
        if (!isNew) {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                Actions.delete(this, t.id)
                dialog.dismiss()
                refresh()
            }
        }
    }

    /* ---------- الإعدادات: مفتاح Gemini ---------- */

    /** دفتر الأرقام: ضيفي اسم ورقم، وسفيان هيستخدمهم لما تقوليله "كلم" أو "ابعت". */
    private fun openBook() {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val name = EditText(this).apply { hint = "الاسم (ماما، أحمد…)" }
        val phone = EditText(this).apply {
            hint = "رقم الموبايل"
            inputType = InputType.TYPE_CLASS_PHONE
        }
        fun draw() {
            list.removeAllViews()
            val all = ContactBook.all(this)
            if (all.isEmpty()) {
                list.addView(TextView(this).apply {
                    text = "لسه مفيش أسماء. ضيفي من تحت، أو قولي لسفيان: «سجل رقم أحمد 01012345678»."
                    setTextColor(getColor(R.color.muted))
                    textSize = 14f
                    setPadding(0, dp(6), 0, dp(10))
                })
            }
            all.forEach { p ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(4), 0, dp(4))
                }
                row.addView(TextView(this).apply {
                    text = p.name + "  ·  " + p.phone
                    textSize = 16f
                    setTextColor(getColor(R.color.ink))
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(pill("مسح", getColor(R.color.line), getColor(R.color.ink)) {
                    ContactBook.delete(this, p.name)
                    draw()
                })
                list.addView(row)
            }
        }
        draw()
        form.addView(list)
        form.addView(name)
        form.addView(phone)
        form.addView(pill("إضافة", getColor(R.color.accent), getColor(R.color.surface)) {
            val n = name.text.toString().trim()
            val ph = phone.text.toString().trim()
            if (n.isEmpty() || ph.isEmpty()) {
                Toast.makeText(this, "اكتب الاسم والرقم.", Toast.LENGTH_SHORT).show()
            } else {
                ContactBook.upsert(this, n, ph)
                name.setText("")
                phone.setText("")
                draw()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(10) }
        })
        AlertDialog.Builder(this)
            .setTitle("الأسماء والأرقام")
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("خلصت", null)
            .show()
    }

    /** بيعرض الأصوات العربية، وبتسمعي كل واحد أول ما تدوسي عليه. اختاري الرجالي. */
    private fun chooseVoice() {
        val sp = speaker ?: return
        val voices = sp.arabicVoices()
        if (voices.isEmpty()) {
            Toast.makeText(this, "مفيش أصوات عربية منزّلة. نزّل صوت عربي من إعدادات Google Text-to-speech.", Toast.LENGTH_LONG).show()
            return
        }
        val labels = voices.mapIndexed { i, v ->
            "صوت " + (i + 1) + (if (v.isNetworkConnectionRequired) " (أونلاين)" else "")
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("اختار الصوت الرجالي")
            .setItems(labels) { _, i ->
                sp.useVoice(voices[i])
                sp.say("أنا سفيان. ده صوتي.")
                Toast.makeText(this, "اتحفظ " + labels[i], Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("تغليظ الصوت") { _, _ ->
                sp.setDeep(true)
                sp.say("أنا سفيان. ده صوتي بعد التغليظ.")
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun openSettings() {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        form.addView(TextView(this).apply {
            text = "للأسئلة العامة محتاج مفتاح Gemini مجاني:\n1) دوس «افتح AI Studio» تحت وسجّل بحساب جوجل.\n2) دوس Create API key وانسخ المفتاح.\n3) الصقه هنا واحفظ.\nالمفتاح بيتخزن على موبايلك بس. لما تسأل، بيتبعت لجوجل السؤال مع مهامك ومواعيد تقويمك القريبة."
            textSize = 13f
            setTextColor(getColor(R.color.muted))
        })
        val key = EditText(this).apply {
            hint = "مفتاح Gemini API"
            setText(Gemini.key(this@MainActivity))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val model = EditText(this).apply {
            hint = "اسم الموديل"
            setText(Gemini.model(this@MainActivity))
        }
        form.addView(key)
        form.addView(model)
        form.addView(pill("مسح السجلات والذاكرة", getColor(R.color.line), getColor(R.color.danger)) {
            AlertDialog.Builder(this).setTitle("مسح السجلات؟")
                .setMessage("هيتمسح سجل المحادثات وسجل العمليات والحاجات اللي طلبتي من سفيان يفتكرها. المهام والأسماء مش هتتمسح.")
                .setPositiveButton("امسح") { _, _ -> ChatLog.clear(this); OpLog.clear(this); Toast.makeText(this, "اتمسح.", Toast.LENGTH_SHORT).show() }
                .setNegativeButton("إلغاء", null).show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(12) }
        })
        form.addView(pill("الرقم السري للتطبيق", getColor(R.color.line), getColor(R.color.ink)) { AppLock.editDialog(this) }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(12) }
        })
        form.addView(pill("اختار صوت سفيان", getColor(R.color.line), getColor(R.color.ink)) { chooseVoice() }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(12) }
        })
        AlertDialog.Builder(this)
            .setTitle("الإعدادات")
            .setView(ScrollView(this).apply { addView(form) })
            .setNeutralButton("افتح AI Studio") { _, _ ->
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
                } catch (e: Exception) {
                }
            }
            .setPositiveButton("حفظ") { _, _ ->
                Gemini.save(this, key.text.toString(), model.text.toString())
                Toast.makeText(this, "اتحفظ", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }
}
