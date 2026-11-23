package io.heckel.ntfy.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import io.heckel.ntfy.R
import io.heckel.ntfy.db.Action
import io.heckel.ntfy.db.Notification
import io.heckel.ntfy.db.Repository
import io.heckel.ntfy.db.Subscription
import io.heckel.ntfy.msg.NotificationService
import io.heckel.ntfy.msg.ReplyService
import io.heckel.ntfy.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The dialog behind a "reply" action button.
 *
 * An Activity with a dialog theme, not an inline RemoteInput: the system takes the text once an
 * inline reply is submitted, so a failed POST could not keep the typed text on screen. A dialog
 * can. The activity is launched directly from PendingIntent.getActivity(), never from a
 * broadcast, because Android 12+ forbids notification trampolines.
 */
class ReplyActivity : AppCompatActivity() {
    private val repository by lazy { Repository.getInstance(this) }
    private lateinit var input: TextInputEditText
    private lateinit var errorView: TextView
    private lateinit var sendButton: MaterialButton
    private lateinit var cancelButton: MaterialButton
    private lateinit var progress: ProgressBar
    private var notification: Notification? = null
    private var action: Action? = null
    private var subscription: Subscription? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_reply)

        input = findViewById(R.id.reply_input)
        errorView = findViewById(R.id.reply_error)
        sendButton = findViewById(R.id.reply_send)
        cancelButton = findViewById(R.id.reply_cancel)
        progress = findViewById(R.id.reply_progress)

        cancelButton.setOnClickListener { finish() }
        sendButton.setOnClickListener { send() }

        val notificationId = intent.getStringExtra(EXTRA_NOTIFICATION_ID)
        val actionId = intent.getStringExtra(EXTRA_ACTION_ID)
        if (notificationId == null || actionId == null) {
            unavailable()
            return
        }
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val n = repository.getNotification(notificationId)
                val a = n?.actions?.firstOrNull { it.id == actionId }
                val s = n?.let { repository.getSubscription(it.subscriptionId) }
                LoadedReply(n, a, s)
            }
            if (!isValid(loaded.notification, loaded.action, loaded.subscription)) {
                unavailable()
                return@launch
            }
            notification = loaded.notification
            action = loaded.action
            subscription = loaded.subscription
            val contextText = loaded.notification?.message?.takeIf { it.isNotBlank() }
                ?: loaded.notification?.title.orEmpty()
            findViewById<TextView>(R.id.reply_context).apply {
                text = contextText
                visibility = if (contextText.isBlank()) View.GONE else View.VISIBLE
            }
            input.requestFocus()
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    private fun isValid(n: Notification?, a: Action?, s: Subscription?): Boolean {
        return n != null && a != null && s != null &&
                a.action.lowercase() == NotificationService.ACTION_REPLY && !a.url.isNullOrBlank()
    }

    private fun unavailable() {
        Toast.makeText(this, R.string.reply_dialog_unavailable, Toast.LENGTH_LONG).show()
        finish()
    }

    private fun send() {
        val n = notification ?: return
        val a = action ?: return
        val s = subscription ?: return
        val message = input.text?.toString() ?: ""
        if (message.isBlank()) {
            showError(getString(R.string.reply_dialog_empty))
            return
        }
        setSending(true)
        val replyTo = n.sequenceId.ifEmpty { n.id }
        lifecycleScope.launch {
            val result = ReplyService.send(this@ReplyActivity, s, a, replyTo, message)
            when (result) {
                is ReplyService.Result.Success -> {
                    Log.d(TAG, "Reply to $replyTo sent: HTTP ${result.status}")
                    Toast.makeText(this@ReplyActivity, R.string.reply_dialog_sent, Toast.LENGTH_SHORT).show()
                    if (a.clear == true) {
                        NotificationService(this@ReplyActivity).cancel(n)
                        repository.markAsReadBySequenceId(s.id, n.sequenceId)
                    }
                    finish()
                }
                is ReplyService.Result.Failure -> {
                    // Keep the dialog and the typed text; say what went wrong.
                    setSending(false)
                    showError(getString(R.string.reply_dialog_failed, result.reason))
                }
            }
        }
    }

    private fun setSending(sending: Boolean) {
        input.isEnabled = !sending
        sendButton.isEnabled = !sending
        cancelButton.isEnabled = !sending
        progress.visibility = if (sending) View.VISIBLE else View.GONE
        sendButton.setText(if (sending) R.string.reply_dialog_sending else R.string.reply_dialog_send)
        if (sending) {
            errorView.visibility = View.GONE
        }
    }

    private fun showError(message: String) {
        errorView.text = message
        errorView.visibility = View.VISIBLE
    }

    private data class LoadedReply(
        val notification: Notification?,
        val action: Action?,
        val subscription: Subscription?
    )

    companion object {
        const val EXTRA_NOTIFICATION_ID = "notificationId"
        const val EXTRA_ACTION_ID = "actionId"
        private const val TAG = "NtfyReplyActivity"

        fun intent(context: Context, notification: Notification, action: Action): Intent {
            return Intent(context, ReplyActivity::class.java).apply {
                putExtra(EXTRA_NOTIFICATION_ID, notification.id)
                putExtra(EXTRA_ACTION_ID, action.id)
            }
        }
    }
}
