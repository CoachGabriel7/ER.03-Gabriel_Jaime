package com.utp.healthytracker.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.sqrt

// Clase sencilla para contar pasos usando el acelerometro
class SensorPasos(
    context: Context,
    usarDetectorNativo: Boolean,
    private val alDetectarPaso: () -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    // Uso el detector nativo cuando hay permiso; si no, cuento con el acelerometro.
    private val detectorPasos: Sensor? = if (usarDetectorNativo) {
        sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
    } else {
        null
    }
    private val acelerometro: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var ultimoTiempo = 0L
    private var gravedad = SensorManager.GRAVITY_EARTH
    private var movimientoAnterior = 0f
    private var sensorActivo: Sensor? = null

    fun iniciar(): Boolean {
        val detector = detectorPasos
        if (detector != null &&
            sensorManager.registerListener(this, detector, SensorManager.SENSOR_DELAY_UI)
        ) {
            sensorActivo = detector
            return true
        }

        val sensor = acelerometro ?: return false
        sensorActivo = sensor
        return sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun detener() {
        sensorManager.unregisterListener(this)
        sensorActivo = null
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return
        if (event.sensor.type == Sensor.TYPE_STEP_DETECTOR) {
            val pasosDetectados = event.values.firstOrNull()?.toInt()?.coerceAtLeast(1) ?: 1
            repeat(pasosDetectados) { alDetectarPaso() }
            return
        }

        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER || sensorActivo?.type != Sensor.TYPE_ACCELEROMETER) {
            return
        }

        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]

        val magnitud = sqrt(x * x + y * y + z * z)
        val ahora = System.currentTimeMillis()
        gravedad = gravedad * 0.8f + magnitud * 0.2f
        // Separo la gravedad para contar los cambios del movimiento.
        val movimiento = abs(magnitud - gravedad)

        if (movimiento > 1.8f && movimientoAnterior <= 1.8f && ahora - ultimoTiempo > 300) {
            ultimoTiempo = ahora
            alDetectarPaso()
        }
        movimientoAnterior = movimiento
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No se ocupa por ahora
    }

    companion object {
        fun hayDetectorPasos(context: Context): Boolean {
            val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
            return manager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) != null
        }
    }
}
