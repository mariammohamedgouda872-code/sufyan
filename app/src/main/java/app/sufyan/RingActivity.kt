package app.sufyan

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** شاشة المنبه: بتظهر فوق شاشة القفل، وبتسمع ردك بالصوت بعد ما سفيان يخلّص كلامه. */
class RingActivity : Activity() {
    private var recognizer: SpeechRecognizer? = null
    private var task: Task? = null
    private lateinit var status: TextView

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

        val id = intent.getStringExtra("id")
        val t = id?.let { TaskStore.find(this, it) }
        if (t == null) {
            finish()
            return
        }
        task = t
        buildUi(t)
        AlarmService.speechDoneListener = { runOnUiThread { listen() } }
        AlarmService.stopListener = { runOnUiThread { finish() } }
    }

    private fun bigButton(text: String, primary: Boolean, onClick: () -> Unit): Button = Button(this).apply {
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

    private fun buildUi(t: Task) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(getColor(R.color.accent))
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        root.addView(TextView(this).apply {
            text = "ميعادك دلوقتي · " + Fmt.time(t.at)
            setTextColor(Color.WHITE)
            alpha = 0.9f
            textSize = 16f
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = t.title
            setTextColor(Color.WHITE)
            textSize = 32f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(8))
        })
        if (t.kind == "wa" && t.msg.isNotEmpty()) {
            root.addView(TextView(this).apply {
                text = "«" + t.msg + "»"
                setTextColor(Color.WHITE)
                textSize = 16f
                gravity = Gravity.CENTER
            })
        }
        status = TextView(this).apply {
            setTextColor(Color.WHITE)
            alpha = 0.85f
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(12))
            text = "هسمعك بعد ما أخلّص كلام: قول تم أو أجّل"
        }
        root.addView(status)

        if (t.kind == "call" && t.phone.isNotEmpty()) root.addView(bigButton("اتصل دلوقتي", true) { doAction(t) })
        if (t.kind == "wa" && t.phone.isNotEmpty()) root.addView(bigButton("افتح واتساب", true) { doAction(t) })
        root.addView(bigButton("تم", t.kind == "alarm") { Actions.done(this, t.id) })
        root.addView(bigButton("أجّل 10 دقايق", false) { Actions.snooze(this, t.id) })
        setContentView(root)
        root.padForSystemBars()
    }

    private fun doAction(t: Task) {
        val km = getSystemService(KeyguardManager::class.java)
        val go = {
            Actions.openAction(this, t)
            Actions.stopRinging(this)
            finish()
        }
        if (km.isKeyguardLocked) {
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    go()
                }
            })
        } else {
            go()
        }
    }

    private fun listen() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return
        try {
            recognizer?.destroy()
            val r = SpeechRecognizer.createSpeechRecognizer(this)
            r.setRecognitionListener(object : SimpleListener() {
                override fun onReadyForSpeech(params: Bundle?) {
                    status.text = "بسمعك… قول تم أو أجّل"
                }

                override fun onResults(results: Bundle?) {
                    status.text = "هسمعك بعد ما أخلّص كلام: قول تم أو أجّل"
                    handleVoice(results.allResults())
                }

                override fun onError(error: Int) {
                    status.text = "هسمعك بعد ما أخلّص كلام: قول تم أو أجّل"
                }
            })
            recognizer = r
            r.startListening(recognizerIntent())
        } catch (e: Exception) {
        }
    }

    private fun handleVoice(texts: List<String>) {
        val t = task ?: return
        for (raw in texts) {
            val s = Parser.normLoose(raw)
            when {
                Regex("اجل|بعدين|شويه|سنوز|snooze|ربع ساعه").containsMatchIn(s) -> {
                    Actions.snooze(this, t.id)
                    return
                }
                Regex("تم|خلصت|خلاص|تمام|اوكي|اوك|ok|ايقاف|وقف|اسكت").containsMatchIn(s) -> {
                    Actions.done(this, t.id)
                    return
                }
                Regex("اتصل|كلم|ابعت|واتس").containsMatchIn(s) && t.phone.isNotEmpty() && t.kind != "alarm" -> {
                    doAction(t)
                    return
                }
            }
        }
    }

    override fun onDestroy() {
        try {
            recognizer?.destroy()
        } catch (e: Exception) {
        }
        AlarmService.speechDoneListener = null
        AlarmService.stopListener = null
        super.onDestroy()
    }
}
