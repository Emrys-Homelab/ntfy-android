package io.heckel.ntfy.msg

import android.content.Context
import com.google.gson.Gson
import io.heckel.ntfy.db.Action
import io.heckel.ntfy.db.Repository
import io.heckel.ntfy.db.Subscription
import io.heckel.ntfy.util.HttpUtil
import io.heckel.ntfy.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Sends the text the operator typed in the Reply dialog to the endpoint named by the action.
 *
 * The request uses the subscription's own transport, exactly as the ack does:
 * [HttpUtil.requestBuilder] with the subscription's user and custom headers, so a token supplied
 * as a custom Authorization header authenticates the reply too. The action's fixed headers are
 * added on top.
 *
 * Body: {"reply_to": "<sequenceId ?: id>", "message": "<typed text>"}
 *
 * Failures come back as [Result.Failure] with a reason fit to show next to the text, which the
 * dialog keeps. Nothing here retries or discards the typed text.
 */
object ReplyService {
    private const val TAG = "NtfyReplyService"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val gson = Gson()

    private data class ReplyBody(val reply_to: String, val message: String)

    sealed class Result {
        data class Success(val status: Int) : Result()
        data class Failure(val reason: String, val status: Int? = null) : Result()
    }

    suspend fun send(
        context: Context,
        subscription: Subscription,
        action: Action,
        replyTo: String,
        message: String
    ): Result {
        val url = action.url?.takeIf { it.isNotBlank() }
            ?: return Result.Failure("the reply action has no url")
        // A relative url means "this subscription's server", which is where the endpoint lives.
        val resolvedUrl = if (url.startsWith("/")) subscription.baseUrl.trimEnd('/') + url else url
        return withContext(Dispatchers.IO) {
            try {
                val repository = Repository.getInstance(context)
                val user = repository.getUser(subscription.baseUrl)
                val customHeaders = repository.getCustomHeaders(subscription.baseUrl)
                val body = gson.toJson(ReplyBody(replyTo, message))
                val builder = HttpUtil.requestBuilder(resolvedUrl, user, customHeaders)
                    .post(body.toRequestBody(JSON_MEDIA_TYPE))
                action.headers?.forEach { (key, value) ->
                    builder.addHeader(key, value)
                }
                // The TLS config belongs to the subscription's server, not to the action's URL.
                val client = HttpUtil.defaultClient(context, subscription.baseUrl)
                client.newCall(builder.build()).execute().use { response ->
                    if (response.isSuccessful) {
                        Log.d(TAG, "Reply to $replyTo sent: HTTP ${response.code}")
                        Result.Success(response.code)
                    } else {
                        val responseBody = try {
                            response.body?.string()?.trim().orEmpty()
                        } catch (_: Exception) {
                            ""
                        }
                        val suffix = if (responseBody.isEmpty()) "" else ": " + responseBody.take(300)
                        Log.w(TAG, "Reply to $replyTo refused: HTTP ${response.code}")
                        Result.Failure("HTTP ${response.code}$suffix", response.code)
                    }
                }
            } catch (e: Exception) {
                // Offline, DNS, TLS, timeout: say why, and let the dialog keep the text.
                Log.w(TAG, "Reply to $replyTo not sent: ${e.message}", e)
                Result.Failure(e.message ?: e.javaClass.simpleName)
            }
        }
    }
}
