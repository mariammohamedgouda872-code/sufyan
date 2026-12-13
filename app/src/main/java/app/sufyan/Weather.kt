package app.sufyan

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** طقس مجاني من Open-Meteo (من غير مفتاح). بيرد بالعامية. */
object Weather {
    fun isWeather(q: String): Boolean =
        Regex("طقس|الجو|حراره|درجه الحراره|امطار|مطر|شمس|رطوبه|برد|سقعه|حر ").containsMatchIn(Parser.normLoose(q) + " ")

    private fun get(u: String): JSONObject {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
    }

    private fun cityFrom(ctx: Context, q: String): String {
        val s = Parser.normLoose(q)
        val m = Regex("(?:في|ف|ب)\\s+([\\p{L}]+(?:\\s+[\\p{L}]+)?)").find(s)
        if (m != null) {
            val w = m.groupValues[1].split(" ").filter { it !in setOf("النهارده", "النهاردة", "بكره", "بكرة", "دلوقتي", "الان", "عامل", "ايه", "اي") }
            if (w.isNotEmpty()) return w.joinToString(" ")
        }
        return ctx.getSharedPreferences("sufyan", Context.MODE_PRIVATE).getString("city", "القاهرة") ?: "القاهرة"
    }

    private fun desc(code: Int) = when (code) {
        0 -> "سما صافية"
        1, 2 -> "غيوم خفيفة"
        3 -> "غيم"
        45, 48 -> "شبورة"
        in 51..57 -> "رذاذ خفيف"
        in 61..67, in 80..82 -> "مطر"
        in 71..77, 85, 86 -> "تلج"
        in 95..99 -> "عاصفة رعدية"
        else -> "جو متقلب"
    }

    fun answer(ctx: Context, q: String, done: (String?) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        val tomorrow = Regex("بكر").containsMatchIn(Parser.normLoose(q))
        Thread {
            var out: String? = null
            try {
                val city = cityFrom(ctx, q)
                val g = get("https://geocoding-api.open-meteo.com/v1/search?count=1&language=ar&name=" + URLEncoder.encode(city, "UTF-8"))
                val r = g.optJSONArray("results")?.getJSONObject(0)
                if (r != null) {
                    val f = get(
                        "https://api.open-meteo.com/v1/forecast?latitude=" + r.getDouble("latitude") + "&longitude=" + r.getDouble("longitude") +
                            "&current=temperature_2m,apparent_temperature,weather_code&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,weather_code&timezone=auto&forecast_days=2"
                    )
                    val name = r.optString("name", city)
                    val d = f.getJSONObject("daily")
                    val i = if (tomorrow) 1 else 0
                    val mx = Math.round(d.getJSONArray("temperature_2m_max").getDouble(i))
                    val mn = Math.round(d.getJSONArray("temperature_2m_min").getDouble(i))
                    val rain = d.getJSONArray("precipitation_probability_max").optInt(i, 0)
                    val dc = desc(d.getJSONArray("weather_code").getInt(i))
                    out = if (tomorrow) {
                        "بكرة في $name $dc، العظمى $mx والصغرى $mn، واحتمال المطر $rain في المية."
                    } else {
                        val cur = f.getJSONObject("current")
                        val t = Math.round(cur.getDouble("temperature_2m"))
                        "دلوقتي في $name ${desc(cur.getInt("weather_code"))} ودرجة الحرارة $t. النهاردة العظمى $mx والصغرى $mn، واحتمال المطر $rain في المية."
                    }
                }
            } catch (e: Exception) {
            }
            main.post { done(out) }
        }.start()
    }
}
