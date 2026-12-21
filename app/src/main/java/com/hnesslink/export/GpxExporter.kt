package com.hnesslink.export

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.hnesslink.ride.TrackPoint
import com.hnesslink.ride.Trip
import com.hnesslink.ride.formatTripDate
import com.hnesslink.util.Logger
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

data class GpxExportResult(
    val displayName: String,
    val location: String,
    val uri: Uri? = null,
)

/** Feature 3: export one ride as a GPX 1.1 track file. */
object GpxExporter {

    private const val CREATOR = "HnessLink"
    private val isoFormat: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).withZone(ZoneOffset.UTC)

    /** Builds the GPX 1.1 XML for [trip]. Pure function so unit tests can check the output. */
    fun buildGpx(trip: Trip): String {
        val economy = FuelEconomyCalculator.perRide(trip)
        val name = "HnessLink ride ${formatTripDate(trip.startedAt)}"
        val desc = buildString {
            append(String.format(Locale.US, "Distance %.2f km", trip.distanceMeters / 1000f))
            append(" | Duration ${String.format(Locale.US, "%d:%02d:%02d", trip.durationMs / 3600000, (trip.durationMs / 60000) % 60, (trip.durationMs / 1000) % 60)}")
            append(String.format(Locale.US, " | Avg speed %.0f km/h", trip.avgSpeedKmh))
            append(String.format(Locale.US, " | Max speed %.0f km/h", trip.maxSpeedKmh))
            append(String.format(Locale.US, " | Fuel %.2f L", trip.fuelLitres))
            if (economy != null) {
                append(String.format(Locale.US, " | Fuel economy %.1f km/L", economy.kmPerLitre))
            } else {
                append(" | Fuel economy not available")
            }
        }
        val out = StringBuilder()
        out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        out.append("<gpx version=\"1.1\" creator=\"$CREATOR\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        out.append("  <metadata>\n")
        out.append("    <name>${escape(name)}</name>\n")
        out.append("    <desc>${escape(desc)}</desc>\n")
        out.append("    <time>${isoFormat.format(Instant.ofEpochMilli(trip.startedAt))}</time>\n")
        out.append("  </metadata>\n")
        out.append("  <trk>\n")
        out.append("    <name>${escape(name)}</name>\n")
        out.append("    <trkseg>\n")
        for (point in trip.track) {
            out.append("<trkpt lat=\"").append(String.format(Locale.US, "%.6f", point.latitude))
                .append("\" lon=\"").append(String.format(Locale.US, "%.6f", point.longitude)).append("\">")
            out.append("<ele>").append(String.format(Locale.US, "%.1f", point.altitudeMeters)).append("</ele>")
            out.append("<time>").append(isoFormat.format(Instant.ofEpochMilli(point.timeMs))).append("</time>")
            out.append("<speed>").append(String.format(Locale.US, "%.2f", point.speedMps)).append("</speed>")
            out.append("</trkpt>\n")
        }
        out.append("    </trkseg>\n")
        out.append("  </trk>\n")
        out.append("</gpx>\n")
        return out.toString()
    }

    /** Writes the GPX file to Downloads/HnessLink and returns where it was saved. */
    fun export(context: Context, trip: Trip): GpxExportResult? {
        val gpx = buildGpx(trip)
        val stamp = isoFormat.format(Instant.ofEpochMilli(trip.startedAt))
            .replace("-", "").replace(":", "").replace("T", "-").removeSuffix("Z")
        val fileName = "hnesslink-ride-$stamp.gpx"
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/gpx+xml")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/HnessLink")
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri == null) {
                    Logger.error("GPX export failed: MediaStore returned no file.")
                    return null
                }
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(gpx.toByteArray(Charsets.UTF_8))
                } ?: run {
                    Logger.error("GPX export failed: could not open the output file.")
                    return null
                }
                Logger.info("GPX export saved $fileName to Downloads/HnessLink (${trip.track.size} points).")
                GpxExportResult(fileName, "Downloads/HnessLink", uri)
            } else {
                val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                val dir = File(base, "HnessLink")
                dir.mkdirs()
                val file = File(dir, fileName)
                file.writeText(gpx)
                Logger.info("GPX export saved ${file.absolutePath} (${trip.track.size} points).")
                GpxExportResult(fileName, file.absolutePath)
            }
        } catch (e: Exception) {
            Logger.error("GPX export failed: ${e.message}.")
            null
        }
    }

    private fun escape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
