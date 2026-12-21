package com.hnesslink.assist

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import com.hnesslink.HnessLinkApp
import com.hnesslink.ble.LogDirection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.ArrayDeque
import java.util.Locale

data class ActiveCall(
    val key: String,
    val caller: String,
    val answer: PendingIntent?,
    val decline: PendingIntent?,
)

data class ActiveMessage(
    val key: String,
    val sender: String,
    val text: String,
    val packageName: String,
    val openIntent: PendingIntent?,
)

data class AssistState(
    val activeCall: ActiveCall? = null,
    val activeMessage: ActiveMessage? = null,
)

/**
 * Phase 4: calls, SMS and WhatsApp.
 *
 * Reads call and message notifications through the notification listener,
 * speaks them with TTS, and lets the handlebar buttons answer/reject a call or
 * start a reply/dismiss a message.
 */
class RiderAssistant(context: Context) {

    private val appContext = context.applicationContext
    private val settings get() = HnessLinkApp.from(appContext).settings
    private val handler = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(AssistState())
    val state: StateFlow<AssistState> = _state.asStateFlow()

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var speechRate: Float = 1.0f

    /** Voice speed set in Settings (0.5x to 2.0x). */
    fun setSpeechRate(rate: Float) {
        speechRate = rate.coerceIn(0.5f, 2.0f)
        try {
            tts?.setSpeechRate(speechRate)
        } catch (_: Exception) {
            // Engine not ready.
        }
    }
    private val pendingSpeech = ArrayDeque<String>()
    private var lastAnnounced: String? = null

    // ---------------------------------------------------------------------
    // Text to speech
    // ---------------------------------------------------------------------

    fun speak(text: String) {
        if (text.isBlank()) return
        handler.post { speakMain(text) }
    }

    fun stopSpeaking() {
        handler.post {
            pendingSpeech.clear()
            try {
                tts?.stop()
            } catch (_: Exception) {
                // Engine not ready.
            }
        }
    }

    private fun speakMain(text: String) {
        val engine = ensureTts()
        if (ttsReady && engine != null) {
            try {
                engine.speak(text, TextToSpeech.QUEUE_ADD, null, "hnesslink")
            } catch (_: Exception) {
                // Ignore TTS errors so the app never crashes.
            }
        } else {
            pendingSpeech.addLast(text)
        }
    }

