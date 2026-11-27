package io.heckel.ntfy.msg

import android.content.Context
import android.util.Log
import io.heckel.ntfy.db.Notification
import io.heckel.ntfy.db.Repository
import io.heckel.ntfy.db.Subscription
import io.heckel.ntfy.util.deriveNotificationId
import io.heckel.ntfy.util.splitTags

/**
 * Keeps a message's notification and its row in the app's list in step, in both directions:
 * swiping a notification away clears the matching list entries, and clearing or opening an entry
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
    private const val TAG = "NtfyAlertSync"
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
        val subscription = repository.getSubscription(subscriptionId) ?: return
        val notifier = NotificationService(context)
        for (row in rows(repository, subscriptionId, alertIdentity)) {
            // Read as well as deleted: undoing the delete must not resurrect an unread dot.
            repository.markAsRead(row.id)
            repository.markAsDeleted(row.id)
            cancelIfShown(notifier, subscription, row)
        }
        Log.d(TAG, "dismissed $alertIdentity: its list rows are read and deleted")
    }

    /** The entry was opened in the app: it is read, and its notification leaves the shade. */
    fun opened(context: Context, notification: Notification) {
        val repository = Repository.getInstance(context)
        val subscription = repository.getSubscription(notification.subscriptionId) ?: return
        val notifier = NotificationService(context)
        for (row in rows(repository, notification.subscriptionId, identity(notification))) {
            repository.markAsRead(row.id)
            cancelIfShown(notifier, subscription, row)
        }
    }

    /**
     * The entry was removed in the app: its notification, and its alert's other state, go too.
     *
     * One alert owns one identity, not one row: a critical that fired and then resolved has two
     * rows under one tag. Removing one of them removes the alert - leaving the other state behind
     * is what "clearing the resolved item did not clear the alert" looked like.
     */
    fun removed(context: Context, notification: Notification) {
        val repository = Repository.getInstance(context)
        val subscription = repository.getSubscription(notification.subscriptionId) ?: return
        val notifier = NotificationService(context)
        val alertIdentity = identity(notification)
        for (row in rows(repository, notification.subscriptionId, alertIdentity)) {
            repository.markAsRead(row.id)
            repository.markAsDeleted(row.id)
            cancelIfShown(notifier, subscription, row)
        }
        Log.d(TAG, "removed $alertIdentity: every row of the alert is read and deleted")
    }

    /** Undo of [removed]: the alert's rows come back together, because they left together. */
    suspend fun restore(context: Context, notification: Notification) {
        val repository = Repository.getInstance(context)
        val alertIdentity = identity(notification)
        for (row in repository.getNotifications()) {
            if (row.subscriptionId == notification.subscriptionId && identity(row) == alertIdentity) {
                repository.undeleteNotification(row.id)
            }
        }
    }

    /** Every entry of one subscription was cleared: take all of its notifications down. */
    fun cleared(context: Context, subscriptionId: Long) {
        val repository = Repository.getInstance(context)
        val subscription = repository.getSubscription(subscriptionId) ?: return
        val notifier = NotificationService(context)
        for (row in repository.getActiveNotifications(subscriptionId)) {
            cancelIfShown(notifier, subscription, row)
        }
    }

    /**
     * Cancel the popup this row was displayed as.
     *
     * The stored `notificationId` cannot be used: it doubles as the list's unread flag and
     * `DetailActivity.onPause()` zeroes it for every row of the subscription, so by the time an
     * operator dismisses or clears something the column usually says "no notification". The popup
     * id is instead the same pure function the display path used
     * ([deriveNotificationId] over base URL, topic and sequence ID), so it can be recomputed.
     */
    private fun cancelIfShown(notifier: NotificationService, subscription: Subscription, notification: Notification) {
        val popupId = popupId(subscription, notification)
        notifier.cancel(popupId)
        Log.d(TAG, "cancel popup $popupId for ${notification.sequenceId}")
    }

    private fun popupId(subscription: Subscription, notification: Notification): Int {
        val sequenceId = notification.sequenceId.ifEmpty { notification.id }
        return deriveNotificationId(subscription.baseUrl, subscription.topic, sequenceId)
    }

    private fun rows(repository: Repository, subscriptionId: Long, alertIdentity: String): List<Notification> {
        return repository.getActiveNotifications(subscriptionId)
            .filter { identity(it) == alertIdentity }
    }
}
