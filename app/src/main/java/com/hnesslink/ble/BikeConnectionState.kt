package com.hnesslink.ble

import com.hnesslink.Protocol
import com.hnesslink.nav.NavigationInfo

enum class ConnectionPhase {
    Idle,
    Scanning,
    Connecting,
    Discovering,
    Connected,
    Reconnecting,
    Disconnected,
}

data class BikeConnectionState(
    val phase: ConnectionPhase = ConnectionPhase.Idle,
    val detail: String = "Start a scan to find your bike.",
    val deviceName: String? = null,
    val deviceAddress: String? = null,
    val mtu: Int? = null,
    val writeCharacteristicUuid: String? = null,
    val notifyCharacteristicUuid: String? = null,
    val reconnectAttempt: Int = 0,
    val reconnectDelayMs: Long = 0L,
    val showDisconnectedBanner: Boolean = false,
    val writeInProgress: Boolean = false,
    val logs: List<DebugLogEntry> = emptyList(),
    val protocolConfigured: Boolean = Protocol.isBikeConfigured,
    val replayFrameReady: Boolean = Protocol.isReplayFrameReady,
    val navigationDisplayEnabled: Boolean = false,
    val navigationInfo: NavigationInfo? = null,
    val navigationScreenActive: Boolean = false,
    val savedBikeName: String? = null,
    val rssi: Int? = null,
    val lastDataAtMs: Long = 0L,
) {
    /** A session is running for scanning, connecting, reconnecting or connected. */
    val isActive: Boolean
        get() = phase == ConnectionPhase.Scanning ||
            phase == ConnectionPhase.Connecting ||
            phase == ConnectionPhase.Discovering ||
            phase == ConnectionPhase.Connected ||
            phase == ConnectionPhase.Reconnecting

    val isBusy: Boolean
        get() = phase == ConnectionPhase.Scanning ||
            phase == ConnectionPhase.Connecting ||
            phase == ConnectionPhase.Discovering ||
            phase == ConnectionPhase.Reconnecting

    val canReplay: Boolean
        get() = phase == ConnectionPhase.Connected && replayFrameReady && !writeInProgress
}
