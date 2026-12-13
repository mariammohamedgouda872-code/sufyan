package app.sufyan

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.text.InputType
import android.util.Base64
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

/** تشفير البيانات الحساسة بمفتاح محفوظ في Android Keystore (مش بيطلع من الموبايل). */
object Vault {
    private const val ALIAS = "sufyan_vault"
    private const val TAG = "v1:"

    @Volatile private var cachedKey: SecretKey? = null
    private val memo = object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, String>?) = size > 24
    }

    private fun key(): SecretKey {
        cachedKey?.let { return it }
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { cachedKey = it; return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return g.generateKey().also { cachedKey = it }
    }

    fun enc(plain: String): String {
        if (plain.isEmpty()) return plain
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, key())
            TAG + Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        } catch (e: Exception) {
            plain
        }
    }

    /** بيفك التشفير. لو النص قديم ومش مشفّر بيرجعه زي ما هو (عشان التحديث ما يضيّعش بيانات). */
    fun dec(stored: String): String {
        if (!stored.startsWith(TAG)) return stored
        synchronized(memo) { memo[stored]?.let { return it } }
        return try {
            val raw = Base64.decode(stored.substring(TAG.length), Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw.copyOfRange(0, 12)))
            String(c.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8).also { synchronized(memo) { memo[stored] = it } }
        } catch (e: Exception) {
            ""
        }
    }
}

/** رقم سري للتطبيق. بيتخزن مبعثر (PBKDF2) مش مكتوب. */
object AppLock {
    private const val PREF = "sufyan"
    private var leftAt = 0L
    private var unlockedUntil = 0L
    private var fails = 0
    private var blockedUntil = 0L

    private fun p(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun hasPin(ctx: Context) = p(ctx).getString("pin_hash", null) != null

    private fun hash(pin: String, salt: ByteArray): String =
        Base64.encodeToString(
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, 120000, 256)).encoded,
            Base64.NO_WRAP
        )

    fun setPin(ctx: Context, pin: String?) {
        val e = p(ctx).edit()
        if (pin.isNullOrEmpty()) {
            e.remove("pin_hash").remove("pin_salt")
        } else {
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            e.putString("pin_salt", Base64.encodeToString(salt, Base64.NO_WRAP)).putString("pin_hash", hash(pin, salt))
        }
        e.apply()
    }

    fun check(ctx: Context, pin: String): Boolean {
        val h = p(ctx).getString("pin_hash", null) ?: return true
        val salt = Base64.decode(p(ctx).getString("pin_salt", "") ?: "", Base64.NO_WRAP)
        return try { hash(pin, salt) == h } catch (e: Exception) { false }
    }

    fun onLeave() { leftAt = System.currentTimeMillis() }

    /** لازم رقم سري لو التطبيق اتفتح من الأول، أو غاب أكتر من 30 ثانية. */
    fun needsUnlock(ctx: Context): Boolean {
        if (!hasPin(ctx)) return false
        val now = System.currentTimeMillis()
        return !(now < unlockedUntil || (leftAt != 0L && now - leftAt < 30000))
    }

    fun prompt(a: Activity, content: View, onOk: () -> Unit) {
        content.visibility = View.INVISIBLE
        val et = EditText(a).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "الرقم السري"
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val box = LinearLayout(a).apply { setPadding(48, 16, 48, 0); addView(et, LinearLayout.LayoutParams(-1, -2)) }
        val d = AlertDialog.Builder(a).setTitle("سفيان مقفول").setView(box).setCancelable(false)
            .setPositiveButton("فتح", null).setNegativeButton("خروج") { _, _ -> a.finishAffinity() }.create()
        d.setOnShowListener {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val now = System.currentTimeMillis()
                if (now < blockedUntil) {
                    Toast.makeText(a, "استني " + ((blockedUntil - now) / 1000 + 1) + " ثانية وجرّبي تاني.", Toast.LENGTH_SHORT).show()
                } else if (check(a, et.text.toString())) {
                    fails = 0
                    unlockedUntil = now + 30000
                    d.dismiss()
                    content.visibility = View.VISIBLE
                    onOk()
                } else {
                    fails++
                    et.setText("")
                    if (fails >= 5) { blockedUntil = now + 30000L * (fails - 4); Toast.makeText(a, "محاولات كتير. استني شوية.", Toast.LENGTH_LONG).show() }
                    else Toast.makeText(a, "الرقم غلط.", Toast.LENGTH_SHORT).show()
                }
            }
        }
        d.show()
    }

    fun editDialog(a: Activity) {
        val has = hasPin(a)
        val cur = EditText(a).apply { hint = "الرقم السري الحالي"; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD }
        val nw = EditText(a).apply { hint = if (has) "رقم جديد (سيبيه فاضي لإلغاء القفل)" else "اكتبي رقم سري (4 لـ 8 أرقام)"; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD }
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 16, 48, 0)
            if (has) addView(cur)
            addView(nw)
        }
        AlertDialog.Builder(a).setTitle("الرقم السري للتطبيق").setView(box)
            .setPositiveButton("حفظ") { _, _ ->
                val n = nw.text.toString()
                when {
                    has && !check(a, cur.text.toString()) -> Toast.makeText(a, "الرقم الحالي غلط.", Toast.LENGTH_LONG).show()
                    n.isNotEmpty() && n.length !in 4..8 -> Toast.makeText(a, "لازم 4 لـ 8 أرقام.", Toast.LENGTH_LONG).show()
                    else -> {
                        setPin(a, n)
                        Toast.makeText(a, if (n.isEmpty()) "اتلغى القفل." else "اتفعّل الرقم السري.", Toast.LENGTH_SHORT).show()
                    }
                }
            }.setNegativeButton("إلغاء", null).show()
    }
}
