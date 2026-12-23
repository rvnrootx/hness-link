package com.hnesslink.ble

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.hnesslink.HnessLinkApp
import com.hnesslink.NavigationScreen
import com.hnesslink.Protocol
import com.hnesslink.SabProtocol
import com.hnesslink.nav.NavigationInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.util.Locale

/**
 * Owns the Phase 1 BLE session: filtered scan, GATT setup, Honda SAB security
 * handshake, assignment registration, raw frame replay, debug logging and
 * automatic reconnect.
 *
 * All public methods and GATT callbacks run on the main thread. GATT callbacks
 * are posted to the main looper so scan/connect/setup state stays serialized.
 */
class BikeBleManager(context: Context) {

    private enum class PendingOperation {
        NONE,
        REQUEST_MTU,
        DISCOVER_SERVICES,
    }

    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val bluetoothAdapter: BluetoothAdapter? =
        (appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        BikeConnectionState(
            // Experimental: send turn text to the dash as SAB live-screen frames.
            // Off by default: the Hness CB350 LCD has no navigation display area.
            navigationDisplayEnabled = prefs.getBoolean(KEY_NAVIGATION_ENABLED, false),
            savedBikeName = prefs.getString(KEY_SAVED_BIKE_NAME, null),
        ),
    )
    val state: StateFlow<BikeConnectionState> = _state.asStateFlow()

    private var activeGatt: BluetoothGatt? = null
    private var dataControlCharacteristic: BluetoothGattCharacteristic? = null
    private var buttonsCharacteristic: BluetoothGattCharacteristic? = null
    private var assignmentControlCharacteristic: BluetoothGattCharacteristic? = null
    private var securityControlCharacteristic: BluetoothGattCharacteristic? = null
    private var securityDataSourceCharacteristic: BluetoothGattCharacteristic? = null
    private var securityStatusCharacteristic: BluetoothGattCharacteristic? = null

    private var activeScanCallback: ScanCallback? = null
    private var pendingOperation = PendingOperation.NONE

    private var setupJob: Job? = null
    private var pendingRead: CompletableDeferred<ByteArray?>? = null
    private var pendingWrite: CompletableDeferred<Boolean>? = null
    private var pendingDescriptor: CompletableDeferred<Boolean>? = null
    private var pendingAssignmentNotification: CompletableDeferred<ByteArray?>? = null

    /** Number of reconnect attempts used in the current disconnect episode. */
    private var reconnectAttempts = 0
    /** True from the first scheduled retry until setup succeeds or the session stops. */
    private var scanningForReconnect = false

    private var serviceStarted = false
    private var reconnectRunnable: Runnable? = null
    private var nextLogId = 0L

    private var dashOnPhoneScreen = false
    /** True when the bike closed the link while connected, for example on power off. */
    private var disconnectWasBikeOff = false
    private var navigationSendInProgress = false
    private var navigationSendQueued = false
    private var navigationRequestId = 0
    private var lastSentNavigationKey: String? = null
    private var lastSentNavigationAtMs = 0L
    private val navigationSendRunnable = Runnable { maybeSendNavigationScreen(force = false) }

    private val scanTimeoutRunnable = Runnable { onScanTimeout() }
    private val connectTimeoutRunnable = Runnable { onConnectTimeout() }
    private val gattOperationTimeoutRunnable = Runnable { onGattOperationTimeout() }

    // ---------------------------------------------------------------------
    // Public controls
    // ---------------------------------------------------------------------

    /** Start a user scan. It stops when the bike is found, cancelled or the scan window ends. */
    fun startScan() {
        if (!Protocol.isBikeConfigured) {
            log(LogDirection.ERROR, "Protocol not configured: set the bike UUIDs in Protocol.kt.")
            _state.update {
                it.copy(detail = "Protocol is not configured. Set the bike UUID in Protocol.kt and rebuild.")
            }
            return
        }
        if (_state.value.isActive) return

        if (!BlePermissions.hasBle(appContext)) {
            log(LogDirection.ERROR, "Bluetooth permissions are missing.")
            _state.update {
                it.copy(
                    phase = ConnectionPhase.Idle,
                    detail = "Bluetooth permission is missing. Tap Scan and allow Nearby devices.",
                )
            }
            return
        }

        val adapter = bluetoothAdapter
        if (adapter == null) {
            log(LogDirection.ERROR, "This phone has no Bluetooth adapter.")
            _state.update {
                it.copy(phase = ConnectionPhase.Idle, detail = "This phone has no Bluetooth adapter.")
            }
            return
        }

        val enabled = try {
            adapter.isEnabled
        } catch (_: SecurityException) {
            false
        }
        if (!enabled) {
            log(LogDirection.ERROR, "Bluetooth is off.")
            _state.update {
                it.copy(
                    phase = ConnectionPhase.Idle,
                    detail = "Bluetooth is off. Turn Bluetooth on, then scan again.",
                )
            }
            return
        }

        if (!ensureForegroundService()) {
            _state.update {
                it.copy(
                    phase = ConnectionPhase.Idle,
                    detail = "Could not start the foreground service. Keep the app open and try again.",
                )
            }
            return
        }

        // Start clean.
        clearScheduledWork()
        cancelSetup()
        stopScanInternal()
        closeGatt()
        pendingOperation = PendingOperation.NONE
        disconnectWasBikeOff = false
        clearCharacteristics()
        reconnectAttempts = 0
        scanningForReconnect = false

        _state.update {
            it.copy(
                phase = ConnectionPhase.Scanning,
                detail = "Looking for the bike... Keep it switched on and nearby.",
                deviceName = null,
                deviceAddress = null,
                mtu = null,
                writeCharacteristicUuid = null,
                notifyCharacteristicUuid = null,
                reconnectAttempt = 0,
                reconnectDelayMs = 0L,
                showDisconnectedBanner = false,
                writeInProgress = false,
                rssi = null,
                lastDataAtMs = 0L,
            )
        }
        log(LogDirection.INFO, "Scan started for service ${Protocol.ADVERTISED_SERVICE_UUID}.")

        if (!startBleScan(isReconnect = false)) {
            stopForegroundService()
            _state.update {
                it.copy(
                    phase = ConnectionPhase.Idle,
                    detail = "BLE scan could not start. Check Bluetooth and try again.",
                )
            }
        }
    }

    /** Cancel scanning/reconnecting, or close a connected link. No banner is shown. */
    fun stopSession() {
        if (!_state.value.isActive) return
        val wasConnected = _state.value.phase == ConnectionPhase.Connected

        clearScheduledWork()
        cancelSetup()
        stopScanInternal()
        pendingOperation = PendingOperation.NONE
        disconnectWasBikeOff = false
        clearCharacteristics()
        closeGatt()
        reconnectAttempts = 0
        scanningForReconnect = false

        _state.update {
            it.copy(
                phase = ConnectionPhase.Idle,
                detail = if (wasConnected) {
                    "Disconnected. Start a scan to connect again."
                } else {
                    "Session stopped. Start a scan to connect again."
                },
                deviceName = null,
                deviceAddress = null,
                mtu = null,
                writeCharacteristicUuid = null,
                notifyCharacteristicUuid = null,
                reconnectAttempt = 0,
                reconnectDelayMs = 0L,
                showDisconnectedBanner = false,
                writeInProgress = false,
                rssi = null,
                lastDataAtMs = 0L,
            )
        }
        log(LogDirection.INFO, "Session stopped by user.")
        stopForegroundService()
    }

    /** Scans for the saved bike so it connects again by itself after it powers on. */
    fun autoConnectIfSaved(): Boolean {
        if (_state.value.isActive) return false
        if (prefs.getString(KEY_SAVED_BIKE_NAME, null).isNullOrBlank()) return false
        if (!Protocol.isBikeConfigured) return false
        if (!BlePermissions.hasBle(appContext)) return false
        val adapter = bluetoothAdapter ?: return false
        val enabled = try {
            adapter.isEnabled
        } catch (_: SecurityException) {
            false
        }
        if (!enabled) return false
        log(LogDirection.INFO, "Auto connect: scanning for the saved bike.")
        startScan()
        return true
    }

