package app.sufyan

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * خدمة إمكانية الوصول: بتدوس زرار "إرسال" في واتساب بدالك بعد ما المحادثة تتفتح والرسالة مكتوبة.
 * لازم المستخدم يفعّلها بإيده من إعدادات إمكانية الوصول.
 */
class WaSendService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        Wa.service = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!Wa.armed || event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (!pkg.startsWith("com.whatsapp")) return
        tryClick()
    }

    /** بيعمل سحب لتحت مرة واحدة في أكبر قايمة قدامك. */
    /** سحبة بالصباع من تحت لفوق. بتشتغل حتى في التطبيقات اللي مش بتعرّف القايمة بتاعتها لإمكانية الوصول (زي الفيس). */
    private fun swipeUp(): Boolean {
        return try {
            val dm = resources.displayMetrics
            val x = dm.widthPixels / 2f
            val path = android.graphics.Path().apply { moveTo(x, dm.heightPixels * 0.72f); lineTo(x, dm.heightPixels * 0.30f) }
            val g = android.accessibilityservice.GestureDescription.Builder()
                .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 380)).build()
            dispatchGesture(g, null, null)
        } catch (e: Exception) { false }
    }

    fun scrollOnce(): Boolean {
        if (swipeUp()) return true
        val root = rootInActiveWindow ?: return false
        if (root.packageName?.toString() == packageName) return false
        var best: AccessibilityNodeInfo? = null
        var bestArea = 0
        val r = android.graphics.Rect()
        fun walk(n: AccessibilityNodeInfo?, d: Int) {
            if (n == null || d > 40) return
            if (n.isScrollable && n.isVisibleToUser) {
                n.getBoundsInScreen(r)
                val a = r.width() * r.height()
                if (a > bestArea) { bestArea = a; best = n }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), d + 1)
        }
        walk(root, 0)
        return best?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == true
    }

    /** نص الشاشة اللي قدامك دلوقتي (من غير خانات الباسورد). */
    fun screenText(): String? {
        val root = rootInActiveWindow ?: return null
        if (root.packageName?.toString() == packageName) return null
        val sb = StringBuilder()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 40 || sb.length > 3500) return
            if (n.isPassword) return
            if (n.isVisibleToUser) {
                val t = n.text?.toString()?.trim().orEmpty().ifEmpty { n.contentDescription?.toString()?.trim().orEmpty() }
                if (t.isNotEmpty() && !sb.endsWith(t)) sb.append(t).append("\n")
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        return sb.toString().trim().ifEmpty { null }
    }

    /** بيدوّر على زرار الإرسال ويدوس عليه. بيرجع true لو داس. */
    fun tryClick(): Boolean {
        if (!Wa.armed) return false
        val root = rootInActiveWindow ?: return false
        val pkg = root.packageName?.toString() ?: return false
        if (!pkg.startsWith("com.whatsapp")) return false
        val node = findSend(root) ?: return false
        if (node.isEnabled && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            Wa.finish(true)
            return true
        }
        return false
    }

    private fun findSend(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        for (id in listOf("com.whatsapp:id/send", "com.whatsapp.w4b:id/send")) {
            val l = root.findAccessibilityNodeInfosByViewId(id)
            if (!l.isNullOrEmpty()) return l[0]
        }
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 500) {
            val x = queue.removeFirst()
            visited++
            val d = x.contentDescription?.toString()?.lowercase() ?: ""
            if (x.isClickable && (d == "send" || d == "إرسال" || d == "ارسال")) return x
            for (i in 0 until x.childCount) x.getChild(i)?.let { queue.add(it) }
        }
        return null
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        if (Wa.service === this) Wa.service = null
        return super.onUnbind(intent)
    }
}

object Wa {
    @Volatile
    var service: WaSendService? = null

    @Volatile
    var armed = false
    private var deadline = 0L
    private var callback: ((Boolean) -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())

    fun enabled(): Boolean = service != null

    private fun waPackage(ctx: Context): String? {
        for (p in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            try {
                ctx.packageManager.getPackageInfo(p, 0)
                return p
            } catch (e: Exception) {
            }
        }
        return null
    }

    fun chatIntent(ctx: Context, phone: String, msg: String): Intent {
        val uri = Uri.parse("https://wa.me/" + Parser.toIntl(phone) + "?text=" + Uri.encode(msg))
        val i = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        waPackage(ctx)?.let { i.setPackage(it) }
        return i
    }

    /** بيفتح محادثة واتساب من غير ما يبعت حاجة. */
    fun openChat(ctx: Context, phone: String) {
        val i = chatIntent(ctx, phone, "")
        if (Settings.canDrawOverlays(ctx)) {
            try { ctx.startActivity(i) } catch (e: Exception) { notifyOpen(ctx, i) }
        } else notifyOpen(ctx, i)
    }

