package com.utp.healthytracker

import android.Manifest
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteException
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.CheckBox
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.bumptech.glide.Glide
import com.utp.healthytracker.data.AppDatabase
import com.utp.healthytracker.data.RegistroDiario
import com.utp.healthytracker.security.SeguridadHelper
import com.utp.healthytracker.sensor.SensorPasos
import com.utp.healthytracker.worker.RecordatorioWorker
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var tvPasos: TextView
    private lateinit var ivMotivacion: ImageView
    private lateinit var sensorPasos: SensorPasos
    private lateinit var db: AppDatabase
    private lateinit var seguridad: SeguridadHelper

    private var contadorPasos = 0
    private var registroCargado = false
    private var sensorActivo = false
    private var cargandoRegistro = true
    private var toneGenerator: ToneGenerator? = null

    private val solicitudPermisoNotificaciones = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { concedido ->
        if (!concedido) {
            Toast.makeText(this, "Los recordatorios necesitan permiso de notificaciones", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvPasos = findViewById(R.id.tvPasos)
        ivMotivacion = findViewById(R.id.ivMotivacion)
        val tvSaludo = findViewById<TextView>(R.id.tvSaludo)
        val etNombre = findViewById<EditText>(R.id.etNombre)
        val btnGuardarNombre = findViewById<Button>(R.id.btnGuardarNombre)
        val cbAgua = findViewById<CheckBox>(R.id.cbAgua)
        val cbEjercicio = findViewById<CheckBox>(R.id.cbEjercicio)
        val cbDescanso = findViewById<CheckBox>(R.id.cbDescanso)
        val cbAlimentacion = findViewById<CheckBox>(R.id.cbAlimentacion)
        val btnPruebaPasos = findViewById<Button>(R.id.btnPruebaPasos)
        val btnGuardar = findViewById<Button>(R.id.btnGuardar)

        db = AppDatabase.getDatabase(this)
        seguridad = SeguridadHelper(this)
        val nombreGuardado = seguridad.obtenerNombreUsuario()
        etNombre.setText(nombreGuardado)
        tvSaludo.text = if (nombreGuardado.isBlank()) "Hola, bienvenido" else "Hola, $nombreGuardado"

        btnGuardarNombre.setOnClickListener {
            val nombre = etNombre.text.toString().trim()
            if (nombre.isBlank()) {
                Toast.makeText(this, "Escribe tu nombre", Toast.LENGTH_SHORT).show()
            } else {
                seguridad.guardarNombreUsuario(nombre)
                tvSaludo.text = "Hola, $nombre"
                Toast.makeText(this, "Nombre guardado", Toast.LENGTH_SHORT).show()
            }
        }

        // Cargo un icono con Glide para la motivacion
        Glide.with(this)
            .load(android.R.drawable.btn_star_big_on)
            .into(ivMotivacion)

        pedirPermisoNotificaciones()
        programarRecordatorios()

        sensorPasos = SensorPasos(this) {
            contadorPasos++
            runOnUiThread {
                actualizarTextoPasos()
            }
        }

        val listenerCheck = CompoundButton.OnCheckedChangeListener { _, isChecked ->
            if (isChecked && !cargandoRegistro) {
                reproducirSonidoMotivacion()
            }
        }
        cbAgua.setOnCheckedChangeListener(listenerCheck)
        cbEjercicio.setOnCheckedChangeListener(listenerCheck)
        cbDescanso.setOnCheckedChangeListener(listenerCheck)
        cbAlimentacion.setOnCheckedChangeListener(listenerCheck)

        // Cargo los habitos y pasos guardados para hoy.
        btnGuardar.isEnabled = false
        lifecycleScope.launch {
            try {
                val registro = db.registroDao().obtenerPorFecha(obtenerFechaHoy())
                if (registro != null) {
                    contadorPasos = registro.pasos
                    cbAgua.isChecked = registro.agua
                    cbEjercicio.isChecked = registro.ejercicio
                    cbDescanso.isChecked = registro.descanso
                    cbAlimentacion.isChecked = registro.alimentacion
                }
            } catch (error: SQLiteException) {
                Log.e(TAG, "No se pudo cargar el registro diario", error)
                Toast.makeText(this@MainActivity, "No se pudo cargar el registro de hoy", Toast.LENGTH_LONG).show()
            } finally {
                cargandoRegistro = false
                registroCargado = true
                btnGuardar.isEnabled = true
                actualizarTextoPasos()
                iniciarSensor()
            }
        }

        btnGuardar.setOnClickListener {
            if (!registroCargado) return@setOnClickListener

            val fechaHoy = obtenerFechaHoy()
            val cumplidos = listOf(cbAgua, cbEjercicio, cbDescanso, cbAlimentacion)
                .count { it.isChecked }
            btnGuardar.isEnabled = false
            lifecycleScope.launch {
                try {
                    val existente = db.registroDao().obtenerPorFecha(fechaHoy)
                    val registro = RegistroDiario(
                        id = existente?.id ?: 0,
                        fecha = fechaHoy,
                        pasos = contadorPasos,
                        habitosCumplidos = cumplidos,
                        agua = cbAgua.isChecked,
                        ejercicio = cbEjercicio.isChecked,
                        descanso = cbDescanso.isChecked,
                        alimentacion = cbAlimentacion.isChecked
                    )

                    // Actualizo el registro de hoy o creo uno nuevo.
                    if (existente == null) {
                        db.registroDao().insertar(registro)
                    } else {
                        db.registroDao().actualizar(registro)
                    }
                    Toast.makeText(this@MainActivity, "Registro guardado ($cumplidos habitos)", Toast.LENGTH_SHORT).show()
                } catch (error: SQLiteException) {
                    Log.e(TAG, "No se pudo guardar el registro diario", error)
                    Toast.makeText(this@MainActivity, "No se pudo guardar el registro", Toast.LENGTH_LONG).show()
                } finally {
                    btnGuardar.isEnabled = true
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        iniciarSensor()
    }

    override fun onPause() {
        super.onPause()
        if (::sensorPasos.isInitialized) {
            sensorPasos.detener()
            sensorActivo = false
        }
    }

    override fun onDestroy() {
        toneGenerator?.release()
        super.onDestroy()
    }

    private fun reproducirSonidoMotivacion() {
        val tone = toneGenerator ?: ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
            .also { toneGenerator = it }
        tone.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
    }

    private fun actualizarTextoPasos() {
        tvPasos.text = "Pasos hoy: $contadorPasos"
    }

    private fun iniciarSensor() {
        if (!registroCargado || sensorActivo) return
        sensorActivo = sensorPasos.iniciar()
        if (!sensorActivo) {
            tvPasos.text = "Sensor de movimiento no disponible"
        }
    }

    private fun programarRecordatorios() {
        val work = PeriodicWorkRequestBuilder<RecordatorioWorker>(4, TimeUnit.HOURS).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "recordatorio_habitos",
            ExistingPeriodicWorkPolicy.KEEP,
            work
        )
    }

    private fun pedirPermisoNotificaciones() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            solicitudPermisoNotificaciones.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun obtenerFechaHoy(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }

    companion object {
        private const val TAG = "MainActivity"
    }
}
