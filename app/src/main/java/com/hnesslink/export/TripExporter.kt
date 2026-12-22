package com.hnesslink.export

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.hnesslink.ride.TrackPoint
import com.hnesslink.ride.Trip
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class ExportFormat(val extension: String, val mime: String) {
    GPX("gpx", "application/gpx+xml"),
    CSV("csv", "text/csv"),
}

/** Builds GPX and CSV trip files and shares them with the Android share sheet. */
object TripExporter {

    fun tripFileName(trip: Trip, format: ExportFormat): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date(trip.startedAt))
        return "hnesslink-trip-${trip.id}-$stamp.${format.extension}"
    }

    fun allFileName(format: ExportFormat, nowMs: Long = System.currentTimeMillis()): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date(nowMs))
        return "hnesslink-trips-$stamp.${format.extension}"
    }

    fun buildGpx(trip: Trip, track: List<TrackPoint>): String {
        val out = StringBuilder()
        out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        out.append("<gpx version=\"1.1\" creator=\"HnessLink\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        out.append("  <metadata>\n")
        out.append("    <name>").append(xmlEscape(tripName(trip))).append("</name>\n")
        out.append("    <time>").append(isoTime(trip.startedAt)).append("</time>\n")
        out.append("  </metadata>\n")
        out.append("  <trk>\n")
        out.append("    <name>").append(xmlEscape(tripName(trip))).append("</name>\n")
        out.append("    <desc>").append(xmlEscape(tripDescription(trip))).append("</desc>\n")
        out.append("    <type>motorcycle</type>\n")
        out.append("    <trkseg>\n")
        for (p in track) {
            out.append("      <trkpt lat=\"").append(String.format(Locale.US, "%.6f", p.latitude))
                .append("\" lon=\"").append(String.format(Locale.US, "%.6f", p.longitude)).append("\">\n")
            out.append("        <ele>").append(String.format(Locale.US, "%.1f", p.altitudeMeters)).append("</ele>\n")
            out.append("        <time>").append(isoTime(p.timeMs)).append("</time>\n")
            out.append("        <extensions><speed>")
                .append(String.format(Locale.US, "%.2f", p.speedMps * 3.6f))
                .append("</speed></extensions>\n")
            out.append("      </trkpt>\n")
        }
        out.append("    </trkseg>\n")
        out.append("  </trk>\n")
        out.append("</gpx>\n")
        return out.toString()
    }

    fun buildCsv(trip: Trip, track: List<TrackPoint>): String {
        val out = StringBuilder()
        out.append("time,lat,lon,speed_kmh,altitude_m\n")
        for (p in track) {
            out.append(isoTime(p.timeMs)).append(',')
            out.append(String.format(Locale.US, "%.6f", p.latitude)).append(',')
            out.append(String.format(Locale.US, "%.6f", p.longitude)).append(',')
            out.append(String.format(Locale.US, "%.1f", p.speedMps * 3.6f)).append(',')
            out.append(String.format(Locale.US, "%.1f", p.altitudeMeters)).append('\n')
        }
        return out.toString()
    }

    fun buildAllGpx(trips: List<Trip>, tracks: Map<Long, List<TrackPoint>>): String {
        val out = StringBuilder()
        out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        out.append("<gpx version=\"1.1\" creator=\"HnessLink\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        out.append("  <metadata>\n")
        out.append("    <name>HnessLink trips</name>\n")
        out.append("    <time>").append(isoTime(System.currentTimeMillis())).append("</time>\n")
        out.append("  </metadata>\n")
        for (trip in trips) {
            val track = tracks[trip.id].orEmpty()
            out.append("  <trk>\n")
            out.append("    <name>").append(xmlEscape(tripName(trip))).append("</name>\n")
            out.append("    <desc>").append(xmlEscape(tripDescription(trip))).append("</desc>\n")
            out.append("    <type>motorcycle</type>\n")
            out.append("    <trkseg>\n")
            for (p in track) {
                out.append("      <trkpt lat=\"").append(String.format(Locale.US, "%.6f", p.latitude))
                    .append("\" lon=\"").append(String.format(Locale.US, "%.6f", p.longitude)).append("\">\n")
                out.append("        <ele>").append(String.format(Locale.US, "%.1f", p.altitudeMeters)).append("</ele>\n")
                out.append("        <time>").append(isoTime(p.timeMs)).append("</time>\n")
                out.append("        <extensions><speed>")
                    .append(String.format(Locale.US, "%.2f", p.speedMps * 3.6f))
                    .append("</speed></extensions>\n")
                out.append("      </trkpt>\n")
            }
            out.append("    </trkseg>\n")
            out.append("  </trk>\n")
        }
        out.append("</gpx>\n")
        return out.toString()
    }

    fun buildAllCsv(trips: List<Trip>, tracks: Map<Long, List<TrackPoint>>): String {
        val out = StringBuilder()
        out.append("trip_id,started_at,ended_at,start_place,end_place,time,lat,lon,speed_kmh,altitude_m\n")
        for (trip in trips) {
            val track = tracks[trip.id].orEmpty()
            for (p in track) {
                out.append(trip.id).append(',')
                out.append(isoTime(trip.startedAt)).append(',')
                out.append(isoTime(trip.endedAt)).append(',')
                out.append(csvEscape(trip.startPlace)).append(',')
                out.append(csvEscape(trip.endPlace)).append(',')
                out.append(isoTime(p.timeMs)).append(',')
                out.append(String.format(Locale.US, "%.6f", p.latitude)).append(',')
                out.append(String.format(Locale.US, "%.6f", p.longitude)).append(',')
                out.append(String.format(Locale.US, "%.1f", p.speedMps * 3.6f)).append(',')
                out.append(String.format(Locale.US, "%.1f", p.altitudeMeters)).append('\n')
            }
        }
        return out.toString()
    }

    /** Writes an export file to the app cache and returns it. */
    fun writeExport(context: Context, fileName: String, content: String): File {
        val dir = File(context.cacheDir, "exports")
        dir.mkdirs()
        val file = File(dir, fileName)
        file.writeText(content)
        return file
    }

    /** Opens the Android share sheet for one exported file. */
    fun share(context: Context, file: File, mime: String, title: String): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, title)
                clipData = ClipData.newRawUri(title, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, title).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun tripName(trip: Trip): String {
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(trip.startedAt))
        return "HnessLink trip $date"
    }

    fun tripDescription(trip: Trip): String {
        val km = String.format(Locale.US, "%.2f", trip.distanceMeters / 1000f)
        val avg = String.format(Locale.US, "%.0f", trip.avgSpeedKmh)
        val max = String.format(Locale.US, "%.0f", trip.maxSpeedKmh)
        val start = trip.startPlace.ifBlank { "?" }
        val end = trip.endPlace.ifBlank { "?" }
        return "$start to $end | $km km | avg $avg km/h | max $max km/h"
    }

    fun isoTime(timeMs: Long): String {
        val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(Date(timeMs))
    }

    private fun xmlEscape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun csvEscape(text: String): String {
        if (text.none { it == ',' || it == '"' || it == '\n' || it == '\r' }) return text
        return "\"" + text.replace("\"", "\"\"") + "\""
    }
}
