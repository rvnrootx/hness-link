package com.hnesslink.crash

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.hnesslink.ble.LogDirection
import java.util.Locale

/** Feature 4: sends the crash SMS with a map link, with a call as fallback. */
object SosSender {

    data class SosResult(
        val smsSent: Boolean,
        val callPlaced: Boolean,
        val latitude: Double?,
        val longitude: Double?,
        val message: String,
    )

    /** Accepts 7 to 15 digits, optional leading +, and spaces, dashes or brackets. */
    fun isValidPhoneNumber(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        val allowed = trimmed.all { ch ->
            ch.isDigit() || ch == '+' || ch == ' ' || ch == '-' || ch == '(' || ch == ')'
        }
        if (!allowed) return false
        val digits = trimmed.count { it.isDigit() }
        if (digits !in 7..15) return false
        val plusIndex = trimmed.indexOf('+')
        if (plusIndex > 0) return false
        if (trimmed.count { it == '+' } > 1) return false
        return true
    }

    fun buildMessage(lat: Double?, lon: Double?): String =
        if (lat != null && lon != null) {
            "Possible crash. Location: https://maps.google.com/?q=" +
                String.format(Locale.US, "%.6f", lat) + "," + String.format(Locale.US, "%.6f", lon) +
                ". Sent by HnessLink."
        } else {
            "Possible crash. Location unavailable. Sent by HnessLink."
        }

    fun sendCrashSos(
        context: Context,
        contact: String?,
        log: (LogDirection, String) -> Unit,
    ): SosResult {
        val location = lastKnownLocation(context)
        val lat = location?.latitude
        val lon = location?.longitude
        val text = buildMessage(lat, lon)
        if (contact.isNullOrBlank() || !isValidPhoneNumber(contact)) {
            log(LogDirection.ERROR, "SOS not sent: no valid emergency contact in Safety settings.")
            return SosResult(false, false, lat, lon, "No valid emergency contact set.")
        }
        val number = contact.trim()
        if (sendSms(context, number, text, log)) {
            return SosResult(true, false, lat, lon, "SOS SMS sent to $number.")
        }
        log(LogDirection.ERROR, "SOS SMS failed. Trying a phone call to $number.")
        val callPlaced = placeCall(context, number, log)
        val message = if (callPlaced) {
            "SMS failed. Emergency call opened to $number."
        } else {
            "SOS failed: SMS and call both failed."
        }
        return SosResult(false, callPlaced, lat, lon, message)
    }

    private fun sendSms(
        context: Context,
        number: String,
        text: String,
        log: (LogDirection, String) -> Unit,
    ): Boolean {
        return try {
            val manager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }
            if (manager == null) {
                log(LogDirection.ERROR, "SOS SMS failed: SmsManager is unavailable.")
                return false
            }
            val parts = manager.divideMessage(text)
            if (parts.size > 1) {
                manager.sendMultipartTextMessage(number, null, parts, null, null)
            } else {
                manager.sendTextMessage(number, null, text, null, null)
            }
            log(LogDirection.INFO, "SOS SMS handed to the phone to send to $number.")
            true
        } catch (e: SecurityException) {
            log(LogDirection.ERROR, "SOS SMS blocked: ${e.message}. Allow SMS permission.")
            false
        } catch (e: Exception) {
            log(LogDirection.ERROR, "SOS SMS failed: ${e.message}.")
            false
        }
    }

    private fun placeCall(
        context: Context,
        number: String,
        log: (LogDirection, String) -> Unit,
    ): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:${Uri.encode(number)}")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            log(LogDirection.INFO, "SOS call started to $number.")
            true
        } catch (e: SecurityException) {
            log(LogDirection.ERROR, "SOS call blocked: ${e.message}. Allow phone permission.")
            false
        } catch (e: Exception) {
            log(LogDirection.ERROR, "SOS call failed: ${e.message}.")
            false
        }
    }

    private fun lastKnownLocation(context: Context): Location? {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return null
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        var best: Location? = null
        for (provider in listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
        )) {
            val location = try {
                manager.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: Exception) {
                null
            }
            if (location != null && (best == null || location.time > best.time)) {
                best = location
            }
        }
        return best
    }
}
