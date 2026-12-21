package com.hnesslink.media

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import com.hnesslink.ble.LogDirection
import com.hnesslink.nav.GoogleMapsNavigationListener
import com.hnesslink.util.Logger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One active media session as seen by the app. [token] is a MediaSession.Token on Android. */
data class MediaSessionHandle(
    val token: Any?,
    val packageName: String,
)

/** Supplies the current active media sessions, most recent first. */
fun interface ActiveSessionSource {
    fun current(): List<MediaSessionHandle>
}

/** Thin transport wrapper so the manager logic can be tested without Android. */
interface MediaTransport {
    val packageName: String
    val title: String?
    val artist: String? get() = null
    val isPlaying: Boolean
    var onChanged: (() -> Unit)?
    fun play()
    fun pause()
    fun skipToNext()
    fun skipToPrevious()
    fun release()
}

data class MediaControlState(
    val activePackage: String? = null,
    val title: String? = null,
    val playing: Boolean = false,
    val artist: String? = null,
)

/**
 * Feature 1: handlebar media transport controls.
 *
 * Finds the active MediaSession, connects a MediaController to it and sends
 * play/pause/next/previous to that player. It is started by the foreground
 * service (BikeConnectionService) so the controller stays connected with the
 * screen off. If no media session is active, the operations return false and
 * the caller can fall back to a plain media key event.
 */
class MediaControlManager(
    private val source: ActiveSessionSource,
    private val transportFactory: (MediaSessionHandle) -> MediaTransport?,
    private val log: (LogDirection, String) -> Unit,
    private val onStartListening: (((() -> Unit) -> Unit))? = null,
    private val onStopListening: (() -> Unit)? = null,
) {

    constructor(context: Context, log: (LogDirection, String) -> Unit) : this(
        source = AndroidMediaSessions.source(context),
        transportFactory = { handle -> AndroidMediaSessions.createTransport(context, handle) },
        log = log,
        onStartListening = { onChanged -> AndroidMediaSessions.startListening(context, onChanged) },
        onStopListening = { AndroidMediaSessions.stopListening() },
    )

    private val _state = MutableStateFlow(MediaControlState())
    val state: StateFlow<MediaControlState> = _state.asStateFlow()

    /** Preferred player package. When null or not active, any active session is used. */
    @Volatile
    var preferredPackage: String? = null

    private var transport: MediaTransport? = null
    private var started = false
    private var noSessionLogged = false
    private var lastError: String? = null

    /** Start listening for active session changes. Idempotent. */
    @Synchronized
    fun start() {
        if (started) return
        started = true
        try {
            onStartListening?.invoke { refresh() }
        } catch (e: Exception) {
            log(LogDirection.ERROR, "Media session listener failed: ${e.message}.")
        }
        refresh()
    }

    /** Stop listening and drop the controller. Idempotent. */
    @Synchronized
    fun stop() {
        if (!started) return
        started = false
        try {
            onStopListening?.invoke()
        } catch (_: Exception) {
            // Listener may already be gone.
        }
        releaseTransportLocked()
        _state.value = MediaControlState()
    }

    /** Re-read the active sessions and reconnect the controller when the player changes. */
    @Synchronized
    fun refresh() {
        val handles = try {
            source.current()
        } catch (e: Exception) {
            logErrorOnce("Media session lookup failed: ${e.message}")
            emptyList()
        }
        if (handles.isEmpty()) {
            releaseTransportLocked()
            _state.value = MediaControlState()
            if (!noSessionLogged) {
                noSessionLogged = true
                log(LogDirection.INFO, "No active media session.")
            }
            return
        }
        noSessionLogged = false

        val current = transport
        val preferred = preferredPackage?.takeIf { it.isNotBlank() }
        val keep = current != null &&
            handles.any { it.packageName.isNotBlank() && it.packageName == current.packageName } &&
            (preferred == null || current.packageName == preferred || handles.none { it.packageName == preferred })
        if (!keep) {
            releaseTransportLocked()
            val handle = handles.firstOrNull { preferred != null && it.packageName == preferred }
                ?: handles.firstOrNull { it.packageName.isNotBlank() }
                ?: handles.first()
            val created = try {
                transportFactory(handle)
            } catch (e: Exception) {
                log(LogDirection.ERROR, "Media controller failed: ${e.message}.")
                null
            }
            if (created != null) {
                transport = created
                created.onChanged = { refreshState() }
                log(
                    LogDirection.INFO,
                    "Media controller connected to ${created.packageName.ifBlank { "active player" }}.",
                )
            } else {
                logErrorOnce("No media controller for ${handle.packageName.ifBlank { "player" }}.")
            }
        }
        refreshStateLocked()
    }

    fun play(): Boolean = runOnTransport("play") { it.play(); "play" }

    fun pause(): Boolean = runOnTransport("pause") { it.pause(); "pause" }

    fun skipNext(): Boolean = runOnTransport("next") { it.skipToNext(); "next track" }

    fun skipPrevious(): Boolean = runOnTransport("previous") { it.skipToPrevious(); "previous track" }

    /** Play when paused/stopped, pause when playing. */
    fun togglePlayPause(): Boolean = runOnTransport("play/pause") { t ->
        if (t.isPlaying) {
            t.pause()
            "pause"
        } else {
            t.play()
            "play"
        }
    }

    @Synchronized
    private fun runOnTransport(actionName: String, block: (MediaTransport) -> String): Boolean {
        if (transport == null && !started) start()
        if (transport == null) refresh()
        val t = transport
        if (t == null) {
            log(
                LogDirection.INFO,
                "Media $actionName ignored: no active media session.",
            )
            return false
        }
        return try {
            val done = block(t)
            log(
                LogDirection.INFO,
                "Media: $done sent to ${t.packageName.ifBlank { "active player" }}.",
            )
            refreshStateLocked()
            true
        } catch (e: Exception) {
            log(LogDirection.ERROR, "Media $actionName failed: ${e.message}.")
            false
        }
    }

    @Synchronized
    private fun refreshState() {
        refreshStateLocked()
    }

    private fun refreshStateLocked() {
        val t = transport
        _state.value = if (t == null) {
            MediaControlState()
        } else {
            MediaControlState(
                activePackage = t.packageName.ifBlank { null },
                title = t.title,
                playing = t.isPlaying,
                artist = t.artist,
            )
        }
    }

    private fun releaseTransportLocked() {
        val t = transport ?: return
        transport = null
        t.onChanged = null
        try {
            t.release()
        } catch (_: Exception) {
            // Controller may already be disconnected.
        }
    }

    private fun logErrorOnce(message: String) {
        if (lastError == message) return
        lastError = message
        log(LogDirection.ERROR, message)
    }
}

