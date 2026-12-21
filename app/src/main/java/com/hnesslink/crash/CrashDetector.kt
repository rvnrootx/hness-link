package com.hnesslink.crash

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import com.hnesslink.AppSettings
import com.hnesslink.ble.LogDirection
import com.hnesslink.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Pure crash trigger logic so unit tests can feed synthetic sensor samples.
 *
 * Trigger: linear acceleration above [gThreshold] (gravity removed) AND tip
 * angle above [angleThresholdDeg] together inside a [windowMs] window.
 * Debounce: once both are seen, both must still hold [debounceMs] later. If
 * either clears first, the detector goes back to monitoring.
 */
class CrashDetectorCore(
    private val gThreshold: Double = 4.0,
    private val angleThresholdDeg: Double = 65.0,
    private val windowMs: Long = 500L,
    private val debounceMs: Long = 500L,
) {

    private data class Sample(val timeMs: Long, val spike: Boolean)

    private val window = ArrayDeque<Sample>()
    private var candidateSinceMs: Long? = null

    /** Feeds one sample. Returns true only on the sample that confirms a crash. */
    fun onSample(timestampMs: Long, linearAccelG: Double, tiltAngleDeg: Double): Boolean {
        val spike = linearAccelG > gThreshold && tiltAngleDeg > angleThresholdDeg
        window.addLast(Sample(timestampMs, spike))
        while (window.isNotEmpty() && timestampMs - window.first().timeMs > windowMs) {
            window.removeFirst()
        }
        val since = candidateSinceMs
        if (since == null) {
            if (window.any { it.spike }) candidateSinceMs = timestampMs
            return false
        }
        if (!spike) {
            // Either condition cleared before the timer expired: false alarm.
            candidateSinceMs = null
            return false
        }
        if (timestampMs - since >= debounceMs) {
            candidateSinceMs = null
            window.clear()
            return true
        }
        return false
    }

    fun reset() {
        window.clear()
        candidateSinceMs = null
    }

    companion object {
        /** Gravity in m/s^2. */
        const val STANDARD_GRAVITY = 9.80665

        /** Tip-over angle from accelerometer axes, in degrees. */
        fun tiltAngleDeg(ax: Double, ay: Double, az: Double): Double =
            Math.toDegrees(atan2(hypot(ax, ay), abs(az)))
    }
}

enum class CrashPhase { IDLE, MONITORING, COUNTDOWN }

data class CrashEvent(
    val timestampMs: Long,
    val peakG: Double,
    val tiltAngleDeg: Double,
    val gyroPeakDps: Double,
    val latitude: Double?,
    val longitude: Double?,
    val speedBeforeKmh: Float,
    val countdownSeconds: Int,
    val cancelled: Boolean,
    val sosSent: Boolean,
    val test: Boolean = false,
)

data class CrashState(
    val phase: CrashPhase = CrashPhase.IDLE,
    val countdownSeconds: Int = 0,
    val message: String? = null,
    val lastEvent: CrashEvent? = null,
    val monitoring: Boolean = false,
)

/**
 * Feature 4: crash detection with a 10 second SOS countdown.
 *
 * Sensors run while riding and for 5 minutes after the bike stops. They stop
 * when the user turns crash detection off or the phone battery drops below
 * 20%. The SOS sequence is: show the countdown overlay; "I'm OK" cancels;
 * when the countdown ends, send an SMS with a map link, or call the contact
 * when the SMS fails.
 */
