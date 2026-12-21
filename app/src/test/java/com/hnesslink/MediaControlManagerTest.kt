package com.hnesslink

import com.hnesslink.media.ActiveSessionSource
import com.hnesslink.media.MediaControlManager
import com.hnesslink.media.MediaControlState
import com.hnesslink.media.MediaSessionHandle
import com.hnesslink.media.MediaTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaControlManagerTest {

    private class FakeTransport(
        override val packageName: String,
        override val title: String? = "Song",
        override var isPlaying: Boolean = true,
    ) : MediaTransport {
        override var onChanged: (() -> Unit)? = null
        val calls = mutableListOf<String>()

        override fun play() {
            calls += "play"
            isPlaying = true
        }

        override fun pause() {
            calls += "pause"
            isPlaying = false
        }

        override fun skipToNext() {
            calls += "skipToNext"
        }

        override fun skipToPrevious() {
            calls += "skipToPrevious"
        }

        override fun release() {
            calls += "release"
        }
    }

    private fun manager(
        sessions: List<MediaSessionHandle>,
        factory: (MediaSessionHandle) -> MediaTransport?,
        logs: MutableList<String> = mutableListOf(),
    ): MediaControlManager = MediaControlManager(
        source = ActiveSessionSource { sessions },
        transportFactory = factory,
        log = { _, message -> logs += message },
    )

    @Test
    fun skipNextCallsTransportControlsSkipToNext() {
        val fakeToken = Any()
        val transport = FakeTransport("com.spotify.music")
        val manager = manager(
            sessions = listOf(MediaSessionHandle(fakeToken, "com.spotify.music")),
            factory = { transport },
        )

        manager.start()
        assertTrue(manager.skipNext())
        assertEquals(listOf("skipToNext"), transport.calls)
    }

    @Test
    fun skipPreviousAndToggleUseTheActiveSession() {
        val transport = FakeTransport("com.google.android.apps.youtube.music", isPlaying = true)
        val manager = manager(
            sessions = listOf(MediaSessionHandle("token", "com.google.android.apps.youtube.music")),
            factory = { transport },
        )

        manager.start()
        assertTrue(manager.skipPrevious())
        assertTrue(manager.togglePlayPause()) // was playing -> pause
        assertTrue(manager.togglePlayPause()) // was paused -> play

        assertEquals(listOf("skipToPrevious", "pause", "play"), transport.calls)
        assertEquals(
            MediaControlState(
                activePackage = "com.google.android.apps.youtube.music",
                title = "Song",
                playing = true,
            ),
            manager.state.value,
        )
    }

    @Test
    fun noActiveSessionDoesNothingAndLogs() {
        val logs = mutableListOf<String>()
        val manager = manager(sessions = emptyList(), factory = { null }, logs = logs)

        manager.start()
        assertFalse(manager.skipNext())
        assertFalse(manager.togglePlayPause())
        assertTrue(logs.any { it.contains("No active media session", ignoreCase = true) })
    }

    @Test
    fun switchingPlayerReconnectsController() {
        var sessions = listOf(MediaSessionHandle("a", "com.spotify.music"))
        val first = FakeTransport("com.spotify.music")
        val second = FakeTransport("com.google.android.apps.youtube.music")
        val manager = MediaControlManager(
            source = ActiveSessionSource { sessions },
            transportFactory = { handle ->
                if (handle.packageName == "com.spotify.music") first else second
            },
            log = { _, _ -> },
        )

        manager.start()
        assertTrue(manager.skipNext())
        assertEquals(listOf("skipToNext"), first.calls)

        sessions = listOf(MediaSessionHandle("b", "com.google.android.apps.youtube.music"))
        manager.refresh()
        assertTrue(manager.skipNext())
        assertEquals(listOf("skipToNext", "release"), first.calls)
        assertEquals(listOf("skipToNext"), second.calls)
    }
}
