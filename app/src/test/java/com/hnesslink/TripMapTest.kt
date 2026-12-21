package com.hnesslink

import com.hnesslink.ride.TrackPoint
import com.hnesslink.ui.SpeedBand
import com.hnesslink.ui.TripMapColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TripMapTest {

    private fun point(lat: Double, lon: Double, speedKmh: Double) = TrackPoint(
        latitude = lat,
        longitude = lon,
        altitudeMeters = 900.0,
        timeMs = 1_760_000_000_000L + (lat * 1000).toLong(),
        speedMps = (speedKmh / 3.6).toFloat(),
    )

    private val track = listOf(
        point(12.9716, 77.5946, 10.0),
        point(12.9720, 77.5950, 40.0),
        point(12.9730, 77.5960, 70.0),
        point(12.9740, 77.5970, 28.0),
    )

    @Test
    fun segmentsMatchRecordedTrackPointsInOrder() {
        val segments = TripMapColors.segmentsFor(track)
        assertEquals(track.size - 1, segments.size)
        for (i in segments.indices) {
            assertEquals(track[i].latitude, segments[i].startLat, 1e-9)
            assertEquals(track[i].longitude, segments[i].startLon, 1e-9)
            assertEquals(track[i + 1].latitude, segments[i].endLat, 1e-9)
            assertEquals(track[i + 1].longitude, segments[i].endLon, 1e-9)
        }
    }

    @Test
    fun speedBandsUseThirtyAndSixtyThresholds() {
        assertEquals(SpeedBand.SLOW, TripMapColors.bandForSpeedKmh(29.9))
        assertEquals(SpeedBand.SLOW, TripMapColors.bandForSpeedKmh(0.0))
        assertEquals(SpeedBand.MEDIUM, TripMapColors.bandForSpeedKmh(30.0))
        assertEquals(SpeedBand.MEDIUM, TripMapColors.bandForSpeedKmh(60.0))
        assertEquals(SpeedBand.FAST, TripMapColors.bandForSpeedKmh(60.1))

        val segments = TripMapColors.segmentsFor(track)
        assertEquals(SpeedBand.MEDIUM, segments[0].band) // 40 km/h at second point
        assertEquals(SpeedBand.FAST, segments[1].band)   // 70 km/h
        assertEquals(SpeedBand.SLOW, segments[2].band)   // 28 km/h
        assertEquals(TripMapColors.MEDIUM_COLOR, segments[0].colorArgb)
        assertEquals(TripMapColors.FAST_COLOR, segments[1].colorArgb)
        assertEquals(TripMapColors.SLOW_COLOR, segments[2].colorArgb)
        assertNotEquals(segments[0].colorArgb, segments[1].colorArgb)
    }

    @Test
    fun shortTracksHaveNoSegments() {
        assertTrue(TripMapColors.segmentsFor(emptyList()).isEmpty())
        assertTrue(TripMapColors.segmentsFor(listOf(track.first())).isEmpty())
        assertEquals(1, TripMapColors.segmentsFor(track.take(2)).size)
    }
}