class CrashDetector(
    private val context: Context,
    private val settings: AppSettings,
    private val bikeSpeedKmh: () -> Float,
    private val log: (LogDirection, String) -> Unit = { direction, message ->
        Logger.log(direction, message)
    },
) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var core = CrashDetectorCore()
    private val sensorThread = HandlerThread("HnessLinkCrash").apply { start() }
    private val sensorHandler = Handler(sensorThread.looper)
    private val sensorManager =
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val hasLinearAccelerometer =
        sensorManager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) != null

    private val _state = MutableStateFlow(CrashState())
    val state: StateFlow<CrashState> = _state.asStateFlow()

    private var sensorsRegistered = false
    @Volatile
    private var countdownJob: Job? = null
    private var riding = false
    private var parkedTimerActive = false
    private var heavyAllowed = true
    private var parkStopRunnable: Runnable? = null

    // Sensor state, written on the sensor thread.
    private var pendingLinearG = 0.0
    private var lastAngleDeg = 0.0
    private var pendingPeakG = 0.0
    private var peakGyroDps = 0.0
    private var gravityX = 0.0
    private var gravityY = 0.0
    private var gravityZ = 0.0
    private var gravitySeeded = false

    // Active countdown data.
    private var activePeakG = 0.0
    private var activeTilt = 0.0
    private var activeGyro = 0.0
    private var activeTest = false

    /** Called when the bike connects: start watching right away. */
    fun setRiding(active: Boolean) {
        riding = active
        parkStopRunnable?.let { mainHandler.removeCallbacks(it) }
        parkStopRunnable = null
        parkedTimerActive = !active
        if (active) {
            log(LogDirection.INFO, "Crash detection: ride started.")
            updateMonitoring()
        } else {
            val runnable = Runnable {
                parkStopRunnable = null
                parkedTimerActive = false
                updateMonitoring()
                log(LogDirection.INFO, "Crash detection: parked for 5 minutes, sensors stop.")
            }
            parkStopRunnable = runnable
            mainHandler.postDelayed(runnable, PARK_TIMEOUT_MS)
            updateMonitoring()
        }
    }

    /** BatteryGuard calls this: below 20% battery pauses crash detection. */
    fun setHeavyTasksAllowed(allowed: Boolean) {
        heavyAllowed = allowed
        updateMonitoring()
        if (!allowed) {
            log(LogDirection.INFO, "Crash detection paused: phone battery below 20%.")
        }
    }

    /** Call after the user changes the crash detection switch. */
    fun refreshSetting() {
        updateMonitoring()
        log(
            LogDirection.INFO,
            if (settings.state.value.crashDetectionEnabled) "Crash detection setting on." else "Crash detection setting off.",
        )
    }

    /** Starts the countdown without a crash (Safety tab test button). */
    fun testSos() {
        if (countdownJob?.isActive == true) {
            log(LogDirection.INFO, "Test SOS ignored: a countdown is already running.")
            return
        }
        startCountdown(peakG = 0.0, tiltDeg = 0.0, gyroDps = 0.0, test = true)
    }

    /** User tapped "I'm OK": cancel the countdown and log a false positive. */
    fun cancelCountdown() {
        val job = countdownJob ?: return
        countdownJob = null
        job.cancel()
        val event = CrashEvent(
            timestampMs = System.currentTimeMillis(),
            peakG = activePeakG,
            tiltAngleDeg = activeTilt,
            gyroPeakDps = activeGyro,
            latitude = null,
            longitude = null,
            speedBeforeKmh = safeSpeed(),
            countdownSeconds = COUNTDOWN_SECONDS,
            cancelled = true,
            sosSent = false,
            test = activeTest,
        )
        log(LogDirection.INFO, "Crash countdown cancelled: marked as false positive.")
        _state.update {
            it.copy(
                phase = CrashPhase.IDLE,
                countdownSeconds = 0,
                message = "Cancelled: false positive.",
                lastEvent = event,
                monitoring = false,
            )
        }
        updateMonitoring()
    }

    private fun monitoringNow(): Boolean =
        settings.state.value.crashDetectionEnabled && heavyAllowed && (riding || parkedTimerActive)

    @Synchronized
    private fun updateMonitoring() {
        if (countdownJob?.isActive == true) return
        val shouldMonitor = monitoringNow()
        if (shouldMonitor && !sensorsRegistered) registerSensors()
        if (!shouldMonitor && sensorsRegistered) unregisterSensors()
        val phase = when {
            shouldMonitor -> CrashPhase.MONITORING
            else -> CrashPhase.IDLE
        }
        _state.update { it.copy(phase = phase, monitoring = shouldMonitor) }
    }

    private fun registerSensors() {
        val sm = sensorManager
        if (sm == null) {
            log(LogDirection.ERROR, "Crash detection unavailable: no sensor service.")
            return
        }
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accel == null) {
            log(LogDirection.ERROR, "Crash detection unavailable: this phone has no accelerometer.")
            return
        }
        val sensitivity = settings.state.value.crashSensitivity
        core = CrashDetectorCore(
            gThreshold = sensitivity.gThreshold,
            angleThresholdDeg = sensitivity.angleThresholdDeg,
        )
        core.reset()
        gravitySeeded = false
        pendingLinearG = 0.0
        pendingPeakG = 0.0
        peakGyroDps = 0.0
        val ok = try {
            val accelOk = sm.registerListener(sensorListener, accel, 5_000, sensorHandler) // 200 Hz
            sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
                ?.let { sm.registerListener(sensorListener, it, 5_000, sensorHandler) }
            sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
                ?.let { sm.registerListener(sensorListener, it, 10_000, sensorHandler) } // 100 Hz
            accelOk
        } catch (e: Exception) {
            log(LogDirection.ERROR, "Crash sensors failed to start: ${e.message}.")
            false
        }
        sensorsRegistered = ok
        if (ok) {
            log(LogDirection.INFO, "Crash detection sensors on (accelerometer 200 Hz, gyroscope 100 Hz).")
        } else {
            log(LogDirection.ERROR, "Crash detection sensors did not start.")
        }
    }

    private fun unregisterSensors() {
        try {
            sensorManager?.unregisterListener(sensorListener)
        } catch (_: Exception) {
            // Listener may already be gone.
        }
        sensorsRegistered = false
        core.reset()
    }

    private val sensorListener = object : SensorEventListener {

        override fun onSensorChanged(event: SensorEvent) {
            when (event.sensor.type) {
                Sensor.TYPE_ACCELEROMETER -> {
                    if (event.values.size < 3) return
                    val ax = event.values[0].toDouble()
                    val ay = event.values[1].toDouble()
                    val az = event.values[2].toDouble()
                    if (!hasLinearAccelerometer) {
                        if (!gravitySeeded) {
                            gravityX = ax
                            gravityY = ay
                            gravityZ = az
                            gravitySeeded = true
                        }
                        val alpha = 0.8
                        gravityX = alpha * gravityX + (1 - alpha) * ax
                        gravityY = alpha * gravityY + (1 - alpha) * ay
                        gravityZ = alpha * gravityZ + (1 - alpha) * az
                        val lx = ax - gravityX
                        val ly = ay - gravityY
                        val lz = az - gravityZ
                        pendingLinearG = sqrt(lx * lx + ly * ly + lz * lz) / CrashDetectorCore.STANDARD_GRAVITY
                    }
                    lastAngleDeg = CrashDetectorCore.tiltAngleDeg(ax, ay, az)
                    evaluateSample()
                }

                Sensor.TYPE_LINEAR_ACCELERATION -> {
                    if (event.values.size < 3) return
                    val x = event.values[0].toDouble()
                    val y = event.values[1].toDouble()
                    val z = event.values[2].toDouble()
                    pendingLinearG = sqrt(x * x + y * y + z * z) / CrashDetectorCore.STANDARD_GRAVITY
                }

                Sensor.TYPE_GYROSCOPE -> {
                    if (event.values.size < 3) return
                    val x = event.values[0].toDouble()
                    val y = event.values[1].toDouble()
                    val z = event.values[2].toDouble()
                    val dps = Math.toDegrees(sqrt(x * x + y * y + z * z))
                    if (dps > peakGyroDps) peakGyroDps = dps
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private fun evaluateSample() {
        if (countdownJob?.isActive == true) return
        val now = SystemClock.elapsedRealtime()
        val linearG = pendingLinearG
        if (linearG > pendingPeakG) pendingPeakG = linearG
        if (core.onSample(now, linearG, lastAngleDeg)) {
            val peak = pendingPeakG
            val tilt = lastAngleDeg
            val gyro = peakGyroDps
            pendingPeakG = 0.0
            peakGyroDps = 0.0
            startCountdown(peakG = peak, tiltDeg = tilt, gyroDps = gyro, test = false)
        }
    }

    private fun startCountdown(peakG: Double, tiltDeg: Double, gyroDps: Double, test: Boolean) {
        countdownJob?.cancel()
        activePeakG = peakG
        activeTilt = tiltDeg
        activeGyro = gyroDps
        activeTest = test
        val contact = settings.state.value.emergencyContact
        log(
            if (test) LogDirection.INFO else LogDirection.ERROR,
            "Crash ${if (test) "test " else ""}triggered: peak " +
                "${String.format(Locale.US, "%.1f", peakG)} g, tilt " +
                "${String.format(Locale.US, "%.0f", tiltDeg)} deg, gyro " +
                "${String.format(Locale.US, "%.0f", gyroDps)} deg/s. " +
                "$COUNTDOWN_SECONDS s countdown started.",
        )
        countdownJob = scope.launch {
            for (remaining in COUNTDOWN_SECONDS downTo 1) {
                _state.update {
                    it.copy(
                        phase = CrashPhase.COUNTDOWN,
                        countdownSeconds = remaining,
                        message = if (test) "Test SOS countdown" else "Possible crash detected",
                        monitoring = false,
                    )
                }
                delay(1_000L)
            }
            sendSosAfterCountdown()
        }
    }

    private suspend fun sendSosAfterCountdown() {
        val contact = settings.state.value.emergencyContact
        val speed = safeSpeed()
        val result = withContext(Dispatchers.IO) {
            SosSender.sendCrashSos(context, contact, log)
        }
        val event = CrashEvent(
            timestampMs = System.currentTimeMillis(),
            peakG = activePeakG,
            tiltAngleDeg = activeTilt,
            gyroPeakDps = activeGyro,
            latitude = result.latitude,
            longitude = result.longitude,
            speedBeforeKmh = speed,
            countdownSeconds = COUNTDOWN_SECONDS,
            cancelled = false,
            sosSent = result.smsSent || result.callPlaced,
            test = activeTest,
        )
        val level = if (event.sosSent) LogDirection.INFO else LogDirection.ERROR
        log(
            level,
            "Crash event: test=$activeTest, sms=${result.smsSent}, call=${result.callPlaced}, " +
                "location=${result.latitude ?: "?"},${result.longitude ?: "?"}, " +
                "speed before=${String.format(Locale.US, "%.0f", speed)} km/h, " +
                "peak=${String.format(Locale.US, "%.1f", activePeakG)} g, time=${event.timestampMs}. " +
                result.message,
        )
        countdownJob = null
        _state.update {
            it.copy(
                phase = CrashPhase.IDLE,
                countdownSeconds = 0,
                message = result.message,
                lastEvent = event,
                monitoring = false,
            )
        }
        updateMonitoring()
    }

    private fun safeSpeed(): Float = try {
        bikeSpeedKmh().coerceAtLeast(0f)
    } catch (_: Exception) {
        0f
    }

    companion object {
        const val COUNTDOWN_SECONDS = 10
        const val PARK_TIMEOUT_MS = 5 * 60 * 1000L
    }
}
