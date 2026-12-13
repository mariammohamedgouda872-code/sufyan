package app.sufyan

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Person(val name: String, val phone: String)

/** دفتر أرقام داخل التطبيق: بتسجّلي فيه الاسم والرقم بالصوت أو بالكتابة، وبيتخزن على الموبايل بس. */
object ContactBook {
    private const val PREF = "sufyan"
    private const val KEY = "book"

    @Synchronized
    fun all(ctx: Context): List<Person> {
        val s = (ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]").let { Vault.dec(it).ifEmpty { "[]" } }
        val out = ArrayList<Person>()
        try {
            val a = JSONArray(s)
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Person(o.getString("name"), o.getString("phone")))
            }
        } catch (e: Exception) {
        }
        return out
    }

    private fun write(ctx: Context, list: List<Person>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("name", it.name).put("phone", it.phone)) }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, Vault.enc(a.toString())).apply()
    }

    private fun key(s: String): String = Parser.normLoose(s).trim().replace(Regex("\\s+"), " ")

    @Synchronized
    fun upsert(ctx: Context, name: String, phone: String) {
        val k = key(name)
        val list = all(ctx).filter { key(it.name) != k } + Person(name.trim(), phone.trim())
        write(ctx, list)
    }

    @Synchronized
    fun delete(ctx: Context, name: String) {
        val k = key(name)
        write(ctx, all(ctx).filter { key(it.name) != k })
    }

    fun find(ctx: Context, spoken: String): Person? {
        val k = key(spoken)
        if (k.isEmpty()) return null
        val list = all(ctx)
        list.firstOrNull { key(it.name) == k }?.let { return it }
        return list.firstOrNull {
            val n = key(it.name)
            n.length >= 3 && k.length >= 3 && (n.contains(k) || k.contains(n))
        }
    }

    /** بيدوّر في الجملة كلها على أي اسم مسجّل (حتى لو لازقة فيه ل أو ب). */
    fun findIn(ctx: Context, text: String): Person? {
        val words = Parser.normLoose(text).split(Regex("[\\s،,.!؟?]+")).filter { it.isNotEmpty() }
        return all(ctx).filter { key(it.name).isNotEmpty() }.sortedByDescending { key(it.name).length }.firstOrNull { p ->
            val k = key(p.name)
            words.any { w -> w == k || w == "ل$k" || w == "ب$k" || w == "و$k" } ||
                (k.contains(' ') && Parser.normLoose(text).contains(k))
        }
    }

    /** الأول دفترنا، وبعدين جهات اتصال الموبايل. */
    fun phoneFor(ctx: Context, name: String): String? = find(ctx, name)?.phone ?: Contacts.findPhone(ctx, name)
}
