package app.sufyan

import android.app.Notification
import android.content.Context
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

data class Incoming(val key: String, val sender: String, val group: String, val text: String, val at: Long, var read: Boolean = false)

/** بيحتفظ في الذاكرة بس (مش بيتكتب على الموبايل) بآخر رسايل وصلت، عشان سفيان يقراها. */
object Inbox {
    private val list = ArrayList<Incoming>()

    @Synchronized
    fun add(i: Incoming) {
        list.removeAll { it.key == i.key && it.text == i.text }
        list.add(i)
        while (list.size > 30) list.removeAt(0)
    }

    @Synchronized
    fun unread(): List<Incoming> = list.filter { !it.read }

    @Synchronized
    fun recent(n: Int): List<Incoming> = list.takeLast(n)

    @Synchronized
    fun clear() = list.clear()

    fun enabled(ctx: Context): Boolean =
        (Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: "").contains(ctx.packageName)
}

class InboxListener : NotificationListenerService() {
    private val pkgs = setOf(
        "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "com.google.android.apps.messaging",
        "com.android.mms", "com.samsung.android.messaging", "com.coloros.mms", "com.oplus.mms", "com.facebook.orca"
    )

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try {
            if (sbn.packageName !in pkgs && sbn.notification.category != Notification.CATEGORY_MESSAGE) return
            val n = sbn.notification
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
            val ex = n.extras
            val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            var sender = title
            var text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            var group = ""
            @Suppress("DEPRECATION")
            val arr = ex.getParcelableArray(Notification.EXTRA_MESSAGES)
            if (arr != null && arr.isNotEmpty()) {
                val last = arr.last() as? Bundle
                if (last != null) {
                    last.getCharSequence("text")?.toString()?.let { if (it.isNotBlank()) text = it }
                    val s = last.getCharSequence("sender")?.toString()
                    if (!s.isNullOrBlank()) { sender = s; if (title.isNotBlank() && title != s) group = title }
                }
            }
            if (text.isBlank() || sender.isBlank()) return
            Inbox.add(Incoming(sbn.key, sender, group, text, sbn.postTime))
        } catch (e: Exception) {
        }
    }
}
