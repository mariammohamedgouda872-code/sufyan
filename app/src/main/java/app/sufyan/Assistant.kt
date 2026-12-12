package app.sufyan

import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/** بيخلي سفيان يظهر في قائمة "المساعد الرقمي" في إعدادات الموبايل. */
class SufyanInteractionService : VoiceInteractionService()

/** لما المستخدم يستدعي المساعد (ضغطة طويلة على الباور مثلاً) بنفتح شاشة التكلم. */
class SufyanSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = SufyanSession(this)
}

class SufyanSession(ctx: android.content.Context) : VoiceInteractionSession(ctx) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        try {
            startAssistantActivity(Intent(context, TalkActivity::class.java))
        } catch (e: Exception) {
        }
        hide()
    }
}

/**
 * مطلوب من أندرويد عشان يقبل التطبيق كمساعد. مش بنستخدمه فعلياً:
 * التطبيق بيستخدم خدمة التعرف على الكلام بتاعة جوجل مباشرة (شوف createRecognizer).
 */
class SufyanRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        try {
            listener?.error(SpeechRecognizer.ERROR_CLIENT)
        } catch (e: Exception) {
        }
    }

    override fun onCancel(listener: Callback?) {}
    override fun onStopListening(listener: Callback?) {}
}
