package app.sufyan

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

/** تذكيرات متكررة: كل يوم، أو كل يوم أسبوع معيّن (مثلًا كل جمعة). بتتجدد لوحدها 14 يوم قدّام. */
object Recurring {
    private const val KEY = "recurring"
    data class R(val id: String, val title: String, val weekday: Int, val minute: Int)

    @Synchronized
    fun all(ctx: Context): List<R> {
        val s = Vault.dec(ctx.getSharedPreferences("sufyan", Context.MODE_PRIVATE).getString(KEY, "") ?: "").ifEmpty { "[]" }
        return try {
            val a = JSONArray(s)
            (0 until a.length()).map { val o = a.getJSONObject(it); R(o.getString("id"), o.getString("t"), o.getInt("w"), o.getInt("m")) }
        } catch (e: Exception) { emptyList() }
    }

    @Synchronized
    private fun write(ctx: Context, l: List<R>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("id", it.id).put("t", it.title).put("w", it.weekday).put("m", it.minute)) }
        ctx.getSharedPreferences("sufyan", Context.MODE_PRIVATE).edit().putString(KEY, Vault.enc(a.toString())).apply()
    }

    fun add(ctx: Context, title: String, weekday: Int, minute: Int) {
        write(ctx, all(ctx) + R(UUID.randomUUID().toString().take(8), title, weekday, minute))
        ensure(ctx)
    }

    fun remove(ctx: Context, q: String): Boolean {
        val k = Parser.normLoose(q)
        val l = all(ctx)
        val gone = l.filter { Parser.normLoose(it.title).contains(k) }
        if (gone.isEmpty()) return false
        write(ctx, l - gone.toSet())
        val now = System.currentTimeMillis()
        TaskStore.all(ctx).filter { t -> gone.any { t.id.startsWith("rec-" + it.id + "-") } && t.at > now }.forEach {
            Scheduler.cancel(ctx, it.id); TaskStore.delete(ctx, it.id)
        }
        return true
    }

    fun ensure(ctx: Context) {
        val rs = all(ctx)
        if (rs.isEmpty()) return
        val now = System.currentTimeMillis()
        val have = TaskStore.all(ctx).map { it.id }.toHashSet()
        for (d in 0..13) {
            val day = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, d)
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val stamp = day.get(Calendar.YEAR) * 10000 + (day.get(Calendar.MONTH) + 1) * 100 + day.get(Calendar.DAY_OF_MONTH)
            for (r in rs) {
                if (r.weekday != 0 && r.weekday != day.get(Calendar.DAY_OF_WEEK)) continue
                val id = "rec-" + r.id + "-" + stamp
                val at = day.timeInMillis + r.minute * 60000L
                if (at <= now || id in have) continue
                val t = Task(id = id, kind = "alarm", title = r.title, at = at)
                TaskStore.upsert(ctx, t); Scheduler.schedule(ctx, t)
            }
        }
    }
}

object Extras2 {
    private val DAYS = listOf(
        "السبت" to Calendar.SATURDAY, "الاحد" to Calendar.SUNDAY, "الاتنين" to Calendar.MONDAY, "الاثنين" to Calendar.MONDAY,
        "التلات" to Calendar.TUESDAY, "الثلاثاء" to Calendar.TUESDAY, "الاربعاء" to Calendar.WEDNESDAY,
        "الخميس" to Calendar.THURSDAY, "الجمعه" to Calendar.FRIDAY
    )

    private fun torch(ctx: Context, on: Boolean): Boolean = try {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        if (id == null) false else { cm.setTorchMode(id, on); true }
    } catch (e: Exception) { false }

    private fun openSettings(ctx: Context, action: String): String {
        if (Wa.isLocked(ctx)) return "الموبايل مقفول. افتحيه الأول."
        return try {
            ctx.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "حاضر."
        } catch (e: Exception) { "مقدرتش أفتح الإعدادات دي." }
    }

