package com.hnesslink.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import com.hnesslink.ble.LogDirection
import com.hnesslink.util.Logger
import java.io.InputStream
import java.util.Locale
import java.util.UUID

/** Minimal serial link the OBD code talks to. Fake versions are used in unit tests. */
interface ObdLink {
    val isConnected: Boolean

    /** Sends one ELM327 command (without CR) and returns the raw reply text, or null on timeout. */
    fun exchange(command: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): String?

    fun close()

    companion object {
        const val DEFAULT_TIMEOUT_MS = 1_000L
    }
}

/**
 * Feature 2: Bluetooth Classic SPP transport for an ELM327 adapter.
 *
 * Connection tries the normal, insecure and reflection rfcomm methods so it
 * works on older and newer Android releases. The ELM327 is a separate device
 * from the bike's HSVCS BLE link; both connections coexist.
 */
class Elm327Transport(private val context: Context) : ObdLink {

    private var socket: BluetoothSocket? = null
    private var input: InputStream? = null
    private val log = { direction: LogDirection, message: String -> Logger.log(direction, message) }

    override val isConnected: Boolean
        get() = try {
            socket?.isConnected == true
        } catch (_: Exception) {
            false
        }

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice): Boolean {
        close()
        try {
            (context.getSystemService(Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager)
                ?.adapter?.cancelDiscovery()
        } catch (_: Exception) {
            // Discovery cancel is only a speed-up.
        }
        val methods: List<Pair<String, () -> BluetoothSocket>> = listOf(
            "secure rfcomm" to { device.createRfcommSocketToServiceRecord(SPP_UUID) },
            "insecure rfcomm" to { device.createInsecureRfcommSocketToServiceRecord(SPP_UUID) },
            "reflection rfcomm channel 1" to { createRfcommSocketByReflection(device, 1) },
        )
        for ((index, entry) in methods.withIndex()) {
            val (label, create) = entry
            val candidate = try {
                create()
            } catch (e: Exception) {
                log(LogDirection.ERROR, "OBD connect ($label) could not create socket: ${e.message}.")
                continue
            }
            try {
                candidate.connect()
                socket = candidate
                input = candidate.inputStream
                log(LogDirection.INFO, "OBD socket connected with method ${index + 1} ($label).")
                return true
            } catch (e: Exception) {
                log(LogDirection.ERROR, "OBD connect (method ${index + 1}, $label) failed: ${e.message}.")
                try {
                    candidate.close()
                } catch (_: Exception) {
                    // Already dead.
                }
            }
        }
        return false
    }

    @SuppressLint("MissingPermission")
    private fun createRfcommSocketByReflection(device: BluetoothDevice, channel: Int): BluetoothSocket {
        val method = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
        return method.invoke(device, channel) as BluetoothSocket
    }

    /**
     * Runs ATZ, ATL0, ATS0, ATSH0, ATSP0 and reads the protocol with ATDPN/ATDP.
     * Returns a readable protocol description, or null when the adapter does
     * not answer the reset.
     */
    fun initialize(): String? {
        val reset = exchange("ATZ", 2_000L)
        if (reset == null || reset.isBlank()) {
            log(LogDirection.ERROR, "OBD init: adapter gave no answer to ATZ.")
            return null
        }
        log(LogDirection.INFO, "OBD init: ATZ -> ${clean(reset)}")
        val sequence = listOf(
            "ATL0" to "line feed off",
            "ATS0" to "spaces off",
            "ATSH0" to "header off",
            "ATSP0" to "auto protocol",
        )
        for ((command, label) in sequence) {
            val response = exchange(command)
            log(LogDirection.INFO, "OBD init: $command ($label) -> ${clean(response)}")
            if (command == "ATSH0" && clean(response).uppercase(Locale.US) != "OK") {
                // Some ELM327 clones reject ATSH0; ATH0 is the standard header-off command.
                val fallback = exchange("ATH0")
                log(LogDirection.INFO, "OBD init: ATH0 (header off fallback) -> ${clean(fallback)}")
            }
        }
        val dpn = clean(exchange("ATDPN"))
        val dp = clean(exchange("ATDP"))
        val protocol = protocolDescription(dpn, dp)
        log(LogDirection.INFO, "OBD init: protocol ATDPN=$dpn, ATDP=$dp -> $protocol")
        return protocol
    }

    override fun exchange(command: String, timeoutMs: Long): String? {
        val out = try {
            socket?.outputStream
        } catch (_: Exception) {
            null
        }
        val inp = input
        if (out == null || inp == null) {
            log(LogDirection.ERROR, "OBD exchange $command failed: not connected.")
            return null
        }
        return try {
            out.write("$command\r".toByteArray(Charsets.US_ASCII))
            out.flush()
            val buffer = StringBuilder()
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                val available = try {
                    inp.available()
                } catch (e: Exception) {
                    log(LogDirection.ERROR, "OBD read failed after $command: ${e.message}.")
                    return null
                }
                if (available > 0) {
                    val chunk = ByteArray(available)
                    val read = inp.read(chunk)
                    if (read <= 0) break
                    val text = String(chunk, 0, read, Charsets.US_ASCII)
                    buffer.append(text)
                    if (buffer.contains('>')) break
                } else {
                    Thread.sleep(10)
                }
            }
            val text = buffer.toString()
            if (text.isBlank()) null else text
        } catch (e: Exception) {
            log(LogDirection.ERROR, "OBD exchange $command failed: ${e.message}.")
            null
        }
    }

    override fun close() {
        val s = socket
        socket = null
        input = null
        if (s != null) {
            try {
                s.close()
            } catch (_: Exception) {
                // Already closed.
            }
        }
    }

    private fun clean(text: String?): String =
        text?.replace(">", "")?.replace("\r", " ")?.replace("\n", " ")?.trim()?.ifEmpty { "(no reply)" }
            ?: "(no reply)"

    companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

        /** Maps ATDPN/ATDP replies to a readable description. CAN protocols are 6-9. */
        fun protocolDescription(dpNum: String?, dp: String?): String {
            val raw = dpNum?.trim()?.uppercase(Locale.US).orEmpty()
            val code = raw.trimStart('A')
            val name = when (code) {
                "6" -> "ISO 15765-4 CAN (11-bit, 500 kbps)"
                "7" -> "ISO 15765-4 CAN (29-bit, 500 kbps)"
                "8" -> "ISO 15765-4 CAN (11-bit, 250 kbps)"
                "9" -> "ISO 15765-4 CAN (29-bit, 250 kbps)"
                "3" -> "ISO 9141-2 (K-Line)"
                "4" -> "ISO 14230-4 KWP (5 baud)"
                "5" -> "ISO 14230-4 KWP (fast)"
                "1" -> "SAE J1850 PWM"
                "2" -> "SAE J1850 VPW"
                "0" -> "No protocol detected"
                else -> dp?.trim()?.takeIf { it.isNotEmpty() } ?: "Unknown"
            }
            return if (code in setOf("6", "7", "8", "9")) "CAN: $name" else name
        }
    }
}
