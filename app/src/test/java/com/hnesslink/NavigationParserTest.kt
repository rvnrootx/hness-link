package com.hnesslink

import com.hnesslink.nav.GoogleMapsNavigationParser
import com.hnesslink.nav.OrganicMapsNavigationParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationParserTest {

    @Test
    fun organicMapsDistanceAndStreetIsVoiceOnly() {
        val info = OrganicMapsNavigationParser.parseContent("300 m", "MG Road")
        assertNotNull(info)
        assertEquals("MG Road", info!!.instruction)
        assertEquals("300 m", info.distance)
        assertEquals("Organic Maps", info.source)
        assertTrue(info.voiceOnly)
    }

    @Test
    fun organicMapsDistanceOnlyWalkingIsVoiceOnly() {
        val info = OrganicMapsNavigationParser.parseContent("50 m", "")
        assertNotNull(info)
        assertEquals("50 m", info!!.distance)
        assertTrue(info.voiceOnly)
    }

    @Test
    fun organicMapsUnknownFormatIsIgnored() {
        assertNull(OrganicMapsNavigationParser.parseContent("Turn right", "MG Road"))
        assertNull(OrganicMapsNavigationParser.parseContent("", "MG Road"))
        assertNull(OrganicMapsNavigationParser.parseContent("", ""))
    }

    @Test
    fun googleMapsCombinedLineKeepsInstruction() {
        val info = GoogleMapsNavigationParser.parseLines(
            listOf("Head north | 1 hr 41 min · 55 km · 11:17 am ETA"),
            "",
        )
        assertNotNull(info)
        assertEquals("Head north", info!!.instruction)
        assertEquals("11:17 am", info.eta)
        assertEquals("1 hr 41 min · 55 km", info.tripSummary)
    }

    @Test
    fun googleMapsSeparateLinesStillWork() {
        val info = GoogleMapsNavigationParser.parseLines(
            listOf("500 m", "Turn right onto MG Road", "11:17 am"),
            "",
        )
        assertNotNull(info)
        assertEquals("Turn right onto MG Road", info!!.instruction)
        assertEquals("500 m", info.distance)
        assertEquals("11:17 am", info.eta)
    }

    @Test
    fun mapAppSettingParsesKnownIds() {
        assertEquals(MapApp.GOOGLE_MAPS, MapApp.fromId("google"))
        assertEquals(MapApp.ORGANIC_MAPS, MapApp.fromId("organic"))
        assertEquals(MapApp.ANY, MapApp.fromId("any"))
        assertEquals(MapApp.GOOGLE_MAPS, MapApp.fromId(null))
        assertEquals(MapApp.GOOGLE_MAPS, MapApp.fromId("unknown"))
    }

    @Test
    fun settingsDefaults() {
        val defaults = AppSettingsState()
        assertEquals(false, defaults.speakMessages)
        assertEquals(true, defaults.speakCalls)
        assertEquals(MapApp.GOOGLE_MAPS, defaults.mapApp)
    }
}