    private fun ensureTts(): TextToSpeech? {
        if (tts == null) {
            tts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    try {
                        tts?.language = Locale.getDefault()
                    } catch (_: Exception) {
                        // Keep the default engine language.
                    }
                    ttsReady = true
                    try {
                        tts?.setSpeechRate(speechRate)
                    } catch (_: Exception) {
                        // Keep default rate.
                    }
                    while (pendingSpeech.isNotEmpty()) {
                        try {
                            tts?.speak(pendingSpeech.removeFirst(), TextToSpeech.QUEUE_ADD, null, "hnesslink")
                        } catch (_: Exception) {
                            pendingSpeech.clear()
                        }
                    }
                }
            }
        }
        return tts
    }

    // ---------------------------------------------------------------------
    // Notification listener hooks
    // ---------------------------------------------------------------------

    /** Returns true if the notification belongs to calls or messages. */
    fun onNotification(context: Context, sbn: StatusBarNotification): Boolean {
        val notification = sbn.notification ?: return false
        if (sbn.packageName == appContext.packageName) return false
        val extras = notification.extras

        // Incoming call.
        if (notification.category == Notification.CATEGORY_CALL) {
            val actions = notification.actions.orEmpty()
            val answer = findAction(actions, listOf("answer", "accept"))
            val decline = findAction(actions, listOf("decline", "reject", "dismiss"))
            if (answer == null && decline == null) return true // ongoing call, not incoming
            val caller = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
                ?: "unknown number"
            val dedupe = "${sbn.key}|$caller"
            if (lastAnnounced != dedupe) {
                lastAnnounced = dedupe
                _state.update {
                    it.copy(
                        activeCall = ActiveCall(
                            key = sbn.key,
                            caller = caller,
                            answer = answer?.actionIntent,
                            decline = decline?.actionIntent,
                        ),
                    )
                }
                if (settings.state.value.speakCalls) {
                    speak("Incoming call from $caller")
                }
            }
            return true
        }

        // SMS and WhatsApp only.
        val whatsapp = sbn.packageName == WHATSAPP_PACKAGE
        val sms = !whatsapp && sbn.packageName == defaultSmsPackage(context)
        if (!whatsapp && !sms) return false

        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
            ?.takeIf { it.isNotEmpty() } ?: return true
        val text = extractMessageText(notification).trim()
        if (text.isEmpty()) return true
        val dedupe = "${sbn.key}|$sender|$text"
        if (lastAnnounced == dedupe) return true
        lastAnnounced = dedupe
        _state.update {
            it.copy(
                activeMessage = ActiveMessage(
                    key = sbn.key,
                    sender = sender,
                    text = text,
                    packageName = sbn.packageName,
                    openIntent = notification.contentIntent,
                ),
            )
        }
        if (settings.state.value.speakMessages) {
            val spoken = if (text.length > 200) text.take(200) + "..." else text
            speak("Message from $sender. $spoken")
        }
        return true
    }

    fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        _state.update { current ->
            current.copy(
                activeCall = current.activeCall?.takeIf { it.key != sbn.key },
                activeMessage = current.activeMessage?.takeIf { it.key != sbn.key },
            )
        }
    }

    // ---------------------------------------------------------------------
    // Screen actions (Call and Message screens)
    // ---------------------------------------------------------------------

    fun answerActiveCall() {
        val call = _state.value.activeCall ?: return
        sendAction(call.answer, "answer") { _, _ -> }
        _state.update { it.copy(activeCall = null) }
    }

    fun declineActiveCall() {
        val call = _state.value.activeCall ?: return
        sendAction(call.decline, "decline") { _, _ -> }
        _state.update { it.copy(activeCall = null) }
    }

    fun dismissActiveMessage() {
        stopSpeaking()
        _state.update { it.copy(activeMessage = null) }
    }

    fun openActiveMessageReply() {
        val message = _state.value.activeMessage ?: return
        stopSpeaking()
        openReply(appContext, message) { _, _ -> }
        _state.update { it.copy(activeMessage = null) }
    }

    // ---------------------------------------------------------------------
    // Handlebar buttons
    // ---------------------------------------------------------------------

    /**
     * Returns true when the button was used for a call or message, so the
     * media handler must not run.
     */
    fun handleButton(context: Context, code: Int, log: (LogDirection, String) -> Unit): Boolean {
        val current = _state.value
        val call = current.activeCall
        if (call != null) {
            return when (code) {
                BUTTON_SELECT -> {
                    sendAction(call.answer, "answer", log)
                    log(LogDirection.INFO, "Call: answered ${call.caller} (enter).")
                    _state.update { it.copy(activeCall = null) }
                    true
                }

                BUTTON_BACK -> {
                    sendAction(call.decline, "decline", log)
                    log(LogDirection.INFO, "Call: rejected ${call.caller} (back).")
                    _state.update { it.copy(activeCall = null) }
                    true
                }

                else -> false
            }
        }

        val message = current.activeMessage
        if (message != null) {
            return when (code) {
                BUTTON_SELECT -> {
                    stopSpeaking()
                    openReply(context, message, log)
                    _state.update { it.copy(activeMessage = null) }
                    true
                }

                BUTTON_BACK -> {
                    stopSpeaking()
                    log(LogDirection.INFO, "Message from ${message.sender}: dismissed (back).")
                    _state.update { it.copy(activeMessage = null) }
                    true
                }

                else -> false
            }
        }
        return false
    }

    private fun openReply(context: Context, message: ActiveMessage, log: (LogDirection, String) -> Unit) {
        try {
            if (message.packageName == WHATSAPP_PACKAGE) {
                val launch = context.packageManager.getLaunchIntentForPackage(WHATSAPP_PACKAGE)
                val intent = launch ?: Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                    setPackage(WHATSAPP_PACKAGE)
                }
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            } else {
                val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
            log(LogDirection.INFO, "Message from ${message.sender}: reply opened (enter).")
        } catch (e: Exception) {
            log(LogDirection.ERROR, "Reply could not open: ${e.message}.")
        }
    }

    private fun sendAction(action: PendingIntent?, name: String, log: (LogDirection, String) -> Unit) {
        if (action == null) {
            log(LogDirection.ERROR, "Call $name failed: the phone did not provide that action.")
            return
        }
        try {
            action.send()
        } catch (e: Exception) {
            log(LogDirection.ERROR, "Call $name failed: ${e.message}.")
        }
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private fun findAction(actions: Array<out Notification.Action>, words: List<String>): Notification.Action? =
        actions.firstOrNull { action ->
            val title = action.title?.toString()?.lowercase(Locale.US).orEmpty()
            words.any { title.contains(it) }
        }

    private fun extractMessageText(notification: Notification): String {
        val extras = notification.extras
        val candidates = listOf(
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            (extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES) ?: emptyArray())
                .joinToString(" ") { it.toString() },
        )
        return candidates.firstOrNull { !it.isNullOrBlank() }.orEmpty()
    }

    private fun defaultSmsPackage(context: Context): String? = try {
        Telephony.Sms.getDefaultSmsPackage(context)
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val WHATSAPP_PACKAGE = "com.whatsapp"
        private const val BUTTON_BACK = 0x03
        private const val BUTTON_SELECT = 0x04
    }
}
