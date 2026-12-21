package com.hnesslink

import com.hnesslink.export.FuelEconomyCalculator
import com.hnesslink.export.FuelEconomyStore
import com.hnesslink.export.GpxExporter
import com.hnesslink.ride.TrackPoint
import com.hnesslink.ride.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class FuelEconomyGpxTest {

    private fun sampleTrip(): Trip {
        val start = 1_760_000_000_000L
        return Trip(
            id = 7,
            startedAt = start,
            endedAt = start + 30 * 60_000L,
            durationMs = 30 * 60_000L,
            distanceMeters = 20_000f,
            avgSpeedKmh = 40f,
            maxSpeedKmh = 62f,
            fuelLitres = 0.5f,
            track = listOf(
                TrackPoint(12.9716, 77.5946, 920.0, start, 0f),
                TrackPoint(12.9750, 77.5990, 925.5, start + 30_000L, 11.11f),
                TrackPoint(12.9800, 77.6020, 930.0, start + 60_000L, 13.89f),
            ),
        )
    }

    @Test
    fun perRideKmPerLitre() {
        val economy = FuelEconomyCalculator.compute(20.0, 0.5)
        assertNotNull(economy)
        assertEquals(40.0, economy!!.kmPerLitre, 1e-6)
        assertEquals(2.5, economy.litresPer100Km, 1e-6)
    }

    @Test
    fun perRideFromTripMatchesStoredFuel() {
        val trip = sampleTrip()
        val economy = FuelEconomyCalculator.perRide(trip)
        assertNotNull(economy)
        assertEquals(40.0, economy!!.kmPerLitre, 1e-4)
    }

    @Test
    fun lifetimeSumsAllTrips() {
        val a = sampleTrip()
        val b = sampleTrip().copy(id = 8, distanceMeters = 30_000f, fuelLitres = 0.5f)
        val economy = FuelEconomyCalculator.lifetime(listOf(a, b))
        assertNotNull(economy)
        // 50 km / 1 L = 50 km/L
        assertEquals(50.0, economy!!.kmPerLitre, 1e-4)
    }

    @Test
    fun invalidFuelReturnsNull() {
        assertNull(FuelEconomyCalculator.compute(10.0, 0.0))
        assertNull(FuelEconomyCalculator.lifetime(emptyList()))
    }

    @Test
    fun gpxHasValidStructureAndRideStats() {
        val trip = sampleTrip()
        val gpx = GpxExporter.buildGpx(trip)

        assertTrue(gpx.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"))
        assertTrue(gpx.contains("<gpx version=\"1.1\" creator=\"HnessLink\" xmlns=\"http://www.topografix.com/GPX/1/1\">"))
        assertTrue(gpx.contains("<metadata>"))
        assertTrue(gpx.contains("Fuel economy 40.0 km/L"))
        assertTrue(gpx.contains("Distance 20.00 km"))
        assertTrue(gpx.contains("<trk>"))
        assertTrue(gpx.contains("<trkseg>"))
        assertTrue(gpx.contains("</gpx>"))

        val points = Regex("""<trkpt lat="([^"]+)" lon="([^"]+)"><ele>([^<]+)</ele><time>([^<]+)</time><speed>([^<]+)</speed></trkpt>""")
            .findAll(gpx).map { it.groupValues }.toList()
        assertEquals(3, points.size)
        assertEquals("12.971600", points[0][1])
        assertEquals("77.594600", points[0][2])
        assertEquals("920.0", points[0][3])
        assertTrue(abs(points[1][5].toDouble() - 11.11) < 1e-6)
    }

    @Test
    fun economyStoreRoundTripsJsonInFilesDir() {
        val file = File.createTempFile("fuel_economy", ".json")
        file.delete()
        val store = FuelEconomyStore(file)
        val economy = FuelEconomyCalculator.compute(20.0, 0.5)!!
        assertTrue(store.add(economy))
        assertTrue(store.add(FuelEconomyCalculator.compute(45.0, 1.0)!!))

        val loaded = store.load()
        assertEquals(2, loaded.size)
        assertEquals(40.0, loaded[0].kmPerLitre, 1e-6)
        assertEquals(45.0, loaded[1].kmPerLitre, 1e-6)
        file.delete()
    }
}
