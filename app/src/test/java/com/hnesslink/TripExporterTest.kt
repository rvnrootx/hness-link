package com.hnesslink

import com.hnesslink.export.TripExporter
import com.hnesslink.ride.PlaceResolver
import com.hnesslink.ride.TrackPoint
import com.hnesslink.ride.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripExporterTest {

    private val trip = Trip(
        id = 7L,
        startedAt = 1_760_000_000_000L,
        endedAt = 1_760_000_600_000L,
        durationMs = 600_000L,
        distanceMeters = 5_500f,
        avgSpeedKmh = 33f,
        maxSpeedKmh = 72f,
        startLat = 12.9716,
        startLon = 77.5946,
        endLat = 12.9816,
        endLon = 77.6046,
        startPlace = "MG Road, Bengaluru",
        endPlace = "Indiranagar, Bengaluru",
        endedOnPowerOff = true,
    )

    private val track = listOf(
        TrackPoint(12.9716, 77.5946, 900.0, 1_760_000_000_000L, 10f / 3.6f),
        TrackPoint(12.9816, 77.6046, 910.0, 1_760_000_600_000L, 20f / 3.6f),
    )

    @Test
    fun gpxHasTrackPointsAndTripMetadata() {
        val gpx = TripExporter.buildGpx(trip, track)
        assertTrue(gpx.startsWith("<?xml version=\"1.0\""))
        assertTrue(gpx.contains("<trk>"))
        assertTrue(gpx.contains("<trkpt lat=\"12.971600\" lon=\"77.594600\">"))
        assertTrue(gpx.contains("<trkpt lat=\"12.981600\" lon=\"77.604600\">"))
        assertTrue(gpx.contains("<name>${TripExporter.tripName(trip)}</name>"))
        assertTrue(gpx.contains("MG Road, Bengaluru to Indiranagar, Bengaluru"))
        assertTrue(gpx.contains("<time>2025-10-09T08:53:20Z</time>"))
        assertTrue(gpx.contains("<speed>10.00</speed>"))
    }

    @Test
    fun csvHasHeaderAndRowsWithSpeed() {
        val csv = TripExporter.buildCsv(trip, track)
        val lines = csv.trim().lines()
        assertEquals("time,lat,lon,speed_kmh,altitude_m", lines[0])
        assertEquals(3, lines.size)
        assertTrue(lines[1].startsWith("2025-10-09T08:53:20Z,12.971600,77.594600,10.0,900.0"))
        assertTrue(lines[2].startsWith("2025-10-09T09:03:20Z,12.981600,77.604600,20.0,910.0"))
    }

    @Test
    fun allExportsCombineEveryTrip() {
        val second = trip.copy(
            id = 8L,
            startPlace = "A, B",
            endPlace = "C, D",
            startedAt = 1_760_001_000_000L,
            endedAt = 1_760_001_600_000L,
        )
        val tracks = mapOf(7L to track, 8L to track.map { it.copy(timeMs = it.timeMs + 1_000_000L) })
        val allGpx = TripExporter.buildAllGpx(listOf(trip, second), tracks)
        assertEquals(2, Regex("<trk>").findAll(allGpx).count())
        assertEquals(4, Regex("<trkpt ").findAll(allGpx).count())

        val allCsv = TripExporter.buildAllCsv(listOf(trip, second), tracks)
        val lines = allCsv.trim().lines()
        assertTrue(lines[0].startsWith("trip_id,started_at,ended_at,start_place,end_place,time"))
        assertEquals(5, lines.size)
        assertTrue(lines[1].startsWith("7,"))
        assertTrue(lines[3].startsWith("8,"))
    }

    @Test
    fun nominatimReplyBecomesShortPlaceName() {
        val json = """
            {
              "display_name": "12, MG Road, Bengaluru, Karnataka, India",
              "address": {
                "road": "MG Road",
                "suburb": "Bengaluru",
                "city": "Bengaluru",
                "country": "India"
              }
            }
        """.trimIndent()
        assertEquals("MG Road, Bengaluru", PlaceResolver.parseNominatim(json))
    }

    @Test
    fun nominatimWithoutAddressFallsBackToDisplayName() {
        val json = """{"display_name": "Somewhere, India"}"""
        assertEquals("Somewhere, India", PlaceResolver.parseNominatim(json))
        assertFalse(PlaceResolver.formatCoords(12.9716, 77.5946).isBlank())
    }
}