    private val poll = object : Runnable {
        override fun run() {
            if (!armed) return
            if (System.currentTimeMillis() > deadline) {
                finish(false)
                return
            }
            service?.tryClick()
            if (armed) main.postDelayed(this, 700)
        }
    }

    fun finish(ok: Boolean) {
        if (!armed) return
        armed = false
        val c = callback
        callback = null
        main.removeCallbacks(poll)
        main.post { c?.invoke(ok) }
    }

    /**
     * بيفتح محادثة واتساب بالرسالة، ولو خدمة إمكانية الوصول شغالة بيدوس إرسال.
     * لو الخدمة مش شغالة بيفتح المحادثة بس والمستخدم بيدوس إرسال بنفسه، وبنرجع false.
     */
    fun send(ctx: Context, phone: String, msg: String, cb: (Boolean) -> Unit) {
        val intent = chatIntent(ctx, phone, msg)
        if (service == null) {
            try {
                ctx.startActivity(intent)
            } catch (e: Exception) {
            }
            cb(false)
            return
        }
        armed = true
        deadline = System.currentTimeMillis() + 25000
        callback = cb
        main.removeCallbacks(poll)
        main.postDelayed(poll, 1200)
        var started = false
        try {
            ctx.startActivity(intent)
            started = true
        } catch (e: Exception) {
        }
        if (!started || !Settings.canDrawOverlays(ctx)) {
            // من غير صلاحية "الظهور فوق التطبيقات" أندرويد ممكن يمنع الفتح من الخلفية، فنعمل إشعار تدوسي عليه
            notifyOpen(ctx, intent)
        }
    }

    private fun notifyOpen(ctx: Context, intent: Intent) {
        AlarmService.ensureChannels(ctx)
        val pi = PendingIntent.getActivity(ctx, 21, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        ctx.getSystemService(NotificationManager::class.java).notify(
            4351,
            Notification.Builder(ctx, AlarmService.CH)
                .setSmallIcon(android.R.drawable.ic_dialog_email)
                .setContentTitle("سفيان: دوس هنا عشان تتفتح محادثة واتساب")
                .setContentText("وبعدها هدوس إرسال بدالك")
                .setContentIntent(pi)
                .setFullScreenIntent(pi, true)
                .setAutoCancel(true)
                .build()
        )
    }

    fun isLocked(ctx: Context): Boolean = ctx.getSystemService(KeyguardManager::class.java).isDeviceLocked

    /** بيظهر شاشة طلب فك القفل (بصمة أو رقم) فوق شاشة القفل. */
    fun promptUnlock(ctx: Context) {
        AlarmService.ensureChannels(ctx)
        val i = Intent(ctx, UnlockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(ctx, 22, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        ctx.getSystemService(NotificationManager::class.java).notify(
            4352,
            Notification.Builder(ctx, AlarmService.CH)
                .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                .setContentTitle("سفيان: افتح القفل عشان أبعت الرسالة")
                .setContentIntent(pi)
                .setFullScreenIntent(pi, true)
                .setAutoCancel(true)
                .build()
        )
        try {
            ctx.startActivity(i)
        } catch (e: Exception) {
        }
    }

    fun clearPrompts(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.cancel(4351)
        nm.cancel(4352)
    }

    fun goHome() {
        service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
    }

    @Volatile var scrolling = false
    private var scrollUntil = 0L
    private val scrollLoop = object : Runnable {
        override fun run() {
            if (!scrolling) return
            if (System.currentTimeMillis() > scrollUntil || service == null) { scrolling = false; return }
            service?.scrollOnce()
            main.postDelayed(this, 4500)
        }
    }

    /** بيفضل يسحب لتحت كل كام ثانية لحد ما تقولي وقف (أو بعد نص ساعة). */
    fun startScroll() {
        stopScroll()
        scrolling = true
        scrollUntil = System.currentTimeMillis() + 30 * 60000L
        main.postDelayed(scrollLoop, 3000)
    }

    fun stopScroll() {
        scrolling = false
        main.removeCallbacks(scrollLoop)
    }

    fun screenshot(): Boolean =
        Build.VERSION.SDK_INT >= 28 && service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT) == true

    fun lockScreen() {
        if (Build.VERSION.SDK_INT >= 28) service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
    }
}

/** شاشة صغيرة بتطلب فك القفل فوق شاشة القفل. */
class UnlockActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        val km = getSystemService(KeyguardManager::class.java)
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() {
                finish()
            }

            override fun onDismissCancelled() {
                finish()
            }

            override fun onDismissError() {
                finish()
            }
        })
    }
}
