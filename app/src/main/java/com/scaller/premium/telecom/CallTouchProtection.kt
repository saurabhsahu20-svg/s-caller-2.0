package com.scaller.premium.telecom

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CallTouchProtectionState(val nearEar: Boolean = false, val nearEpoch: Long = 0)

/** Process-local only: no permission, preferences, contact data or background sensor polling. */
object CallTouchProtection {
    private val mutable = MutableStateFlow(CallTouchProtectionState())
    val state = mutable.asStateFlow()

    internal fun update(near: Boolean) {
        val previous = mutable.value
        if (previous.nearEar != near) mutable.value = CallTouchProtectionState(near,
            previous.nearEpoch + if (near) 1 else 0)
    }
}

/** A second, immediate touch guard complements the platform screen-off proximity wake lock. */
internal class NearEarSensor(context: Context) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor = manager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private var listening = false

    fun setEnabled(enabled: Boolean) {
        if (enabled == listening) return
        if (!enabled) {
            manager?.unregisterListener(this)
            listening = false
            CallTouchProtection.update(false)
        } else if (sensor != null && manager != null) {
            listening = try { manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL,
                Handler(Looper.getMainLooper())) } catch (_: RuntimeException) { false }
            if (!listening) CallTouchProtection.update(false)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!listening || event.sensor.type != Sensor.TYPE_PROXIMITY) return
        val distance = event.values.firstOrNull() ?: return
        val maximum = event.sensor.maximumRange
        if (!distance.isFinite() || distance < 0f || !maximum.isFinite() || maximum <= 0f) return
        CallTouchProtection.update(distance < minOf(maximum, 5f))
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    fun close() {
        manager?.unregisterListener(this)
        listening = false
        CallTouchProtection.update(false)
    }
}

/** Distinguishes an already-visible in-call window from a suppressed incoming presentation. */
object CallScreenPresence {
    private val visible = mutableSetOf<Any>()
    @Synchronized fun setVisible(token: Any, shown: Boolean) {
        if (shown) visible.add(token) else visible.remove(token)
    }
    @Synchronized fun isVisible(): Boolean = visible.isNotEmpty()
}
