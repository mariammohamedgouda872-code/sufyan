package app.sufyan

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** سجل الأسئلة والإجابات. مشفّر، وآخر 100 بس، وتقدري تمسحيه. */
object ChatLog {
    private const val KEY = "chatlog"

    @Synchronized
    fun all(ctx: Context): List<Triple<Long, String, String>> {
        val s = Vault.dec(ctx.getSharedPreferences("sufyan", Context.MODE_PRIVATE).getString(KEY, "") ?: "").ifEmpty { "[]" }
        return try {
            val a = JSONArray(s)
            (0 until a.length()).map { val o = a.getJSONObject(it); Triple(o.getLong("t"), o.getString("q"), o.getString("a")) }
        } catch (e: Exception) { emptyList() }
    }

    @Synchronized
    fun add(ctx: Context, q: String, a: String) {
        val arr = JSONArray()
        (all(ctx) + Triple(System.currentTimeMillis(), q, a)).takeLast(100).forEach {
            arr.put(JSONObject().put("t", it.first).put("q", it.second).put("a", it.third))
        }
        ctx.getSharedPreferences("sufyan", Context.MODE_PRIVATE).edit().putString(KEY, Vault.enc(arr.toString())).apply()
    }

    fun clear(ctx: Context) {
        ctx.getSharedPreferences("sufyan", Context.MODE_PRIVATE).edit().remove(KEY).apply()
        Memory.clear(ctx)
    }

    fun clearHistoryOnly(ctx: Context) {
        ctx.getSharedPreferences("sufyan", Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}
