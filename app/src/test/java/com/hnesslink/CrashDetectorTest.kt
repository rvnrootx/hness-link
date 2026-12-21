package com.hnesslink

import com.hnesslink.crash.CrashDetectorCore
import com.hnesslink.crash.SosSender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashDetectorTest {

    @Test
    fun spikeToFiveGWithSeventyDegreeTiltTriggersAfterDebounce() {
        val core = CrashDetectorCore()
        var triggeredAt = -1L
        // Rest for 200 ms: 0 g linear, small tilt.
        var t = 0L
        while (t < 200L) {
            assertFalse(core.onSample(t, 0.0, 5.0))
            t += 5L // 200 Hz
        }
        // Crash: 5 g linear acceleration and 70 degree tilt hold for 600 ms.
        val crashStart = t
        while (t <= crashStart + 600L) {
            if (core.onSample(t, 5.0, 70.0) && triggeredAt < 0) triggeredAt = t
            t += 5L
        }
        assertTrue("expected a crash trigger", triggeredAt >= 0)
        assertTrue("trigger must wait for the 500 ms debounce", triggeredAt - crashStart >= 500L)
    }

    @Test
    fun threeGSpikeDoesNotTrigger() {
        val core = CrashDetectorCore()
        var t = 0L
        while (t <= 1_000L) {
            assertFalse(core.onSample(t, 3.0, 70.0))
            t += 5L
        }
    }

    @Test
    fun highGWithoutEnoughTiltDoesNotTrigger() {
        val core = CrashDetectorCore()
        var t = 0L
        while (t <= 1_000L) {
            assertFalse(core.onSample(t, 8.0, 30.0))
            t += 5L
        }
    }

    @Test
    fun shortSpikeThenCalmDoesNotTrigger() {
        val core = CrashDetectorCore()
        assertFalse(core.onSample(0L, 6.0, 80.0))
        var t = 50L
        while (t <= 1_200L) {
            assertFalse(core.onSample(t, 0.2, 10.0))
            t += 50L
        }
    }

    @Test
    fun tiltAngleFromAccelerometer() {
        // Upright: gravity only on Z.
        assertEquals(0.0, CrashDetectorCore.tiltAngleDeg(0.0, 0.0, 9.81), 0.01)
        // Tilted 70 degrees: ax = g*sin70, az = g*cos70.
        val ax = 9.81 * kotlin.math.sin(Math.toRadians(70.0))
        val az = 9.81 * kotlin.math.cos(Math.toRadians(70.0))
        assertEquals(70.0, CrashDetectorCore.tiltAngleDeg(ax, 0.0, az), 0.1)
    }

    @Test
    fun phoneNumberValidation() {
        assertTrue(SosSender.isValidPhoneNumber("+91 98765 43210"))
        assertTrue(SosSender.isValidPhoneNumber("9876543210"))
        assertTrue(SosSender.isValidPhoneNumber("+1-555-123-4567"))
        assertFalse(SosSender.isValidPhoneNumber("12345"))
        assertFalse(SosSender.isValidPhoneNumber("abcdefghij"))
        assertFalse(SosSender.isValidPhoneNumber(""))
        assertFalse(SosSender.isValidPhoneNumber("98765+43210"))
    }

    @Test
    fun sosMessageHasMapLinkOrFallback() {
        val withLocation = SosSender.buildMessage(12.971599, 77.594566)
        assertEquals(
            "Possible crash. Location: https://maps.google.com/?q=12.971599,77.594566. Sent by HnessLink.",
            withLocation,
        )
        assertEquals(
            "Possible crash. Location unavailable. Sent by HnessLink.",
            SosSender.buildMessage(null, null),
        )
    }
}
