package app.sufyan

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** نطق النص بصوت عالي (TextToSpeech). محتاج صوت عربي منزّل على الجهاز (Google Text-to-speech). */
class Speaker(ctx: Context) : TextToSpeech.OnInitListener {
    private val app = ctx.applicationContext
    private val tts = TextToSpeech(app, this)
    @Volatile
    private var ready = false
    private val queue = ArrayList<Triple<String, Int, (() -> Unit)?>>()
    private val callbacks = ConcurrentHashMap<String, () -> Unit>()

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        var r = tts.setLanguage(Locale("ar"))
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            r = tts.setLanguage(Locale.getDefault())
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                utteranceId?.let { callbacks.remove(it)?.invoke() }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                utteranceId?.let { callbacks.remove(it)?.invoke() }
            }
        })
        // صوت أغلظ شبه الرجالي، وممكن المستخدم يختار صوت تاني من الإعدادات
        val prefs = app.getSharedPreferences("sufyan", Context.MODE_PRIVATE)
        tts.setPitch(prefs.getFloat("tts_pitch", 0.65f))
        tts.setSpeechRate(1.1f)
        try {
            val all = tts.voices ?: emptySet()
            val saved = prefs.getString("tts_voice", null)
            val pick = all.firstOrNull { it.name == saved }
                ?: all.firstOrNull {
                    it.locale.language == "ar" && it.name.lowercase().let { n -> "male" in n && "female" !in n }
                }
            pick?.let { tts.voice = it }
        } catch (e: Exception) {
        }
        ready = true
        synchronized(queue) {
            queue.forEach { speakNow(it.first, it.second, it.third) }
            queue.clear()
        }
    }

    fun say(text: String, usage: Int = AudioAttributes.USAGE_ASSISTANT, onDone: (() -> Unit)? = null) {
        if (ready) {
            speakNow(text, usage, onDone)
        } else {
            synchronized(queue) { queue.add(Triple(text, usage, onDone)) }
        }
    }

    private fun speakNow(text: String, usage: Int, onDone: (() -> Unit)?) {
        tts.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(usage)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        val id = "u" + System.nanoTime()
        if (onDone != null) callbacks[id] = onDone
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    /** الأصوات العربية المتاحة على الجهاز. */
    fun arabicVoices(): List<android.speech.tts.Voice> = try {
        if (ready) (tts.voices ?: emptySet()).filter { it.locale.language == "ar" }.sortedBy { it.name } else emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    fun useVoice(v: android.speech.tts.Voice) {
        try {
            tts.voice = v
            app.getSharedPreferences("sufyan", Context.MODE_PRIVATE).edit().putString("tts_voice", v.name).apply()
        } catch (e: Exception) {
        }
    }

    fun setDeep(on: Boolean) {
        val pitch = if (on) 0.65f else 1.0f
        tts.setPitch(pitch)
        app.getSharedPreferences("sufyan", Context.MODE_PRIVATE).edit().putFloat("tts_pitch", pitch).apply()
    }

    fun stop() {
        tts.stop()
    }

    fun shutdown() {
        try {
            tts.stop()
            tts.shutdown()
        } catch (e: Exception) {
        }
    }
}

/** مستمع فاضي عشان نكتب اللي محتاجينه بس. */
abstract class SimpleListener : RecognitionListener {
    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onError(error: Int) {}
    override fun onResults(results: Bundle?) {}
    override fun onPartialResults(partialResults: Bundle?) {}
    override fun onEvent(eventType: Int, params: Bundle?) {}
}

/**
 * لما سفيان يبقى هو المساعد الافتراضي، أندرويد ممكن يخلي خدمة التعرف الافتراضية هي بتاعته (وهي فاضية).
 * عشان كده بنختار خدمة جوجل صراحةً، ولو مش موجودة بنختار أي خدمة تانية غير بتاعتنا.
 */
fun createRecognizer(ctx: Context): SpeechRecognizer {
    try {
        val found = ctx.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
            .map { it.serviceInfo }
            .filter { it.packageName != ctx.packageName }
        val pick = found.firstOrNull { it.packageName.contains("google") } ?: found.firstOrNull()
        if (pick != null) {
            return SpeechRecognizer.createSpeechRecognizer(ctx, android.content.ComponentName(pick.packageName, pick.name))
        }
    } catch (e: Exception) {
    }
    return SpeechRecognizer.createSpeechRecognizer(ctx)
}

fun recognizerIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-EG")
    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1000L)
    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 800L)

fun Bundle?.allResults(): List<String> =
    this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: emptyList()
