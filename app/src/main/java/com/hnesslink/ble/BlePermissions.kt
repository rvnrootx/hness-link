package com.hnesslink.ble

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

object BlePermissions {

    /** Permissions needed for BLE scan, connect and GATT operations. */
    fun required(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
            )
        } else {
            arrayOf(
                Manifest.permission.BLUETOOTH,
                Manifest.permission.BLUETOOTH_ADMIN,
                Manifest.permission.ACCESS_FINE_LOCATION,
            )
        }

    /** Runtime permissions to request for Bluetooth on this Android version. */
    fun bleRequestable(): Array<String> {
        val ble = required().toMutableList()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ble.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return ble.toTypedArray()
    }

    /**
     * Permissions requested from the UI. Notification permission is optional:
     * the foreground service still runs when it is denied. Location is for trip tracking.
     */
    fun requestable(): Array<String> {
        val ble = bleRequestable().toMutableList()
        ble.add(Manifest.permission.ACCESS_FINE_LOCATION)
        ble.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
            ble.add(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
        return ble.toTypedArray()
    }

    /** Foreground location. Android 10 can ask for background location in the same dialog. */
    fun locationRequestable(): Array<String> {
        val list = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
            list.add(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
        return list.toTypedArray()
    }

    /** Background location is only a runtime permission on Android 10 and newer. */
    fun backgroundLocationRequestable(): Array<String> =
        arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    fun hasLocation(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** True on Android 9 and lower, or when background location is granted on Android 10+. */
    fun hasBackgroundLocation(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun hasBle(context: Context): Boolean = required().all { isGranted(context, it) }

    private fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