    /** Removes the saved bike so it no longer connects automatically. */
    fun forgetSavedBike() {
        prefs.edit()
            .remove(KEY_SAVED_BIKE_ADDRESS)
            .remove(KEY_SAVED_BIKE_NAME)
            .apply()
        _state.update { it.copy(savedBikeName = null) }
        log(LogDirection.INFO, "Saved bike forgotten. Auto connect is off.")
        if (_state.value.isActive) stopSession()
    }

    /** Reads fresh signal strength from the connected bike. */
    fun testConnection(): Boolean {
        if (_state.value.phase != ConnectionPhase.Connected) {
            log(LogDirection.ERROR, "Connection test ignored: bike is not connected.")
            return false
        }
        val gatt = activeGatt ?: return false
        log(LogDirection.INFO, "Connection test: reading signal strength...")
        requestRemoteRssi(gatt)
        return true
    }

    private fun requestRemoteRssi(gatt: BluetoothGatt) {
        try {
            if (!gatt.readRemoteRssi()) {
                log(LogDirection.ERROR, "Signal strength read could not start.")
            }
        } catch (e: SecurityException) {
            log(LogDirection.ERROR, "Signal strength read denied: ${e.message}.")
        } catch (_: RuntimeException) {
            log(LogDirection.ERROR, "Signal strength read failed.")
        }
    }

    /** Send Protocol.REPLAY_FRAME once to Data.ControlPoint. */
    fun replayFrame() {
        val frame = Protocol.REPLAY_FRAME.copyOf()
        val gatt = activeGatt
        val characteristic = dataControlCharacteristic
        val current = _state.value

        if (current.phase != ConnectionPhase.Connected || gatt == null || characteristic == null) {
            log(LogDirection.ERROR, "Replay ignored: bike is not connected.")
            return
        }
        if (frame.isEmpty()) {
            log(LogDirection.ERROR, "Replay ignored: Protocol.REPLAY_FRAME is empty.")
            return
        }
        if (current.writeInProgress || pendingWrite != null) {
            log(LogDirection.ERROR, "Replay ignored: another GATT write is still running.")
            return
        }
        val mtu = current.mtu ?: 0
        if (mtu < Protocol.MINIMUM_MTU) {
            log(
                LogDirection.ERROR,
                "Replay ignored: negotiated MTU $mtu is below the required ${Protocol.MINIMUM_MTU}.",
            )
            return
        }

        val writeType = writeTypeFor(characteristic)
        if (writeType == null) {
            log(LogDirection.ERROR, "Replay ignored: write characteristic has no write property.")
            return
        }

        _state.update { it.copy(writeInProgress = true) }
        scope.launch {
            val ok = writeCharacteristic(gatt, characteristic, frame, writeType)
            _state.update { it.copy(writeInProgress = false) }
            if (ok) {
                log(LogDirection.INFO, "Replay write complete (status=SUCCESS).")
            } else {
                log(LogDirection.ERROR, "Replay write failed or timed out.")
            }
        }
    }