/**
 * Android side of the media session lookup. Uses the app's notification
 * listener component, because getActiveSessions() needs notification access.
 */
internal object AndroidMediaSessions {

    private var listenerManager: MediaSessionManager? = null
    private var listener: MediaSessionManager.OnActiveSessionsChangedListener? = null

    private fun listenerComponent(context: Context): ComponentName =
        ComponentName(context, GoogleMapsNavigationListener::class.java)

    fun source(context: Context): ActiveSessionSource {
        val appContext = context.applicationContext
        return ActiveSessionSource {
            val msm = appContext.getSystemService(MediaSessionManager::class.java)
                ?: return@ActiveSessionSource emptyList()
            try {
                msm.getActiveSessions(listenerComponent(appContext)).map { controller ->
                    MediaSessionHandle(controller.sessionToken, controller.packageName.orEmpty())
                }
            } catch (_: SecurityException) {
                // Notification access is off, so Android hides the active sessions.
                emptyList()
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    fun startListening(context: Context, onChanged: () -> Unit) {
        val appContext = context.applicationContext
        val msm = appContext.getSystemService(MediaSessionManager::class.java) ?: return
        val changed = MediaSessionManager.OnActiveSessionsChangedListener { onChanged() }
        try {
            msm.addOnActiveSessionsChangedListener(changed, listenerComponent(appContext))
            listenerManager = msm
            listener = changed
        } catch (e: SecurityException) {
            Logger.info("Media session listener not allowed: ${e.message}. Allow notification access.")
        } catch (_: Exception) {
            // Leave the listener off; operations still refresh on demand.
        }
    }

    fun stopListening() {
        val msm = listenerManager
        val changed = listener
        listenerManager = null
        listener = null
        if (msm != null && changed != null) {
            try {
                msm.removeOnActiveSessionsChangedListener(changed)
            } catch (_: Exception) {
                // Android may have already dropped the listener.
            }
        }
    }

    fun createTransport(context: Context, handle: MediaSessionHandle): MediaTransport? {
        val token = handle.token as? MediaSession.Token ?: return null
        return try {
            MediaControllerTransport(context, token)
        } catch (e: Exception) {
            Logger.error("MediaController could not connect: ${e.message}.")
            null
        }
    }
}

/** MediaController wrapper for the active session. */
private class MediaControllerTransport(
    context: Context,
    token: MediaSession.Token,
) : MediaTransport {

    private val controller = MediaController(context, token)

    override val packageName: String get() = controller.packageName.orEmpty()

    override val title: String?
        get() = controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)

    override val artist: String?
        get() = controller.metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: controller.metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)

    override val isPlaying: Boolean
        get() = controller.playbackState?.state == PlaybackState.STATE_PLAYING

    override var onChanged: (() -> Unit)? = null

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            onChanged?.invoke()
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            onChanged?.invoke()
        }

        override fun onSessionDestroyed() {
            onChanged?.invoke()
        }
    }

    init {
        controller.registerCallback(callback, Handler(Looper.getMainLooper()))
    }

    override fun play() {
        controller.transportControls.play()
    }

    override fun pause() {
        controller.transportControls.pause()
    }

    override fun skipToNext() {
        controller.transportControls.skipToNext()
    }

    override fun skipToPrevious() {
        controller.transportControls.skipToPrevious()
    }

    override fun release() {
        try {
            controller.unregisterCallback(callback)
        } catch (_: Exception) {
            // Controller may already be released.
        }
    }
}