    fun handle(ctx: Context, raw: String): String? {
        val s = Parser.normLoose(raw).trim()

        // سطوع الشاشة (محتاج إذن «تعديل إعدادات النظام» مرة واحدة)
        Regex("^(زود|ارفع|علي|وطي|قلل|نزل|اخفض)\\s*(?:ال)?(?:سطوع|اضاءه|نور)").find(s)?.let {
            if (!Settings.System.canWrite(ctx)) {
                try { ctx.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
                return "محتاج إذن تعديل إعدادات النظام. فعّليه لسفيان وكرري الأمر."
            }
            return try {
                val cr = ctx.contentResolver
                val cur = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
                val up = it.groupValues[1] in listOf("زود", "ارفع", "علي")
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, (cur + if (up) 60 else -60).coerceIn(10, 255))
                if (up) "زودت السطوع." else "قللت السطوع."
            } catch (e: Exception) { "مقدرتش أغيّر السطوع." }
        }

        // كشاف
        if (Regex("(?:الكشاف|الفلاش|الشعله)").containsMatchIn(s)) {
            val off = Regex("طفي|اقفل|وقف|اطفي|اطفى").containsMatchIn(s)
            return if (torch(ctx, !off)) (if (off) "طفيت الكشاف." else "شغّلت الكشاف.") else "مقدرتش أشغّل الكشاف على الموبايل ده."
        }

        // شاشات الإعدادات (الموبايل بيمنع تغيير الواي فاي والبلوتوث مباشرة، فبنفتحلك الشاشة)
        Regex("(?:افتح|افتحي)\\s*(?:اعدادات|إعدادات)?\\s*(?:ال)?(واي فاي|وايفاي|بلوتوث|الصوت|صوت|الشاشه|السطوع|البطاريه|الموقع|الانترنت|الشبكه)").find(s)?.let {
            val a = when {
                it.groupValues[1].contains("واي") -> Settings.ACTION_WIFI_SETTINGS
                it.groupValues[1].contains("بلوتوث") -> Settings.ACTION_BLUETOOTH_SETTINGS
                it.groupValues[1].contains("صوت") -> Settings.ACTION_SOUND_SETTINGS
                it.groupValues[1].contains("شاش") || it.groupValues[1].contains("سطوع") -> Settings.ACTION_DISPLAY_SETTINGS
                it.groupValues[1].contains("بطار") -> Settings.ACTION_BATTERY_SAVER_SETTINGS
                it.groupValues[1].contains("موقع") -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
                else -> Settings.ACTION_WIRELESS_SETTINGS
            }
            return openSettings(ctx, a)
        }

        // تذكير متكرر
        if (Regex("^(?:فكرني|ذكرني|نبهني)\\s+كل\\s+").containsMatchIn(s)) {
            var weekday = 0
            var rest = s
            for ((w, c) in DAYS) {
                val m = Regex("كل\\s+(?:يوم\\s+)?$w").find(rest)
                if (m != null) { weekday = c; rest = rest.removeRange(m.range); break }
            }
            if (weekday == 0) rest = rest.replace(Regex("كل\\s+يوم"), " ")
            val p = Parser.parse(rest, { null })
            if (!p.timeFound) return "قوليلي الساعة كام. مثلًا: فكرني كل يوم الساعة تسعة أشرب الدوا."
            val c = Calendar.getInstance().apply { timeInMillis = p.at }
            val title = p.title.ifBlank { "تذكير" }
            Recurring.add(ctx, title, weekday, c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE))
            OpLog.add(ctx, "ضفت تذكير متكرر: $title")
            return "تمام. هفكرك " + (if (weekday == 0) "كل يوم" else "كل أسبوع") + " " + Fmt.spoken(p.at) + " بـ " + title + "."
        }
        if (Regex("^(?:تكراراتي|تذكيراتي المتكرره|ايه التذكيرات المتكرره)").containsMatchIn(s)) {
            val l = Recurring.all(ctx)
            return if (l.isEmpty()) "مفيش تذكيرات متكررة." else l.joinToString(". ") { it.title + " الساعة " + String.format("%d:%02d", it.minute / 60, it.minute % 60) }
        }
        Regex("^(?:الغي|شيل|امسح)\\s*(?:التذكير\\s*)?(?:المتكرر\\s*)?(?:تكرار)\\s+(.+)").find(s)?.let {
            return if (Recurring.remove(ctx, it.groupValues[1])) "الغيت التكرار." else "ما لقيتش تذكير بالاسم ده."
        }
        return null
    }
}
