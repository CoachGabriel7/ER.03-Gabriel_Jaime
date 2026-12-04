package com.utp.healthytracker.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.sqrt

// Clase sencilla para contar pasos usando el acelerometro
class SensorPasos(context: Context, private val alDetectarPaso: () -> Unit) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val acelerometro: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var ultimoTiempo = 0L
    private var gravedad = SensorManager.GRAVITY_EARTH
    private var movimientoAnterior = 0f

    fun iniciar(): Boolean {
        val sensor = acelerometro ?: return false
        return sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun detener() {
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return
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
}