    /**
     * Experimental: send turn text to the bike dash as SAB live-screen frames.
     * The dash shows it only while it is in phone-screen mode (handlebar mode
     * button sends 0x09). If the dash ignores the frames, navigation still works
     * on the phone.
     */
    fun setNavigationDisplayEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NAVIGATION_ENABLED, enabled).apply()
        _state.update {
            it.copy(
                navigationDisplayEnabled = enabled,
                navigationScreenActive = if (enabled) it.navigationScreenActive else false,
            )
        }
        log(
            LogDirection.INFO,
            if (enabled) "Bike dash navigation text on." else "Bike dash navigation text off.",
        )
        mainHandler.removeCallbacks(navigationSendRunnable)
        if (enabled) {
            maybeSendNavigationScreen(force = true)
        }
    }

    /** Called by GoogleMapsNavigationListener on its binder thread. */
    fun updateNavigationInfo(info: NavigationInfo?) {
        mainHandler.post { handleNavigationInfo(info) }
    }

    /** Clear the current guidance after the map app setting changes. */
    fun clearNavigationInfo() {
        mainHandler.post { handleNavigationInfo(null, mapChanged = true) }
    }

    /** Write one line to the visible debug log from the navigation listener. */
    fun logNavigation(message: String) {
        mainHandler.post { log(LogDirection.INFO, message) }
    }

    /** Clear the debug panel. New events keep arriving. */
    fun clearLogs() {
        _state.update { it.copy(logs = emptyList()) }
    }

    /** Append a line from another component (Logger) to the debug panel. Safe from any thread. */
    fun logExternal(direction: LogDirection, message: String) {
        mainHandler.post {
            appendLog(
                DebugLogEntry(
                    id = nextLogId++,
                    timestampMs = System.currentTimeMillis(),
                    direction = direction,
                    label = message,
                ),
            )
        }
    }

    private fun handleNavigationInfo(info: NavigationInfo?, mapChanged: Boolean = false) {
        val old = _state.value.navigationInfo
        if (info == old) return
        val instructionChanged = info != null && (old == null || old.instruction != info.instruction)
        _state.update { it.copy(navigationInfo = info) }
        when {
            info == null -> {
                val source = old?.source ?: "Navigation"
                if (old != null) {
                    log(
                        LogDirection.INFO,
                        if (mapChanged) {
                            "Map app changed. $source guidance cleared."
                        } else {
                            "$source navigation ended."
                        },
                    )
                }
            }

            instructionChanged -> {
                val detail = listOf(info.distance, info.eta.ifBlank { info.tripSummary })
                    .filter { it.isNotBlank() }
                    .joinToString(" | ")
                val suffix = if (info.voiceOnly) ", voice-only mode" else ""
                log(
                    LogDirection.INFO,
                    "${info.source} guidance: ${info.instruction.ifBlank { "(no street text)" }}" +
                        if (detail.isNotEmpty()) " ($detail$suffix)" else if (suffix.isNotEmpty()) "($suffix)" else "",
                )
            }
        }
        mainHandler.removeCallbacks(navigationSendRunnable)
        maybeSendNavigationScreen(force = instructionChanged || info == null || info.voiceOnly)
    }

    private fun maybeSendNavigationScreen(force: Boolean) {
        val current = _state.value
        if (!current.navigationDisplayEnabled) return
        if (current.phase != ConnectionPhase.Connected) return
        if (!dashOnPhoneScreen) return
        val info = current.navigationInfo
        // Voice-only guidance has no turn to show, so the dash gets no turn text.
        val dashInfo = info?.takeIf { !it.voiceOnly }
        if (dashInfo == null && !current.navigationScreenActive) return

        val screen = if (dashInfo != null) NavigationScreen.from(dashInfo) else NavigationScreen.ended()
        val now = SystemClock.uptimeMillis()
        val same = screen.key == lastSentNavigationKey
        if (!force && same && now - lastSentNavigationAtMs < NAVIGATION_REFRESH_MS) return

        if (current.writeInProgress || pendingWrite != null || navigationSendInProgress) {
            navigationSendQueued = true
            return
        }

        if (!force && now - lastSentNavigationAtMs < NAVIGATION_MIN_INTERVAL_MS) {
            val delay = NAVIGATION_MIN_INTERVAL_MS - (now - lastSentNavigationAtMs)
            mainHandler.removeCallbacks(navigationSendRunnable)
            mainHandler.postDelayed(navigationSendRunnable, delay)
            return
        }

        sendNavigationScreen(screen, dashInfo != null)
    }

    private fun sendNavigationScreen(screen: NavigationScreen.Screen, infoPresent: Boolean) {
        val gatt = activeGatt ?: return
        val characteristic = dataControlCharacteristic ?: return
        val writeType = writeTypeFor(characteristic)
        if (writeType == null) {
            log(LogDirection.ERROR, "Navigation screen not sent: Data.ControlPoint has no write property.")
            return
        }
        navigationRequestId = if (navigationRequestId in 1..254) navigationRequestId + 1 else 1
        val frame = NavigationScreen.encode(screen, navigationRequestId)
        val changed = screen.key != lastSentNavigationKey
        navigationSendInProgress = true
        scope.launch {
            val ok = writeCharacteristic(gatt, characteristic, frame, writeType)
            navigationSendInProgress = false
            if (ok) {
                lastSentNavigationKey = screen.key
                lastSentNavigationAtMs = SystemClock.uptimeMillis()
                val stillEnabled = _state.value.navigationDisplayEnabled
                _state.update { it.copy(navigationScreenActive = infoPresent && stillEnabled) }
                if (changed) {
                    val text = listOf(screen.header, screen.line1, screen.line2)
                        .filter { it.isNotBlank() }
                        .joinToString(" | ")
                    log(
                        LogDirection.INFO,
                        if (infoPresent) {
                            "Dash accepted screen frame (Hness LCD cannot show turns): $text"
                        } else {
                            "Dash navigation clear frame sent."
                        },
                    )
                }
            } else {
                log(LogDirection.ERROR, "Navigation screen write failed or timed out.")
            }
            if (navigationSendQueued) {
                navigationSendQueued = false
                maybeSendNavigationScreen(force = false)
            }
        }
    }

    // ---------------------------------------------------------------------
    // Scan and reconnect
    // ---------------------------------------------------------------------

    private fun startBleScan(isReconnect: Boolean): Boolean {
        val adapter = bluetoothAdapter
        val serviceUuid = Protocol.ADVERTISED_SERVICE_UUID
        if (adapter == null || serviceUuid == null) {
            log(LogDirection.ERROR, "BLE scan cannot start: Bluetooth or bike UUID is missing.")
            return false
        }

        val scanner = try {
            adapter.bluetoothLeScanner
        } catch (e: SecurityException) {
            log(LogDirection.ERROR, "BLE scanner access denied: ${e.message}")
            return false
        }
        if (scanner == null) {
            log(LogDirection.ERROR, "BLE scanner is unavailable. Is Bluetooth on?")
            return false
        }

        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(serviceUuid))
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                mainHandler.post { handleScanResult(this, result) }
            }

            override fun onScanFailed(errorCode: Int) {
                mainHandler.post { handleScanFailed(this, errorCode) }
            }
        }

        return try {
            activeScanCallback = callback
            scanner.startScan(listOf(filter), settings, callback)
            mainHandler.removeCallbacks(scanTimeoutRunnable)
            val timeout = if (isReconnect) {
                Protocol.RECONNECT_SCAN_TIMEOUT_MS
            } else {
                Protocol.SCAN_TIMEOUT_MS
            }
            mainHandler.postDelayed(scanTimeoutRunnable, timeout)
            log(LogDirection.INFO, "BLE scan running (window ${DebugFormat.delay(timeout)}).")
            true
        } catch (e: SecurityException) {
            activeScanCallback = null
            log(LogDirection.ERROR, "BLE scan failed: permission denied (${e.message}).")
            false
        } catch (e: RuntimeException) {
            activeScanCallback = null
            log(LogDirection.ERROR, "BLE scan failed to start (${e.message}).")
            false
        }
    }

    private fun handleScanResult(callback: ScanCallback, result: ScanResult) {
        if (callback !== activeScanCallback) return
        val phase = _state.value.phase
        if (phase != ConnectionPhase.Scanning && phase != ConnectionPhase.Reconnecting) return

        stopScanInternal()
        mainHandler.removeCallbacks(scanTimeoutRunnable)

        val device = result.device
        val address = try {
            device.address
        } catch (_: SecurityException) {
            null
        }
        val advertisedName = result.scanRecord?.deviceName
        val deviceName = try {
            device.name
        } catch (_: SecurityException) {
            null
        }
        val name = (advertisedName ?: deviceName)?.let(::cleanName)?.takeIf { it.isNotBlank() } ?: "Honda bike"
        log(
            LogDirection.INFO,
            "Found bike: $name (${address ?: "address hidden"}), RSSI ${result.rssi} dBm.",
        )
        _state.update { it.copy(deviceName = name, deviceAddress = address, rssi = result.rssi) }
        connectToDevice(device, name)
    }

    private fun handleScanFailed(callback: ScanCallback, errorCode: Int) {
        if (callback !== activeScanCallback) return
        stopScanInternal()
        mainHandler.removeCallbacks(scanTimeoutRunnable)

        val errorName = scanErrorName(errorCode)
        log(LogDirection.ERROR, "BLE scan failed (code $errorCode: $errorName).")
        if (scanningForReconnect) {
            scheduleReconnect("scan failed: $errorName")
        } else {
            stopForegroundService()
            _state.update {
                it.copy(
                    phase = ConnectionPhase.Idle,
                    detail = "Scan failed: $errorName. Check Bluetooth and try again.",
                )
            }
        }
    }

    private fun onScanTimeout() {
        if (activeScanCallback == null) return
        stopScanInternal()

        if (scanningForReconnect) {
            val message = "Reconnect attempt $reconnectAttempts failed: no matching bike advertisement."
            log(LogDirection.ERROR, message)
            scheduleReconnect(message)
            return
        }

        if (_state.value.phase == ConnectionPhase.Scanning) {
            log(LogDirection.INFO, "Scan finished: no bike found.")
            _state.update {
                it.copy(
                    phase = ConnectionPhase.Idle,
                    detail = "No bike found. Check that the bike is switched on and nearby, then scan again.",
                    reconnectAttempt = 0,
                    reconnectDelayMs = 0L,
                )
            }
            stopForegroundService()
        }
    }

    private fun connectToDevice(device: BluetoothDevice, name: String) {
        val gatt = try {
            device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } catch (e: SecurityException) {
            log(LogDirection.ERROR, "Connect failed: permission denied (${e.message}).")
            null
        } catch (e: RuntimeException) {
            log(LogDirection.ERROR, "Connect failed: ${e.message}.")
            null
        }
        if (gatt == null) {
            failConnection("Android could not start a GATT connection.")
            return
        }

        activeGatt = gatt
        pendingOperation = PendingOperation.NONE
        clearCharacteristics()

        val attemptText = if (scanningForReconnect) {
            " (attempt $reconnectAttempts of ${Protocol.MAX_RECONNECT_ATTEMPTS})"
        } else {
            ""
        }
        _state.update {
            it.copy(
                phase = ConnectionPhase.Connecting,
                detail = "Connecting to $name...$attemptText",
                deviceName = name,
                mtu = null,
                writeCharacteristicUuid = null,
                notifyCharacteristicUuid = null,
                reconnectDelayMs = 0L,
                writeInProgress = false,
                lastDataAtMs = 0L,
            )
        }
        val addressText = _state.value.deviceAddress ?: "address hidden"
        log(LogDirection.INFO, "Connecting to $name ($addressText)$attemptText.")

        mainHandler.removeCallbacks(connectTimeoutRunnable)
        mainHandler.postDelayed(connectTimeoutRunnable, Protocol.CONNECT_TIMEOUT_MS)
    }

    private fun startReconnectAttempt() {
        val attempt = reconnectAttempts
        val adapter = bluetoothAdapter
        val enabled = try {
            adapter?.isEnabled == true
        } catch (_: SecurityException) {
            false
        }

        if (adapter == null || !enabled || !BlePermissions.hasBle(appContext)) {
            val reason = "Reconnect attempt $attempt cannot scan: Bluetooth is off or permission is missing."
            log(LogDirection.ERROR, reason)
            scheduleReconnect(reason)
            return
        }

        scanningForReconnect = true
        _state.update {
            it.copy(
                phase = ConnectionPhase.Reconnecting,
                detail = "Searching for bike... (attempt $attempt of ${Protocol.MAX_RECONNECT_ATTEMPTS})",
                reconnectDelayMs = 0L,
            )
        }
        if (!startBleScan(isReconnect = true)) {
            scheduleReconnect("BLE scan could not start.")
        }
    }

    private fun scheduleReconnect(reason: String) {
        val nextAttempt = reconnectAttempts + 1
        if (nextAttempt > Protocol.MAX_RECONNECT_ATTEMPTS) {
            reconnectAttempts = Protocol.MAX_RECONNECT_ATTEMPTS
            scanningForReconnect = false
            reconnectRunnable = null
            pendingOperation = PendingOperation.NONE
            clearCharacteristics()
            closeGatt()

            _state.update {
                it.copy(
                    phase = ConnectionPhase.Disconnected,
                    detail = "Automatic reconnect stopped after ${Protocol.MAX_RECONNECT_ATTEMPTS} attempts. Check that the bike is switched on.",
                    mtu = null,
                    writeCharacteristicUuid = null,
                    notifyCharacteristicUuid = null,
                    reconnectAttempt = Protocol.MAX_RECONNECT_ATTEMPTS,
                    reconnectDelayMs = 0L,
                    showDisconnectedBanner = true,
                    writeInProgress = false,
                )
            }
            log(
                LogDirection.ERROR,
                "Reconnect stopped after ${Protocol.MAX_RECONNECT_ATTEMPTS} failed attempts. Bike disconnected.",
            )
            stopForegroundService()
            return
        }

        reconnectAttempts = nextAttempt
        scanningForReconnect = true
        val delayMs = Protocol.reconnectDelayMs(nextAttempt)

        reconnectRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable {
            reconnectRunnable = null
            val current = _state.value
            if (current.phase != ConnectionPhase.Reconnecting || reconnectAttempts != nextAttempt) {
                return@Runnable
            }
            startReconnectAttempt()
        }
        reconnectRunnable = runnable

        _state.update {
            it.copy(
                phase = ConnectionPhase.Reconnecting,
                detail = "Attempt $nextAttempt of ${Protocol.MAX_RECONNECT_ATTEMPTS} starts in ${DebugFormat.delay(delayMs)}.",
                reconnectAttempt = nextAttempt,
                reconnectDelayMs = delayMs,
                showDisconnectedBanner = false,
                mtu = null,
                writeCharacteristicUuid = null,
                notifyCharacteristicUuid = null,
                writeInProgress = false,
            )
        }
        mainHandler.postDelayed(runnable, delayMs)
        log(
            LogDirection.INFO,
            "Reconnect attempt $nextAttempt/${Protocol.MAX_RECONNECT_ATTEMPTS} scheduled in ${DebugFormat.delay(delayMs)} ($reason).",
        )
    }

    // ---------------------------------------------------------------------
    // GATT callbacks
    // ---------------------------------------------------------------------

    private val gattCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            mainHandler.post { handleConnectionStateChange(gatt, status, newState) }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            mainHandler.post { handleMtuChanged(gatt, mtu, status) }
        }

        override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
            mainHandler.post { handleRemoteRssi(gatt, rssi, status) }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            mainHandler.post { handleServicesDiscovered(gatt, status) }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            mainHandler.post { handleDescriptorWrite(gatt, descriptor, status) }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            mainHandler.post { handleCharacteristicWrite(gatt, characteristic, status) }
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int,
        ) {
            mainHandler.post { handleCharacteristicRead(gatt, characteristic, value.copyOf(), status) }
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            @Suppress("DEPRECATION")
            val value = characteristic.value?.copyOf() ?: ByteArray(0)
            mainHandler.post { handleCharacteristicRead(gatt, characteristic, value, status) }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            mainHandler.post { handleNotification(gatt, characteristic, value.copyOf()) }
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            // Android 13+ calls the value overload above. Older releases use this one.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            @Suppress("DEPRECATION")
            val value = characteristic.value?.copyOf() ?: ByteArray(0)
            mainHandler.post { handleNotification(gatt, characteristic, value) }
        }
    }

    private fun handleConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
        if (gatt !== activeGatt) return

        when (newState) {
            BluetoothProfile.STATE_CONNECTED -> {
                if (_state.value.phase != ConnectionPhase.Connecting) {
                    log(LogDirection.INFO, "Ignored duplicate GATT connected callback.")
                    return
                }
                mainHandler.removeCallbacks(connectTimeoutRunnable)
                log(LogDirection.INFO, "GATT connected (status=$status). Requesting MTU ${Protocol.REQUESTED_MTU}.")

                pendingOperation = PendingOperation.REQUEST_MTU
                _state.update {
                    it.copy(phase = ConnectionPhase.Discovering, detail = "Negotiating MTU...")
                }
                scheduleGattOperationTimeout()

                val started = try {
                    gatt.requestMtu(Protocol.REQUESTED_MTU)
                } catch (_: SecurityException) {
                    false
                }
                if (!started) {
                    failConnection("Android rejected the MTU request.")
                }
            }

            BluetoothProfile.STATE_DISCONNECTED -> {
                val wasConnected = _state.value.phase == ConnectionPhase.Connected
                if (wasConnected) disconnectWasBikeOff = true
                val reason = if (status == BluetoothGatt.GATT_SUCCESS) {
                    "Bike closed the GATT connection."
                } else {
                    "GATT disconnected with status $status."
                }
                failConnection(reason)
            }

            else -> log(LogDirection.INFO, "GATT state changed: newState=$newState, status=$status.")
        }
    }

    private fun handleRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
        if (gatt !== activeGatt) return
        if (status != BluetoothGatt.GATT_SUCCESS) {
            log(LogDirection.ERROR, "Signal strength read failed (status=$status).")
            return
        }
        _state.update { it.copy(rssi = rssi) }
        log(LogDirection.INFO, "Signal strength: $rssi dBm.")
    }

    private fun handleMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
        if (gatt !== activeGatt) return
        if (pendingOperation != PendingOperation.REQUEST_MTU) {
            log(LogDirection.INFO, "Ignored unsolicited MTU callback (MTU=$mtu, status=$status).")
            return
        }
        mainHandler.removeCallbacks(gattOperationTimeoutRunnable)

        if (status != BluetoothGatt.GATT_SUCCESS || mtu < Protocol.MINIMUM_MTU) {
            failConnection(
                "MTU negotiation failed: status=$status, MTU=$mtu, need at least ${Protocol.MINIMUM_MTU}.",
            )
            return
        }

        log(LogDirection.INFO, "MTU negotiated: $mtu bytes.")
        _state.update {
            it.copy(mtu = mtu, detail = "Discovering GATT services...")
        }

        pendingOperation = PendingOperation.DISCOVER_SERVICES
        scheduleGattOperationTimeout()
        val started = try {
            gatt.discoverServices()
        } catch (_: SecurityException) {
            false
        }
        if (!started) {
            failConnection("Android rejected service discovery.")
        }
    }

    private fun handleServicesDiscovered(gatt: BluetoothGatt, status: Int) {
        if (gatt !== activeGatt) return
        if (pendingOperation != PendingOperation.DISCOVER_SERVICES) return
        mainHandler.removeCallbacks(gattOperationTimeoutRunnable)

        if (status != BluetoothGatt.GATT_SUCCESS) {
            failConnection("Service discovery failed with status $status.")
            return
        }

        val services = gatt.services.orEmpty()
        logGattTable(services)

        val dataServiceUuid = Protocol.DATA_SERVICE_UUID
        val dataService = services.firstOrNull { it.uuid == dataServiceUuid }
        if (dataService == null) {
            failConnection("Data service $dataServiceUuid is not on this device.")
            return
        }

        val characteristics = dataService.characteristics.orEmpty()
        val requestedWrite = Protocol.WRITE_CHARACTERISTIC_UUID
        val requestedNotify = Protocol.NOTIFY_CHARACTERISTIC_UUID

        val write = if (requestedWrite != null) {
            characteristics.firstOrNull { it.uuid == requestedWrite }
        } else {
            characteristics
                .filter { it.uuid != requestedNotify && isWritable(it) }
                .singleOrNull()
        }
        val notify = if (requestedNotify != null) {
            characteristics.firstOrNull { it.uuid == requestedNotify }
        } else {
            characteristics
                .filter { it.uuid != requestedWrite && isNotifiable(it) }
                .singleOrNull()
        }

        if (write == null) {
            failConnection(
                if (requestedWrite != null) {
                    "Write characteristic $requestedWrite was not found in the data service."
                } else {
                    "No single writable characteristic in the data service. Set WRITE_CHARACTERISTIC_UUID in Protocol.kt."
                },
            )
            return
        }
        if (notify == null) {
            failConnection(
                if (requestedNotify != null) {
                    "Notify characteristic $requestedNotify was not found in the data service."
                } else {
                    "No single notifiable characteristic in the data service. Set NOTIFY_CHARACTERISTIC_UUID in Protocol.kt."
                },
            )
            return
        }
        if (write.uuid == notify.uuid) {
            failConnection("Write and notify resolve to the same characteristic ${write.uuid}. Set both UUIDs in Protocol.kt.")
            return
        }

        val securityService = services.firstOrNull { it.uuid == Protocol.SECURITY_SERVICE_UUID }
        val securityControl = securityService?.characteristics
            ?.firstOrNull { it.uuid == Protocol.SECURITY_CONTROL_UUID }
        val securityDataSource = securityService?.characteristics
            ?.firstOrNull { it.uuid == Protocol.SECURITY_DATA_SOURCE_UUID }
        val securityStatus = securityService?.characteristics
            ?.firstOrNull { it.uuid == Protocol.SECURITY_STATUS_UUID }
        val assignmentService = services.firstOrNull { it.uuid == Protocol.ASSIGNMENT_SERVICE_UUID }
        val assignmentControl = assignmentService?.characteristics
            ?.firstOrNull { it.uuid == Protocol.ASSIGNMENT_CONTROL_UUID }

        if (securityControl == null || securityDataSource == null || securityStatus == null) {
            failConnection("Security service characteristics are missing on this bike.")
            return
        }
        if (assignmentControl == null) {
            failConnection("Assignment control characteristic is missing on this bike.")
            return
        }

        dataControlCharacteristic = write
        buttonsCharacteristic = notify
        assignmentControlCharacteristic = assignmentControl
        securityControlCharacteristic = securityControl
        securityDataSourceCharacteristic = securityDataSource
        securityStatusCharacteristic = securityStatus

        _state.update {
            it.copy(
                writeCharacteristicUuid = write.uuid.toString(),
                notifyCharacteristicUuid = notify.uuid.toString(),
                detail = "Subscribing to bike notifications...",
            )
        }
        log(
            LogDirection.INFO,
            "Data service ${dataService.uuid}: write=${write.uuid}, notify=${notify.uuid}.",
        )
        log(LogDirection.INFO, "Starting Honda SAB security handshake and assignment registration.")

        beginSetup(gatt)
    }

    // ---------------------------------------------------------------------
    // SAB setup: notifications, security handshake, assignments
    // ---------------------------------------------------------------------

    private fun beginSetup(gatt: BluetoothGatt) {
        setupJob?.cancel()
        setupJob = scope.launch {
            try {
                val seeds = withContext(Dispatchers.Default) { SabProtocol.generateRsaKeyPair() }
                runSetup(gatt, seeds)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failSetup("Setup failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    private suspend fun runSetup(gatt: BluetoothGatt, keyPair: java.security.KeyPair) {
        val dataControl = dataControlCharacteristic ?: return failSetup("Setup failed: Data.ControlPoint is missing.")
        val buttons = buttonsCharacteristic ?: return failSetup("Setup failed: Data.Buttons is missing.")
        val assignmentControl = assignmentControlCharacteristic
            ?: return failSetup("Setup failed: Assignment.Control is missing.")
        val securityControl = securityControlCharacteristic
            ?: return failSetup("Setup failed: Security.ControlPoint is missing.")
        val securityDataSource = securityDataSourceCharacteristic
            ?: return failSetup("Setup failed: Security.DataSource is missing.")
        val securityStatus = securityStatusCharacteristic
            ?: return failSetup("Setup failed: Security.Status is missing.")

        // 1. Subscribe to buttons, Data.ControlPoint receipts and Assignment.Control results.
        if (!subscribe(gatt, buttons)) return failSetup("Could not subscribe to Data.Buttons notifications.")
        if (!subscribe(gatt, dataControl)) return failSetup("Could not subscribe to Data.ControlPoint receipts.")
        if (!subscribe(gatt, assignmentControl)) return failSetup("Could not subscribe to Assignment.Control notifications.")
        log(LogDirection.INFO, "Notifications subscribed: Data.Buttons, Data.ControlPoint, Assignment.Control.")

        // 2. Security status and key exchange.
        val statusUuid = securityStatus.uuid.toString()
        log(LogDirection.INFO, "Reading Security.Status...")
        val statusBytes = readCharacteristic(gatt, securityStatus)
        val securityStatusByte = statusBytes?.firstOrNull()?.toInt()?.and(0xFF)
        log(
            LogDirection.INFO,
            "Security.Status read: ${securityStatusByte ?: "no data"} " +
                "(${if (securityStatusByte == Protocol.SECURITY_STATUS_KEY_PRESENT) "bike has a key" else "no key or unknown"}).",
        )

        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val address = _state.value.deviceAddress ?: "default"
        val storedKey = prefs.getString(KEY_PREFIX + address, null)?.let(SabProtocol::hexToBytes)
        var aesKey: ByteArray

        if (storedKey != null && securityStatusByte == Protocol.SECURITY_STATUS_KEY_PRESENT) {
            aesKey = storedKey
            // Reuse the saved key, but still run a fresh exchange if validation rejects it below.
            log(LogDirection.INFO, "Using saved AES key for $address.")
        } else {
            log(
                LogDirection.INFO,
                "Starting key exchange with the bike " +
                    "(Security.Status=${securityStatusByte ?: "?"}, saved key=${if (storedKey == null) "none" else "yes"})...",
            )
            _state.update { it.copy(detail = "Exchanging encryption key with the bike...") }
            val exchanged = exchangeKey(gatt, keyPair, securityControl, securityDataSource)
            if (exchanged == null) {
                failSetup(
                    "Key exchange failed. If RoadSync or another phone is paired to the bike, " +
                        "delete that pairing on the dash, then scan again.",
                )
                return
            }
            aesKey = exchanged
            prefs.edit().putString(KEY_PREFIX + address, SabProtocol.bytesToHex(aesKey)).apply()
            log(LogDirection.INFO, "Key exchange complete. AES key saved: ${SabProtocol.bytesToHex(aesKey)}")
        }

        // 3. Key validation.
        _state.update { it.copy(detail = "Validating security key...") }
        log(LogDirection.INFO, "Sending security validation frame...")
        val validation = SabProtocol.validationFrame(aesKey)
        if (!writeCharacteristic(gatt, securityControl, validation, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)) {
            failSetup("Security validation write failed.")
            return
        }
        log(LogDirection.INFO, "Reading Security.DataSource (validation response)...")
        val validationResponse = readCharacteristic(gatt, securityDataSource)
        if (validationResponse == null) {
            failSetup("Security.DataSource read failed (validation response).")
            return
        }
        val validationResult = SabProtocol.parseValidationResponse(validationResponse, aesKey)
        if (validationResult == null) {
            // A saved key can be stale (for example after the bike's pairing was reset).
            log(LogDirection.ERROR, "Saved key was rejected. Retrying with a fresh key exchange...")
            prefs.edit().remove(KEY_PREFIX + address).apply()
            val exchanged = exchangeKey(gatt, keyPair, securityControl, securityDataSource)
            if (exchanged == null) {
                failSetup(
                    "Security validation failed and the key exchange was rejected. " +
                        "Delete the bike pairing on the dash, then scan again.",
                )
                return
            }
            aesKey = exchanged
            prefs.edit().putString(KEY_PREFIX + address, SabProtocol.bytesToHex(aesKey)).apply()
            val retryFrame = SabProtocol.validationFrame(aesKey)
            if (!writeCharacteristic(gatt, securityControl, retryFrame, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)) {
                failSetup("Security validation write failed after key exchange.")
                return
            }
            val retryResponse = readCharacteristic(gatt, securityDataSource)
            val retryResult = retryResponse?.let { SabProtocol.parseValidationResponse(it, aesKey) }
            if (retryResult == null) {
                failSetup("Security validation failed after key exchange.")
                return
            }
            log(LogDirection.INFO, "Security validation OK. Increment counter=${retryResult.counter}.")
        } else {
            log(
                LogDirection.INFO,
                "Security validation OK. Increment counter=${validationResult.counter} " +
                    "(status read was from $statusUuid).",
            )
        }

        // 4. Assignment registration.
        _state.update { it.copy(detail = "Registering buttons with the bike...") }
        log(LogDirection.INFO, "Registering assignments (buttons and colours)...")
        val frames = SabProtocol.assignmentFrames(startId = 1)
        var failures = 0
        for (frame in frames) {
            val deferred = CompletableDeferred<ByteArray?>()
            pendingAssignmentNotification = deferred
            val sent = writeCharacteristic(
                gatt,
                assignmentControl,
                frame.bytes,
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE,
            )
            if (!sent) {
                if (pendingAssignmentNotification === deferred) pendingAssignmentNotification = null
                log(LogDirection.ERROR, "Assignment ${frame.label} write failed.")
                failures++
                continue
            }
            val result = if (frame.requestId == 0) {
                null
            } else {
                withTimeoutOrNull(Protocol.ASSIGNMENT_RESULT_TIMEOUT_MS) { deferred.await() }
            }
            if (pendingAssignmentNotification === deferred) pendingAssignmentNotification = null

            if (frame.requestId == 0) {
                log(LogDirection.INFO, "Assignment end frame sent.")
                continue
            }
            if (result == null) {
                log(LogDirection.ERROR, "Assignment ${frame.label} got no result notification in time.")
                failures++
                continue
            }
            val parsed = SabProtocol.parseAssignmentResult(result)
            if (parsed == null) {
                log(LogDirection.ERROR, "Assignment ${frame.label} returned an unexpected result.")
                failures++
            } else if (parsed.status == Protocol.ASSIGNMENT_STATUS_OK ||
                parsed.status == Protocol.ASSIGNMENT_STATUS_ALREADY_REGISTERED
            ) {
                log(LogDirection.INFO, "Assignment ${frame.label} OK (status=${parsed.status}).")
            } else {
                val errorText = parsed.errorPosition?.let { String.format(Locale.US, "0x%02X", it) } ?: "-"
                log(
                    LogDirection.ERROR,
                    "Assignment ${frame.label} failed: status=${parsed.status}, errorPosition=$errorText.",
                )
                failures++
            }
        }
        if (failures > 0) {
            log(LogDirection.ERROR, "Assignment registration finished with $failures problem(s).")
        } else {
            log(LogDirection.INFO, "All assignments registered.")
        }

        // 5. Ask the dash to show the phone screen once (same bytes as Replay).
        _state.update { it.copy(detail = "Requesting phone screen...") }
        val modeRequest = Protocol.REPLAY_FRAME.copyOf()
        if (modeRequest.isNotEmpty()) {
            val ok = writeCharacteristic(
                gatt,
                dataControl,
                modeRequest,
                writeTypeFor(dataControl) ?: BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE,
            )
            log(
                if (ok) LogDirection.INFO else LogDirection.ERROR,
                if (ok) "Phone screen request sent (0A 01)." else "Phone screen request write failed.",
            )
        }

        // 6. Ready.
        setupJob = null
        pendingOperation = PendingOperation.NONE
        reconnectAttempts = 0
        scanningForReconnect = false
        val mtu = _state.value.mtu
        val bikeAddress = _state.value.deviceAddress
        val bikeName = _state.value.deviceName
        val savedName = bikeName ?: bikeAddress
        if (!savedName.isNullOrBlank()) {
            prefs.edit()
                .putString(KEY_SAVED_BIKE_ADDRESS, bikeAddress.orEmpty())
                .putString(KEY_SAVED_BIKE_NAME, savedName)
                .apply()
        }
        _state.update {
            it.copy(
                phase = ConnectionPhase.Connected,
                detail = "Bike link ready. Security validated, buttons registered and phone screen requested.",
                reconnectAttempt = 0,
                reconnectDelayMs = 0L,
                showDisconnectedBanner = false,
                writeInProgress = false,
                savedBikeName = savedName ?: it.savedBikeName,
            )
        }
        log(LogDirection.INFO, "Bike ready. Setup complete. MTU=${mtu ?: "?"} bytes.")
        requestRemoteRssi(gatt)
        HnessLinkApp.from(appContext).onBikeConnected()
        maybeSendNavigationScreen(force = true)
    }

    private suspend fun exchangeKey(
        gatt: BluetoothGatt,
        keyPair: java.security.KeyPair,
        securityControl: BluetoothGattCharacteristic,
        securityDataSource: BluetoothGattCharacteristic,
    ): ByteArray? {
        val publicKey = keyPair.public as? RSAPublicKey ?: return null
        val privateKey = keyPair.private as? RSAPrivateKey ?: return null
        val frame = SabProtocol.keyExchangeFrame(publicKey)
        val sent = writeCharacteristic(
            gatt,
            securityControl,
            frame,
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
        )
        if (!sent) {
            log(LogDirection.ERROR, "Key exchange write failed.")
            return null
        }
        log(LogDirection.INFO, "Key exchange frame sent (${frame.size} B). Reading Security.DataSource...")
        val cipher = readCharacteristic(gatt, securityDataSource)
        if (cipher == null) {
            log(LogDirection.ERROR, "Key exchange read failed.")
            return null
        }
        log(LogDirection.INFO, "Key response read (${cipher.size} B). Decrypting with RSA...")
        if (cipher.size != SabProtocol.RSA_MODULUS_BYTES) {
            log(
                LogDirection.ERROR,
                "Key response has ${cipher.size} bytes, expected ${SabProtocol.RSA_MODULUS_BYTES}.",
            )
            return null
        }
        val plain = withContext(Dispatchers.Default) { SabProtocol.rsaRawDecrypt(privateKey, cipher) }
        if (plain == null) {
            log(LogDirection.ERROR, "RSA decrypt of the key response failed.")
            return null
        }
        val key = SabProtocol.extractAesKey(plain)
        if (key == null) {
            log(LogDirection.ERROR, "Key response CRC check failed. The bike may hold another phone's key.")
            return null
        }
        return key
    }

    private suspend fun subscribe(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic): Boolean {
        val enabled = try {
            gatt.setCharacteristicNotification(characteristic, true)
        } catch (_: SecurityException) {
            false
        }
        if (!enabled) {
            log(LogDirection.ERROR, "Android could not enable local notifications for ${characteristic.uuid}.")
            return false
        }
        val cccd = characteristic.getDescriptor(Protocol.CCCD_UUID)
        if (cccd == null) {
            log(LogDirection.ERROR, "No CCCD descriptor on ${characteristic.uuid}.")
            return false
        }
        val value = if ((characteristic.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        } else {
            BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        }
        val ok = writeDescriptor(gatt, cccd, value)
        if (ok) {
            log(LogDirection.INFO, "Subscribed to ${characteristic.uuid}.")
        } else {
            log(LogDirection.ERROR, "CCCD write failed for ${characteristic.uuid}.")
        }
        return ok
    }

    // ---------------------------------------------------------------------
    // GATT callback handlers for setup / reads / writes / notifications
    // ---------------------------------------------------------------------

    private fun handleDescriptorWrite(
        gatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        status: Int,
    ) {
        if (gatt !== activeGatt) return
        val deferred = pendingDescriptor
        if (deferred != null && descriptor.uuid == Protocol.CCCD_UUID) {
            pendingDescriptor = null
            deferred.complete(status == BluetoothGatt.GATT_SUCCESS)
            return
        }
        log(LogDirection.INFO, "Ignored descriptor write for ${descriptor.uuid} (status=$status).")
    }

    private fun handleCharacteristicRead(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
        status: Int,
    ) {
        if (gatt !== activeGatt) return
        val deferred = pendingRead
        if (deferred != null) {
            pendingRead = null
            if (status == BluetoothGatt.GATT_SUCCESS) {
                logBytes(LogDirection.RX, "read <- ${characteristic.uuid}", value)
                _state.update { it.copy(lastDataAtMs = System.currentTimeMillis()) }
                deferred.complete(value)
            } else {
                log(LogDirection.ERROR, "Read of ${characteristic.uuid} failed (status=$status).")
                deferred.complete(null)
            }
            return
        }
        log(LogDirection.INFO, "Ignored read callback for ${characteristic.uuid} (status=$status).")
    }

    private fun handleCharacteristicWrite(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        status: Int,
    ) {
        if (gatt !== activeGatt) return
        val deferred = pendingWrite
        if (deferred != null) {
            pendingWrite = null
            if (status != BluetoothGatt.GATT_SUCCESS) {
                log(
                    LogDirection.ERROR,
                    "Write to ${characteristic.uuid} failed (status=$status).",
                )
            }
            deferred.complete(status == BluetoothGatt.GATT_SUCCESS)
            return
        }
        log(LogDirection.INFO, "Ignored write callback for ${characteristic.uuid} (status=$status).")
    }

    private fun handleNotification(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
    ) {
        if (gatt !== activeGatt) return
        _state.update { it.copy(lastDataAtMs = System.currentTimeMillis()) }
        val uuid = characteristic.uuid
        when (uuid) {
            dataControlCharacteristic?.uuid -> {
                logBytes(LogDirection.RX, "receipt <- $uuid", value)
                val receipt = SabProtocol.parseReceipt(value)
                if (receipt != null) {
                    val errorText = receipt.errorPosition
                        ?.let { " errorPosition=${String.format(Locale.US, "0x%02X", it)}" } ?: ""
                    log(
                        LogDirection.INFO,
                        "Receipt: command=${String.format(Locale.US, "0x%02X", receipt.command)} " +
                            "requestId=${receipt.requestId} status=${receipt.status}" +
                            (if (receipt.status == 0x01) " (OK)" else "") + errorText,
                    )
                }
            }

            buttonsCharacteristic?.uuid -> {
                logBytes(LogDirection.RX, "button <- $uuid", value)
                when (value.firstOrNull()?.toInt()?.and(0xFF)) {
                    0x09 -> {
                        dashOnPhoneScreen = true
                        maybeSendNavigationScreen(force = true)
                    }

                    0x0A -> dashOnPhoneScreen = false
                }
                MediaButtonHandler.handleButtonEvent(
                    context = appContext,
                    log = { direction, message -> this.log(direction, message) },
                    rawBytes = value,
                )
            }

            assignmentControlCharacteristic?.uuid -> {
                logBytes(LogDirection.RX, "assignment result <- $uuid", value)
                val deferred = pendingAssignmentNotification
                if (deferred != null && !deferred.isCompleted) {
                    deferred.complete(value)
                }
            }

            else -> log(LogDirection.INFO, "Ignored notification from $uuid.")
        }
    }

    // ---------------------------------------------------------------------
    // Suspend GATT helpers
    // ---------------------------------------------------------------------

    private suspend fun readCharacteristic(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
    ): ByteArray? {
        val deferred = CompletableDeferred<ByteArray?>()
        pendingRead = deferred
        val started = try {
            gatt.readCharacteristic(characteristic)
        } catch (_: SecurityException) {
            false
        }
        if (!started) {
            if (pendingRead === deferred) pendingRead = null
            log(LogDirection.ERROR, "Android rejected the read of ${characteristic.uuid}.")
            return null
        }
        val result = withTimeoutOrNull(Protocol.GATT_OPERATION_TIMEOUT_MS) { deferred.await() }
        if (pendingRead === deferred) pendingRead = null
        if (result == null && !deferred.isCompleted) {
            log(LogDirection.ERROR, "Read of ${characteristic.uuid} timed out.")
        }
        return result
    }

    private suspend fun writeCharacteristic(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
        writeType: Int,
    ): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        pendingWrite = deferred
        val started = writeCharacteristicRaw(gatt, characteristic, value, writeType)
        if (!started) {
            if (pendingWrite === deferred) pendingWrite = null
            log(LogDirection.ERROR, "Android rejected the write to ${characteristic.uuid}.")
            return false
        }
        logBytes(LogDirection.TX, "write -> ${characteristic.uuid}", value)
        val result = withTimeoutOrNull(Protocol.GATT_OPERATION_TIMEOUT_MS) { deferred.await() }
        if (pendingWrite === deferred) pendingWrite = null
        if (result == null) {
            if (!deferred.isCompleted) {
                log(LogDirection.ERROR, "Write to ${characteristic.uuid} timed out.")
            }
            return false
        }
        return result
    }

    private suspend fun writeDescriptor(
        gatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray,
    ): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        pendingDescriptor = deferred
        val started = writeDescriptorRaw(gatt, descriptor, value)
        if (!started) {
            if (pendingDescriptor === deferred) pendingDescriptor = null
            log(LogDirection.ERROR, "Android rejected the descriptor write ${descriptor.uuid}.")
            return false
        }
        val result = withTimeoutOrNull(Protocol.GATT_OPERATION_TIMEOUT_MS) { deferred.await() }
        if (pendingDescriptor === deferred) pendingDescriptor = null
        if (result == null) {
            if (!deferred.isCompleted) {
                log(LogDirection.ERROR, "Descriptor write ${descriptor.uuid} timed out.")
            }
            return false
        }
        return result
    }

    // ---------------------------------------------------------------------
    // Timeouts and failures
    // ---------------------------------------------------------------------

    private fun onConnectTimeout() {
        if (activeGatt == null || _state.value.phase != ConnectionPhase.Connecting) return
        failConnection("Connection timed out after ${DebugFormat.delay(Protocol.CONNECT_TIMEOUT_MS)}.")
    }

    private fun onGattOperationTimeout() {
        val timeout = DebugFormat.delay(Protocol.GATT_OPERATION_TIMEOUT_MS)
        when (pendingOperation) {
            PendingOperation.REQUEST_MTU -> failConnection("MTU request timed out after $timeout.")
            PendingOperation.DISCOVER_SERVICES -> failConnection("Service discovery timed out after $timeout.")
            PendingOperation.NONE -> Unit
        }
    }

    private fun failSetup(reason: String) {
        // Called from inside setupJob: clear it first so failConnection does not cancel this coroutine.
        setupJob = null
        failConnection(reason)
    }

    private fun cancelSetup() {
        setupJob?.cancel()
        setupJob = null
        clearPendingGattOps()
    }

    private fun clearPendingGattOps() {
        pendingRead?.complete(null)
        pendingRead = null
        pendingWrite?.complete(false)
        pendingWrite = null
        pendingDescriptor?.complete(false)
        pendingDescriptor = null
        pendingAssignmentNotification?.complete(null)
        pendingAssignmentNotification = null
    }

    private fun clearCharacteristics() {
        val endedOnPowerOff = disconnectWasBikeOff
        disconnectWasBikeOff = false
        HnessLinkApp.from(appContext).onBikeDisconnected(endedOnPowerOff)
        MediaButtonHandler.cancelPending()
        mainHandler.removeCallbacks(navigationSendRunnable)
        navigationSendInProgress = false
        navigationSendQueued = false
        navigationRequestId = 0
        lastSentNavigationKey = null
        lastSentNavigationAtMs = 0L
        dashOnPhoneScreen = false
        _state.update { it.copy(navigationScreenActive = false) }
        dataControlCharacteristic = null
        buttonsCharacteristic = null
        assignmentControlCharacteristic = null
        securityControlCharacteristic = null
        securityDataSourceCharacteristic = null
        securityStatusCharacteristic = null
    }

    private fun failConnection(reason: String) {
        mainHandler.removeCallbacks(connectTimeoutRunnable)
        mainHandler.removeCallbacks(gattOperationTimeoutRunnable)
        pendingOperation = PendingOperation.NONE
        cancelSetup()
        clearCharacteristics()
        closeGatt()

        log(LogDirection.ERROR, reason)
        _state.update {
            it.copy(
                mtu = null,
                writeCharacteristicUuid = null,
                notifyCharacteristicUuid = null,
                writeInProgress = false,
                rssi = null,
                lastDataAtMs = 0L,
            )
        }
        scheduleReconnect(reason)
    }

    // ---------------------------------------------------------------------
    // GATT helpers
    // ---------------------------------------------------------------------

    private fun scheduleGattOperationTimeout() {
        mainHandler.removeCallbacks(gattOperationTimeoutRunnable)
        mainHandler.postDelayed(gattOperationTimeoutRunnable, Protocol.GATT_OPERATION_TIMEOUT_MS)
    }

    private fun clearScheduledWork() {
        reconnectRunnable?.let { mainHandler.removeCallbacks(it) }
        reconnectRunnable = null
        mainHandler.removeCallbacks(scanTimeoutRunnable)
        mainHandler.removeCallbacks(connectTimeoutRunnable)
        mainHandler.removeCallbacks(gattOperationTimeoutRunnable)
    }

    private fun stopScanInternal() {
        val callback = activeScanCallback ?: return
        activeScanCallback = null
        try {
            bluetoothAdapter?.bluetoothLeScanner?.stopScan(callback)
        } catch (_: SecurityException) {
            // The scan is already gone with Bluetooth off or permission revoked.
        } catch (_: RuntimeException) {
            // Some vendor stacks throw when stopping a scan after Bluetooth turns off.
        }
    }

    private fun closeGatt() {
        val gatt = activeGatt ?: return
        activeGatt = null
        try {
            gatt.disconnect()
        } catch (_: RuntimeException) {
            // The link may already be gone.
        }
        try {
            gatt.close()
        } catch (_: RuntimeException) {
            // The stack may already have released the client.
        }
    }

    private fun writeDescriptorRaw(
        gatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray,
    ): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        try {
            gatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
        } catch (_: SecurityException) {
            false
        }
    } else {
        try {
            @Suppress("DEPRECATION")
            descriptor.value = value
            @Suppress("DEPRECATION")
            gatt.writeDescriptor(descriptor)
        } catch (_: SecurityException) {
            false
        }
    }

    private fun writeCharacteristicRaw(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
        writeType: Int,
    ): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        try {
            gatt.writeCharacteristic(characteristic, value, writeType) == BluetoothStatusCodes.SUCCESS
        } catch (_: SecurityException) {
            false
        }
    } else {
        try {
            @Suppress("DEPRECATION")
            characteristic.writeType = writeType
            @Suppress("DEPRECATION")
            characteristic.value = value
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(characteristic)
        } catch (_: SecurityException) {
            false
        }
    }

    private fun writeTypeFor(characteristic: BluetoothGattCharacteristic): Int? = when {
        (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ->
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT

        (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0 ->
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE

        else -> null
    }

    /** Drop the zero padding and control bytes some BLE stacks keep in the advertised name. */
    private fun cleanName(raw: String): String = raw.takeWhile { !it.isISOControl() }.trim()

    private fun isWritable(characteristic: BluetoothGattCharacteristic): Boolean =
        (characteristic.properties and (
            BluetoothGattCharacteristic.PROPERTY_WRITE or
                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE
            )) != 0

    private fun isNotifiable(characteristic: BluetoothGattCharacteristic): Boolean =
        (characteristic.properties and (
            BluetoothGattCharacteristic.PROPERTY_NOTIFY or
                BluetoothGattCharacteristic.PROPERTY_INDICATE
            )) != 0

    private fun scanErrorName(code: Int): String = when (code) {
        ScanCallback.SCAN_FAILED_ALREADY_STARTED -> "already started"
        ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED -> "app registration failed"
        ScanCallback.SCAN_FAILED_INTERNAL_ERROR -> "internal error"
        ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED -> "feature unsupported"
        ScanCallback.SCAN_FAILED_OUT_OF_HARDWARE_RESOURCES -> "out of hardware resources"
        ScanCallback.SCAN_FAILED_SCANNING_TOO_FREQUENTLY -> "scanning too frequently"
        else -> "unknown error"
    }

    // ---------------------------------------------------------------------
    // Foreground service
    // ---------------------------------------------------------------------

    private fun ensureForegroundService(): Boolean {
        if (serviceStarted) return true
        return try {
            ContextCompat.startForegroundService(
                appContext,
                Intent(appContext, BikeConnectionService::class.java),
            )
            serviceStarted = true
            true
        } catch (e: RuntimeException) {
            log(LogDirection.ERROR, "Foreground service could not start: ${e.message}")
            false
        }
    }

    private fun stopForegroundService() {
        if (!serviceStarted) return
        serviceStarted = false
        try {
            appContext.stopService(Intent(appContext, BikeConnectionService::class.java))
        } catch (_: RuntimeException) {
            // The service is already gone.
        }
    }

    // ---------------------------------------------------------------------
    // Debug log
    // ---------------------------------------------------------------------

    private fun logGattTable(services: List<BluetoothGattService>) {
        log(LogDirection.INFO, "GATT table: ${services.size} service(s).")
        for (service in services) {
            log(LogDirection.INFO, "Service ${service.uuid}")
            val characteristics = service.characteristics.orEmpty()
            if (characteristics.isEmpty()) {
                log(LogDirection.INFO, "  (no characteristics)")
                continue
            }
            for (characteristic in characteristics) {
                log(
                    LogDirection.INFO,
                    "  Characteristic ${characteristic.uuid} props=${propertyNames(characteristic.properties)}",
                )
                for (descriptor in characteristic.descriptors.orEmpty()) {
                    log(LogDirection.INFO, "    Descriptor ${descriptor.uuid}")
                }
            }
        }
    }

    private fun propertyNames(properties: Int): String {
        val names = mutableListOf<String>()
        if ((properties and BluetoothGattCharacteristic.PROPERTY_READ) != 0) names += "READ"
        if ((properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) names += "WRITE"
        if ((properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) names += "WRITE_NO_RESPONSE"
        if ((properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) names += "NOTIFY"
        if ((properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) names += "INDICATE"
        val hex = String.format(Locale.US, "0x%02X", properties and 0xFF)
        return if (names.isEmpty()) hex else "$hex [${names.joinToString("|")}]"
    }

    private fun log(direction: LogDirection, label: String) {
        when (direction) {
            LogDirection.ERROR -> Log.e(TAG, label)
            LogDirection.INFO -> Log.i(TAG, label)
            else -> Unit
        }
        appendLog(
            DebugLogEntry(
                id = nextLogId++,
                timestampMs = System.currentTimeMillis(),
                direction = direction,
                label = label,
            ),
        )
    }

    private fun logBytes(direction: LogDirection, label: String, bytes: ByteArray) {
        val copy = bytes.copyOf()
        Log.d(TAG, "${direction.name} $label (${copy.size} B)\n${DebugFormat.hexDump(copy)}")
        appendLog(
            DebugLogEntry(
                id = nextLogId++,
                timestampMs = System.currentTimeMillis(),
                direction = direction,
                label = "$label (${copy.size} B)",
                payload = copy,
            ),
        )
    }

    private fun appendLog(entry: DebugLogEntry) {
        _state.update { current ->
            val updated = current.logs + entry
            val trimmed = if (updated.size > Protocol.MAX_DEBUG_ENTRIES) {
                updated.takeLast(Protocol.MAX_DEBUG_ENTRIES)
            } else {
                updated
            }
            current.copy(logs = trimmed)
        }
    }

    companion object {
        private const val TAG = "HnessLinkBle"
        private const val PREFS_NAME = "sab_pairing"
        private const val KEY_PREFIX = "aes_key_"
        private const val KEY_NAVIGATION_ENABLED = "navigation_display_enabled"
        private const val KEY_SAVED_BIKE_ADDRESS = "saved_bike_address"
        private const val KEY_SAVED_BIKE_NAME = "saved_bike_name"
        private const val NAVIGATION_MIN_INTERVAL_MS = 800L
        private const val NAVIGATION_REFRESH_MS = 10_000L
    }
}
