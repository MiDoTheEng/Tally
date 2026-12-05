package com.midotheeng.dirham

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Android wakes this only when a notification arrives, so it costs no battery in between.
 * Anything not from Wallet, a bank or an SMS app is dropped on the first line.
 */
class SpendListener : NotificationListenerService() {
    private val seen = ArrayDeque<String>()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (pkg == packageName || !Parser.interesting(pkg)) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val ex = n.extras ?: return
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (text.isBlank() && title.isBlank()) return

        // The same notification is often re-posted when it updates; handle it once.
        val sig = "$pkg|$title|$text"
        if (sig in seen) return
        seen.addLast(sig); if (seen.size > 30) seen.removeFirst()

        val parsed = Parser.parse(pkg, title, text) ?: return
        Store.addAuto(applicationContext, parsed, sbn.postTime)
    }
}
