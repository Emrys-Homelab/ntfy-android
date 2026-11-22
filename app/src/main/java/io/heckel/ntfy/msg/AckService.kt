package io.heckel.ntfy.msg

import android.content.Context
import io.heckel.ntfy.db.Notification
import io.heckel.ntfy.db.Repository
import io.heckel.ntfy.db.Subscription
import io.heckel.ntfy.util.HttpUtil
import io.heckel.ntfy.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Reports a read to a forked ntfy server: POST /v1/messages/<topic>/<identity>/ack.
 *
 * The identity is the sequence ID, falling back to the message ID - the same rule the server uses
 * (sequenceId ?: id), and what a stock publish without a sequence ID is registered under.
 *
 * Best effort on purpose. A lost ack only makes a later update re-alert instead of replacing;
 * it never makes the UI wrong. A 404 (unknown or expired identity) and a 403 (no read permission)
 * are logged and dropped: neither is actionable in the app, and retrying cannot fix either.
 */
object AckService {
    private const val TAG = "NtfyAckService"
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    fun ack(context: Context, subscription: Subscription, notification: Notification) {
        ack(context, subscription, notification.sequenceId.ifEmpty { notification.id })
    }

    fun ackAll(context: Context, subscription: Subscription, notifications: List<Notification>) {
        notifications.forEach { notification -> ack(context, subscription, notification) }
    }

    fun ack(context: Context, subscription: Subscription, identity: String) {
        if (identity.isEmpty()) {
            return
        }
        val key = "${subscription.baseUrl}/${subscription.topic}/$identity"
        if (!inFlight.add(key)) {
            return
        }
        GlobalScope.launch(Dispatchers.IO) {
            try {
                post(context.applicationContext, subscription, identity)
            } finally {
                inFlight.remove(key)
            }
        }
    }

    private suspend fun post(context: Context, subscription: Subscription, identity: String) {
        val repository = Repository.getInstance(context)
        val user = repository.getUser(subscription.baseUrl)
        val customHeaders = repository.getCustomHeaders(subscription.baseUrl)
        val url = "${subscription.baseUrl}/v1/messages/${encode(subscription.topic)}/${encode(identity)}/ack"
        try {
            val request = HttpUtil.requestBuilder(url, user, customHeaders)
                .post(ByteArray(0).toRequestBody(null))
                .build()
            HttpUtil.defaultClient(context, subscription.baseUrl).newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> Log.d(TAG, "Recorded read for $url")
                    response.code == 404 -> Log.d(TAG, "Not acking $url: unknown or expired identity (404)")
                    response.code == 401 || response.code == 403 ->
                        Log.w(TAG, "Not acking $url: no read permission (${response.code})")
                    else -> Log.w(TAG, "Not acking $url: unexpected response ${response.code}")
                }
            }
        } catch (e: Exception) {
            // Offline, cancelled, DNS or TLS problem: one attempt, no retry loop.
            Log.d(TAG, "Ack for $url not sent: ${e.message}")
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
