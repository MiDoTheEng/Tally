package com.midotheeng.tally

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Android wakes this only when a notification arrives, so it costs no battery in between.
 * Anything not from Wallet, a bank or an SMS app is dropped on the first line.
 *
 * Reliability:
 *  - If the system disconnects the listener (phone makers' battery savers do this), it asks to be bound again.
 *  - When it (re)connects it reads the notifications still in the shade, so payments that arrived while
 *    it was down are still logged.
 *  - Each notification is handled once, remembered across restarts.
 */
class SpendListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        Store.setListenerSeen(applicationContext)
        // Catch up on anything that arrived while the listener was not running.
        runCatching { activeNotifications }.getOrNull()?.forEach { handle(it) }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        rebind(applicationContext)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    private fun handle(sbn: StatusBarNotification) {
        runCatching {
            val pkg = sbn.packageName ?: return
            if (pkg == packageName || !Parser.interesting(pkg)) return
            val n = sbn.notification ?: return
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
            val ex = n.extras ?: return
            val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))
                ?.toString().orEmpty()
            if (text.isBlank() && title.isBlank()) return

            // The same notification is often re-posted when it updates, and re-read on reconnect; handle it once.
            val sig = "$pkg|${sbn.postTime / 60_000}|${(title + text).hashCode()}"
            if (!Store.markSeen(applicationContext, sig)) return

            when (val r = Parser.parse(pkg, title, text)) {
                is Parser.Result.Spend -> Store.addAuto(applicationContext, r.parsed, sbn.postTime, pkg)
                    ?.let { PayCard.paid(applicationContext, it, title) }
                is Parser.Result.Maybe -> Store.addMaybe(applicationContext, r.parsed, sbn.postTime, pkg)
                Parser.Result.None -> Unit
            }
        }
    }

    companion object {
        fun rebind(ctx: Context) {
            runCatching { requestRebind(ComponentName(ctx, SpendListener::class.java)) }
        }
    }
}
