package app.sufyan

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** صورة + وصف ← فيديو متحرك، عن طريق Gemini Omni (محتاج مفتاح جوجل، وغالبًا خدمة مدفوعة). */
object VideoGen {
    const val MODEL = "gemini-omni-1.1-flash"

    fun make(ctx: Context, image: Uri, prompt: String, done: (Uri?, String?) -> Unit) {
        val app = ctx.applicationContext
        Thread {
            try {
                val key = Gemini.key(app)
                if (key.isBlank()) return@Thread done(null, "ضيفي مفتاح جوجل الأول من الإعدادات.")
                val bmp = app.contentResolver.openInputStream(image).use { BitmapFactory.decodeStream(it) }
                    ?: return@Thread done(null, "مقدرتش أقرأ الصورة.")
                val scaled = Bitmap.createScaledBitmap(bmp, 1024, (1024f * bmp.height / bmp.width).toInt().coerceAtLeast(1), true)
                val bo = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 88, bo)
                val b64 = Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP)
                val body = JSONObject()
                    .put("model", MODEL)
                    .put("input", JSONArray()
                        .put(JSONObject().put("type", "image").put("data", b64).put("mime_type", "image/jpeg"))
                        .put(JSONObject().put("type", "text").put("text", prompt.ifBlank { "حرّك الصورة بشكل طبيعي وسينمائي" })))
                val c = URL("https://generativelanguage.googleapis.com/v1beta/interactions").openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.doOutput = true
                c.connectTimeout = 15000
                c.readTimeout = 360000
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("x-goog-api-key", key)
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                val code = c.responseCode
                val text = (if (code in 200..299) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }
                if (code !in 200..299) {
                    val msg = try { JSONObject(text).getJSONObject("error").getString("message") } catch (e: Exception) { text.take(200) }
                    return@Thread done(null, "جوجل رفض الطلب ($code): $msg")
                }
                val data = findVideo(JSONObject(text))
                    ?: return@Thread done(null, "الفيديو ماجاش في الرد. جرّبي صورة أصغر أو وصف أبسط.")
                val bytes = Base64.decode(data, Base64.DEFAULT)
                val cv = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, "sufyan-" + System.currentTimeMillis() + ".mp4")
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Sufyan")
                }
                val out = app.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv)
                    ?: return@Thread done(null, "مقدرتش أحفظ الفيديو.")
                app.contentResolver.openOutputStream(out)?.use { it.write(bytes) }
                done(out, null)
            } catch (e: Exception) {
                done(null, "حصل خطأ: " + (e.message ?: e.javaClass.simpleName))
            }
        }.start()
    }

    /** بيدوّر في الرد على أي عنصر type=video وبيرجع الـ base64 بتاعه. */
    private fun findVideo(o: Any?): String? {
        when (o) {
            is JSONObject -> {
                if (o.optString("type") == "video" && o.has("data")) return o.getString("data")
                for (k in o.keys()) findVideo(o.opt(k))?.let { return it }
            }
            is JSONArray -> for (i in 0 until o.length()) findVideo(o.opt(i))?.let { return it }
        }
        return null
    }
}
