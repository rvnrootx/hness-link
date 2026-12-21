package com.hnesslink.obd

import com.hnesslink.model.ObdSnapshot
import com.hnesslink.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Polls the live PIDs at a fixed rate (default 500 ms = 2 Hz, to save battery)
 * and publishes the latest values as [ObdSnapshot].
 */
class ObdPoller(
    private val link: ObdLink,
    private val intervalMs: Long = 500L,
    private val mutex: Mutex = Mutex(),
    private val onFailure: () -> Unit = {},
) {

    private val _snapshot = MutableStateFlow(ObdSnapshot())
    val snapshot: StateFlow<ObdSnapshot> = _snapshot.asStateFlow()

    private var job: Job? = null

    val isRunning: Boolean
        get() = job?.isActive == true

    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            var emptyCycles = 0
            while (isActive) {
                if (!link.isConnected) break
                val startedAt = System.currentTimeMillis()
                val valid = pollCycle()
                if (valid == 0) {
                    emptyCycles++
                    if (emptyCycles >= 3) {
                        Logger.error("OBD poller: adapter stopped answering.")
                        onFailure()
                        break
                    }
                } else {
                    emptyCycles = 0
                }
                val elapsed = System.currentTimeMillis() - startedAt
                delay((intervalMs - elapsed).coerceAtLeast(50L))
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /** Runs one poll cycle now and returns the snapshot (used by tests too). */
    suspend fun pollOnce(): ObdSnapshot {
        pollCycle()
        return _snapshot.value
    }

    /** Returns the number of PIDs decoded in this cycle. */
    private suspend fun pollCycle(): Int {
        val old = _snapshot.value
        var rpm = old.rpm
        var speed = old.speedKmh
        var coolant = old.coolantC
        var fuel = old.fuelPercent
        var voltage = old.voltage
        var valid = 0
        for (pid in ObdCommand.LIVE_PIDS) {
            val response = mutex.withLock {
                link.exchange(pid, ObdLink.DEFAULT_TIMEOUT_MS)
            } ?: continue
            val value = ObdCommand.decodePid(response, pid) ?: continue
            valid++
            when (pid) {
                ObdCommand.RPM -> rpm = value
                ObdCommand.SPEED -> speed = value
                ObdCommand.COOLANT -> coolant = value
                ObdCommand.FUEL_LEVEL -> fuel = value
                ObdCommand.VOLTAGE -> voltage = value
            }
        }
        if (valid > 0) {
            _snapshot.value = ObdSnapshot(
                rpm = rpm,
                speedKmh = speed,
                coolantC = coolant,
                fuelPercent = fuel,
                voltage = voltage,
                updatedAtMs = System.currentTimeMillis(),
            )
        }
        return valid
    }
}
