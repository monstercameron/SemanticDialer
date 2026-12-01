package dev.smartdialer.platform.telecom.gestures

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import dev.smartdialer.platform.telecom.Cancellable
import java.time.Duration

/** Twenty readings a second are plenty to see a phone turn. */
private const val MOTION_PERIOD_MICROS = 50_000

/** Sensors that measure a distance call anything nearer than this close, in centimeters. */
private const val NEAR_CENTIMETERS = 5f

/** The phone's accelerometer and proximity sensor. */
internal class AndroidGestureSensors(context: Context) : GestureSensors {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val main = Handler(Looper.getMainLooper())

    override fun motion(listener: (Motion) -> Unit): Cancellable? =
        listen(Sensor.TYPE_ACCELEROMETER, MOTION_PERIOD_MICROS) { event ->
            val (x, y, z) = event.values
            listener(Motion(x, y, z, Duration.ofNanos(event.timestamp)))
        }

    override fun proximity(listener: (covered: Boolean) -> Unit): Cancellable? =
        listen(Sensor.TYPE_PROXIMITY, SensorManager.SENSOR_DELAY_NORMAL) { event ->
            listener(isNear(event.values[0], event.sensor.maximumRange))
        }

    private fun listen(type: Int, period: Int, heard: (SensorEvent) -> Unit): Cancellable? {
        val sensors = manager ?: return null
        val sensor = sensors.getDefaultSensor(type) ?: return null
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) = heard(event)

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        if (!sensors.registerListener(listener, sensor, period, main)) return null
        return Cancellable { sensors.unregisterListener(listener) }
    }
}

/** Many proximity sensors only say near, 0, or far, their whole range. */
internal fun isNear(distance: Float, range: Float): Boolean = distance < minOf(range, NEAR_CENTIMETERS)

/** A partial wake lock with a time limit. */
internal class AndroidWakeHold(context: Context) : WakeHold {
    private val lock: PowerManager.WakeLock? = context.getSystemService(PowerManager::class.java)
        ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SmartDialer:gestures")
        ?.apply { setReferenceCounted(false) }

    override fun acquire(atMost: Duration) {
        lock?.acquire(atMost.toMillis())
    }

    override fun release() {
        if (lock?.isHeld == true) lock.release()
    }
}
