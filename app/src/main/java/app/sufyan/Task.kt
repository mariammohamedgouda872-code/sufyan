package app.sufyan

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** kind: alarm | call | wa */
data class Task(
    val id: String = UUID.randomUUID().toString(),
    val kind: String,
    val title: String,
    val at: Long,
    val phone: String = "",
    val name: String = "",
    val msg: String = "",
    val done: Boolean = false,
    val fired: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("kind", kind).put("title", title).put("at", at)
        .put("phone", phone).put("name", name).put("msg", msg)
        .put("done", done).put("fired", fired)

    companion object {
        fun fromJson(o: JSONObject) = Task(
            o.getString("id"), o.getString("kind"), o.getString("title"), o.getLong("at"),
            o.optString("phone"), o.optString("name"), o.optString("msg"),
            o.optBoolean("done"), o.optBoolean("fired")
        )
    }
}

/** تخزين بسيط على الجهاز (SharedPreferences). */
object TaskStore {
    private const val PREF = "sufyan"
    private const val KEY = "tasks"

    @Synchronized
    fun all(ctx: Context): List<Task> {
        val s = Vault.dec(ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]").ifEmpty { "[]" }
        val out = ArrayList<Task>()
        try {
            val a = JSONArray(s)
            for (i in 0 until a.length()) out.add(Task.fromJson(a.getJSONObject(i)))
        } catch (e: Exception) {
        }
        return out
    }

    @Synchronized
    private fun write(ctx: Context, list: List<Task>) {
        val a = JSONArray()
        list.forEach { a.put(it.toJson()) }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, Vault.enc(a.toString())).apply()
    }

    fun find(ctx: Context, id: String): Task? = all(ctx).firstOrNull { it.id == id }

    @Synchronized
    fun upsert(ctx: Context, t: Task) {
        val list = all(ctx).toMutableList()
        val i = list.indexOfFirst { it.id == t.id }
        if (i >= 0) list[i] = t else list.add(t)
        write(ctx, list)
    }

    fun update(ctx: Context, t: Task) = upsert(ctx, t)

    @Synchronized
    fun delete(ctx: Context, id: String) {
        write(ctx, all(ctx).filter { it.id != id })
    }
}
