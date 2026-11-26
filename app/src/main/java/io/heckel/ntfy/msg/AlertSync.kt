package io.heckel.ntfy.msg

import android.content.Context
import io.heckel.ntfy.db.Notification
import io.heckel.ntfy.db.Repository
import io.heckel.ntfy.util.splitTags

/**
 * Keeps a message's notification and its row in the app's list in step, in both directions:
 * swiping a notification away clears the matching list entry, and clearing or opening an entry
 * takes its notification out of the shade.
 *
 * The identity is the `alert-<fingerprint>` tag the notify-bridge puts on every alert message; the
 * firing and the resolved message of one alert share it even though their sequence IDs differ. A
 * message without the tag falls back to its sequence ID, which identifies one message and can
 * never catch an unrelated alert. The tag is authoritative - the title and the body are never
 * parsed for it. The convention is documented on the bridge side, in `MyrddinE/backup`,
 * `gitops/infrastructure/monitoring/notify-bridge-script.yaml`.
 *
 * Nothing here talks to the network. A dismissal is local state; reporting the read to the server
 * stays the job of [AckService], on its own hook.
 */
object AlertSync {
    private const val IDENTITY_TAG_PREFIX = "alert-"

    /** The bridge's identity tag on a message, or null when the message carries none. */
    fun identityTag(tags: String?): String? {
        return splitTags(tags).firstOrNull { isIdentityTag(it) }
    }

    fun isIdentityTag(tag: String): Boolean {
        return tag.startsWith(IDENTITY_TAG_PREFIX) && tag.length > IDENTITY_TAG_PREFIX.length
    }

    /** The identity shared by every message about one alert. */
    fun identity(notification: Notification): String {
        return identityTag(notification.tags) ?: notification.sequenceId.ifEmpty { notification.id }
    }

    /**
     * The notification was dismissed: the alert is dealt with, so clear its row(s) from the list
     * and take the other state's popup down too (a critical's firing and resolved messages are two
     * notifications under one identity).
     */
    fun dismissed(context: Context, subscriptionId: Long, alertTag: String, sequenceId: String, messageId: String) {
        val alertIdentity = if (alertTag.isNotEmpty()) alertTag else sequenceId.ifEmpty { messageId }
        if (alertIdentity.isEmpty()) {
            return
        }
        val repository = Repository.getInstance(context)
        val notifier = NotificationService(context)
        for (row in rows(context, subscriptionId, alertIdentity)) {
            // Read as well as deleted: undoing the delete must not resurrect an unread dot.
            repository.markAsRead(row.id)
            repository.markAsDeleted(row.id)
            cancelIfShown(notifier, row)
        }
    }

    /** The entry was opened in the app: it is read, and its notification leaves the shade. */
    fun opened(context: Context, notification: Notification) {
        val repository = Repository.getInstance(context)
        val notifier = NotificationService(context)
        for (row in rows(context, notification.subscriptionId, identity(notification))) {
            repository.markAsRead(row.id)
            cancelIfShown(notifier, row)
        }
    }

    /** The entry was removed in the app: its notification, and its alert's other state, go too. */
    fun removed(context: Context, notification: Notification) {
        val notifier = NotificationService(context)
        for (row in rows(context, notification.subscriptionId, identity(notification))) {
            cancelIfShown(notifier, row)
        }
    }

    /** Every entry of one subscription was cleared: take all of its notifications down. */
    fun cleared(context: Context, subscriptionId: Long) {
        val notifier = NotificationService(context)
        for (row in Repository.getInstance(context).getActiveNotifications(subscriptionId)) {
            cancelIfShown(notifier, row)
        }
    }

    private fun cancelIfShown(notifier: NotificationService, notification: Notification) {
        if (notification.notificationId != 0) {
            notifier.cancel(notification.notificationId)
        }
    }

    private fun rows(context: Context, subscriptionId: Long, alertIdentity: String): List<Notification> {
        return Repository.getInstance(context).getActiveNotifications(subscriptionId)
            .filter { identity(it) == alertIdentity }
    }
}
