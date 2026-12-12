package app.sufyan

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.os.Build
import android.os.Bundle
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** إشعار ثابت فيه زرار "اتكلم مع سفيان" بيظهر على شاشة القفل ويفتح التكلم من غير فك القفل. */
object TalkNotification {
    private const val CH = "sufyan_talk"
    private const val NID = 4300

    fun post(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH, "اتكلم مع سفيان", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
        val intent = Intent(ctx, TalkActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(ctx, 7, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val act = Notification.Action.Builder(
            Icon.createWithResource(ctx, android.R.drawable.ic_btn_speak_now), "اتكلم مع سفيان", pi
        ).apply {
            if (Build.VERSION.SDK_INT >= 31) setAuthenticationRequired(false)
        }.build()
        nm.notify(
            NID,
            Notification.Builder(ctx, CH)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("سفيان")
                .setContentText("دوس على الزرار واتكلم")
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setShowWhen(false)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi)
                .addAction(act)
                .build()
        )
    }
}

/** شاشة التكلم: بتظهر فوق شاشة القفل، بتسمعك، وبتنفذ الأمر أو بتجاوب على سؤالك بصوت عالي. */
class TalkActivity : Activity() {
    private var recognizer: SpeechRecognizer? = null
    private var speaker: Speaker? = null
    private var awaiting: Parsed? = null
    private lateinit var status: TextView
    private lateinit var transcript: TextView
    private lateinit var mic: Button

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        speaker = Speaker(this)
        buildUi()
        listen()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        listen()
    }

    private fun btn(text: String, primary: Boolean, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 18f
        typeface = Typeface.DEFAULT_BOLD
        minHeight = dp(56)
        setTextColor(if (primary) getColor(R.color.accent) else Color.WHITE)
        background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            if (primary) setColor(Color.WHITE) else {
                setColor(Color.TRANSPARENT)
                setStroke(dp(2), Color.argb(150, 255, 255, 255))
            }
        }
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(10) }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(getColor(R.color.accent))
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        root.addView(TextView(this).apply {
            text = "سفيان"
            setTextColor(Color.WHITE)
            textSize = 34f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        status = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(12))
        }
        root.addView(status)
        transcript = TextView(this).apply {
            setTextColor(Color.WHITE)
            alpha = 0.92f
            textSize = 17f
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.25f)
        }
        root.addView(ScrollView(this).apply { addView(transcript) }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        mic = btn("اتكلم", true) { listen() }
        root.addView(mic)
        root.addView(btn("إغلاق", false) { finish() })
        setContentView(root)
        root.padForSystemBars()
    }

    private fun setStatus(s: String) {
        status.text = s
    }

    private fun say(text: String, onDone: (() -> Unit)? = null) {
        transcript.text = text
        speaker?.say(text, AudioAttributes.USAGE_ASSISTANT) {
            if (onDone != null) runOnUiThread { if (!isFinishing) onDone() }
        }
    }

    private fun listen() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            setStatus("محتاج صلاحية المايك")
            transcript.text = "افتح تطبيق سفيان مرة واحدة ووافق على المايك."
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            setStatus("التعرف على الصوت مش متاح")
            transcript.text = "الجهاز ده مفيهوش خدمة التعرف على الكلام. استخدم الكتابة من التطبيق."
            return
        }
        try {
            speaker?.stop()
            recognizer?.destroy()
            val r = createRecognizer(this)
            r.setRecognitionListener(object : SimpleListener() {
                override fun onReadyForSpeech(params: Bundle?) {
                    setStatus("بسمعك… اتكلم")
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    partialResults.allResults().firstOrNull()?.let { transcript.text = it }
                }

                override fun onResults(results: Bundle?) {
                    val t = results.allResults().firstOrNull()
                    if (t.isNullOrBlank()) {
                        setStatus("ما سمعتش حاجة")
                        return
                    }
                    handle(t)
                }

                override fun onError(error: Int) {
                    setStatus(
                        if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                            "ما سمعتش حاجة. دوس اتكلم وجرّب تاني"
                        else "الصوت مش شغال دلوقتي. جرّب تاني"
                    )
                }
            })
            recognizer = r
            r.startListening(recognizerIntent().putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
        } catch (e: Exception) {
            setStatus("الصوت مش شغال دلوقتي")
        }
    }

    private fun handle(text: String) {
        transcript.text = text
        val lookup = { name: String -> Contacts.findPhone(this, name) }
        val pending = awaiting
        if (pending != null) {
            awaiting = null
            val p2 = Parser.parse(text, lookup)
            if (p2.timeFound) save(pending.copy(at = p2.at, timeFound = true))
            else {
                setStatus("مفهمتش الميعاد")
                say("مفهمتش الميعاد. ظبطه من التطبيق.")
            }
            return
        }
        val p = Parser.parse(text, lookup)
        when {
            !p.timeFound && !Parser.looksLikeTask(text, p) -> ask(text)
            !p.timeFound -> {
                awaiting = p
                setStatus("الساعة كام؟")
                say("الساعة كام؟") { listen() }
            }
            else -> save(p)
        }
    }

    private fun save(p: Parsed) {
        val t = Task(kind = p.kind, title = p.title, at = p.at, phone = p.phone, name = p.name, msg = p.msg)
        TaskStore.upsert(this, t)
        Scheduler.schedule(this, t)
        val noPhone = p.kind != "alarm" && p.phone.isEmpty()
        setStatus("اتحفظ")
        say(
            "تمام، " + p.title + ". هفكرك " + Fmt.day(p.at) + " " + Fmt.spoken(p.at) +
                (if (noPhone) ". بس مفيش رقم، ضيفه من التطبيق." else ".")
        )
    }

    private fun ask(q: String) {
        LocalAnswers.tryAnswer(this, q)?.let {
            setStatus("الرد")
            say(it)
            return
        }
        if (Gemini.key(this).isBlank()) {
            setStatus("محتاج مفتاح جوجل")
            say("محتاج مفتاح Gemini عشان أجاوب. ادخله من إعدادات التطبيق.")
            return
        }
        setStatus("بسأل جوجل…")
        Gemini.ask(this, q) { ok, answer ->
            if (isFinishing) return@ask
            setStatus(if (ok) "الرد" else "حصلت مشكلة")
            say(answer)
        }
    }

    override fun onDestroy() {
        try {
            recognizer?.destroy()
        } catch (e: Exception) {
        }
        speaker?.shutdown()
        super.onDestroy()
    }
}
