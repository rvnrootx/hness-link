package com.hnesslink.obd

import android.bluetooth.BluetoothManager
import android.content.Context
import com.hnesslink.ble.BlePermissions
import com.hnesslink.ble.LogDirection
import com.hnesslink.model.Dtc
import com.hnesslink.model.ObdSnapshot
import com.hnesslink.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

data class ObdDevice(
    val name: String,
    val address: String,
)

data class ObdState(
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val deviceName: String? = null,
    val deviceAddress: String? = null,
    val protocol: String? = null,
    val status: String = "Not connected",
    val snapshot: ObdSnapshot = ObdSnapshot(),
    val storedDtcs: List<Dtc> = emptyList(),
    val pendingDtcs: List<Dtc> = emptyList(),
    val dtcScanDone: Boolean = false,
    val busy: Boolean = false,
)

/**
 * Feature 2: owns the OBD link, the live poller and the DTC reader.
 *
 * The OBD connection is independent of the bike's BLE connection. Polling
 * pauses when the phone battery is below 20% (see BatteryGuard.heavyTasksAllowed).
 */
class ObdManager(
    private val context: Context,
    private val isHeavyTasksAllowed: () -> Boolean = { true },
    private val log: (LogDirection, String) -> Unit = { direction, message ->
        Logger.log(direction, message)
    },
    private val transportFactory: () -> Elm327Transport = { Elm327Transport(context) },
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val mutex = Mutex()

    @Volatile
    private var transport: Elm327Transport? = null

    @Volatile
    private var poller: ObdPoller? = null

    @Volatile
    private var dtcReader: DtcReader? = null

    private val _state = MutableStateFlow(ObdState())
    val state: StateFlow<ObdState> = _state.asStateFlow()

    /** Live data poll interval. Set from Settings (1s, 2s or 5s). */
    @Volatile
    var pollIntervalMs: Long = 500L

    /** Paired Bluetooth devices. Pair the ELM327 in Android settings first (PIN usually 1234). */
    fun listPairedDevices(): List<ObdDevice> {
        if (!BlePermissions.hasBle(context)) {
            log(LogDirection.ERROR, "OBD device list: Bluetooth permission is missing.")
            return emptyList()
        }
        val adapter = try {
            (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        } catch (_: Exception) {
            null
        }
        if (adapter == null) return emptyList()
        return try {
            adapter.bondedDevices.orEmpty().map { device ->
                ObdDevice(name = device.name ?: "Unnamed Bluetooth device", address = device.address)
            }
        } catch (e: SecurityException) {
            log(LogDirection.ERROR, "OBD device list blocked: ${e.message}.")
            emptyList()
        }
    }

    /** Connects to the OBD adapter at [address], runs the ELM327 init and starts polling. */
    fun connect(address: String) {
        if (_state.value.connecting) return
        scope.launch {
            if (!BlePermissions.hasBle(context)) {
                updateStatus("Bluetooth permission is missing. Allow Nearby devices first.")
                log(LogDirection.ERROR, "OBD connect failed: Bluetooth permission is missing.")
                return@launch
            }
            val adapter = try {
                (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            } catch (_: Exception) {
                null
            }
            if (adapter == null) {
                updateStatus("This phone has no Bluetooth adapter.")
                return@launch
            }
            val device = try {
                adapter.bondedDevices.orEmpty().firstOrNull { it.address == address }
                    ?: adapter.getRemoteDevice(address)
            } catch (e: Exception) {
                updateStatus("OBD adapter was not found: ${e.message}.")
                log(LogDirection.ERROR, "OBD adapter $address not found: ${e.message}.")
                return@launch
            }
            val name = try {
                device.name ?: "OBD adapter"
            } catch (_: SecurityException) {
                "OBD adapter"
            }
            disconnectInternal()
            _state.update {
                it.copy(
                    connecting = true,
                    connected = false,
                    deviceName = name,
                    deviceAddress = address,
                    protocol = null,
                    snapshot = ObdSnapshot(),
                    storedDtcs = emptyList(),
                    pendingDtcs = emptyList(),
                    dtcScanDone = false,
                    status = "Connecting to $name...",
                )
            }
            log(LogDirection.INFO, "OBD connecting to $name ($address) via Bluetooth SPP.")

            val link = transportFactory()
            val socketOk = try {
                link.connect(device)
            } catch (e: Exception) {
                log(LogDirection.ERROR, "OBD connect error: ${e.message}.")
                false
            }
            if (!socketOk) {
                link.close()
                _state.update {
                    it.copy(
                        connecting = false,
                        connected = false,
                        status = "OBD adapter did not connect. Pair the ELM327 with PIN 1234 and try again.",
                    )
                }
                log(LogDirection.ERROR, "OBD connect failed: no socket for $address.")
                return@launch
            }
            val protocol = try {
                link.initialize()
            } catch (e: Exception) {
                log(LogDirection.ERROR, "OBD init error: ${e.message}.")
                null
            }
            if (protocol == null) {
                link.close()
                _state.update {
                    it.copy(
                        connecting = false,
                        connected = false,
                        status = "OBD adapter did not answer the init sequence.",
                    )
                }
                log(LogDirection.ERROR, "OBD init failed: no answer from ELM327.")
                return@launch
            }
            transport = link
            poller = ObdPoller(
                link = link,
                intervalMs = pollIntervalMs,
                mutex = mutex,
                onFailure = { onLinkLost() },
            )
            dtcReader = DtcReader(link, mutex)
            _state.update {
                it.copy(
                    connecting = false,
                    connected = true,
                    protocol = protocol,
                    status = "OBD connected. $protocol.",
                )
            }
            log(LogDirection.INFO, "OBD connected. Protocol: $protocol.")
            if (isHeavyTasksAllowed()) {
                poller?.start(scope)
            } else {
                log(LogDirection.INFO, "OBD polling paused: phone battery below 20%.")
                updateStatus("OBD connected ($protocol). Polling paused: phone battery below 20%.")
            }
        }
    }

    fun disconnect() {
        scope.launch {
            disconnectInternal()
            _state.update {
                it.copy(
                    connected = false,
                    connecting = false,
                    protocol = null,
                    snapshot = ObdSnapshot(),
                    busy = false,
                    status = "OBD disconnected.",
                )
            }
            log(LogDirection.INFO, "OBD disconnected by user.")
        }
    }

    /** Called by BatteryGuard when the phone goes below or back above 20%. */
    fun setHeavyTasksAllowed(allowed: Boolean) {
        scope.launch {
            val p = poller
            if (allowed) {
                if (_state.value.connected && p != null && !p.isRunning) {
                    p.start(scope)
                    log(LogDirection.INFO, "OBD polling resumed.")
                    _state.update { it.copy(status = "OBD connected. ${it.protocol ?: ""}".trim()) }
                }
            } else {
                if (p != null && p.isRunning) {
                    p.stop()
                    log(LogDirection.INFO, "OBD polling paused: phone battery below 20%.")
                    _state.update {
                        it.copy(status = "OBD polling paused: phone battery below 20%.")
                    }
                }
            }
        }
    }

    fun scanDtcs() {
        val reader = dtcReader ?: run {
            updateStatus("Connect the OBD adapter first.")
            return
        }
        if (_state.value.busy) return
        scope.launch {
            _state.update { it.copy(busy = true, status = "Scanning DTCs...") }
            val stored = reader.readStored()
            val pending = reader.readPending()
            _state.update {
                it.copy(
                    busy = false,
                    storedDtcs = stored,
                    pendingDtcs = pending,
                    dtcScanDone = true,
                    status = "DTC scan done: ${stored.size} stored, ${pending.size} pending.",
                )
            }
        }
    }

    /** Sends Mode 04 (clear DTCs) after the user confirms in the UI. */
    fun clearDtcs() {
        val reader = dtcReader ?: run {
            updateStatus("Connect the OBD adapter first.")
            return
        }
        if (_state.value.busy) return
        scope.launch {
            _state.update { it.copy(busy = true, status = "Clearing DTCs...") }
            val ok = reader.clear()
            _state.update {
                it.copy(
                    busy = false,
                    storedDtcs = if (ok) emptyList() else it.storedDtcs,
                    pendingDtcs = if (ok) emptyList() else it.pendingDtcs,
                    dtcScanDone = if (ok) false else it.dtcScanDone,
                    status = if (ok) "DTCs cleared." else "Clear DTCs failed.",
                )
            }
        }
    }

    private fun onLinkLost() {
        scope.launch {
            if (!_state.value.connected) return@launch
            disconnectInternal()
            _state.update {
                it.copy(
                    connected = false,
                    connecting = false,
                    protocol = null,
                    busy = false,
                    status = "OBD link lost. Reconnect the adapter.",
                )
            }
            log(LogDirection.ERROR, "OBD link lost.")
        }
    }

    private fun disconnectInternal() {
        poller?.stop()
        poller = null
        dtcReader = null
        val link = transport
        transport = null
        link?.close()
    }

    private fun updateStatus(text: String) {
        _state.update { it.copy(status = text) }
    }
}
