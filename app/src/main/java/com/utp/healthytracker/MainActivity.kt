package com.utp.healthytracker

import android.Manifest
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteException
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var tvPasos: TextView
    private lateinit var tvEstadoRegistro: TextView
    private lateinit var ivMotivacion: ImageView
    private lateinit var cbAgua: CheckBox
    private lateinit var cbEjercicio: CheckBox
    private lateinit var cbDescanso: CheckBox
    private lateinit var cbAlimentacion: CheckBox
    private lateinit var btnGuardar: Button
    private lateinit var sensorPasos: SensorPasos
    private lateinit var db: AppDatabase
    private lateinit var seguridad: SeguridadHelper

    private var contadorPasos = 0
    private var registroCargado = false
    private var cargandoRegistro = false
    private var sensorActivo = false
    private var usaDetectorPasos = false
    private var fechaRegistro: String? = null
    private var guardadoAutomatico: Job? = null
    private var toneGenerator: ToneGenerator? = null
    private val guardadoMutex = Mutex()
    private val handlerDia = Handler(Looper.getMainLooper())

    private val revisarCambioDia = object : Runnable {
        override fun run() {
            if (registroCargado && fechaRegistro != obtenerFechaHoy()) {
                cargarRegistro(obtenerFechaHoy())
            }
            handlerDia.postDelayed(this, INTERVALO_REVISION_DIA)
        }
    }

    private val solicitudPermisoNotificaciones = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { concedido ->
        if (concedido) {
            programarRecordatorios()
        } else {
            cancelarRecordatorios()
            Toast.makeText(
                this,
                "Los recordatorios necesitan permiso de notificaciones",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val solicitudPermisoActividad = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { concedido ->
        actualizarSensorPasos(concedido)
        if (!concedido) {
            Toast.makeText(
                this,
                "Se usara el acelerometro para contar pasos",
                Toast.LENGTH_LONG
            ).show()
        }
        solicitarPermisoNotificaciones()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvPasos = findViewById(R.id.tvPasos)
        tvEstadoRegistro = findViewById(R.id.tvEstadoRegistro)
        ivMotivacion = findViewById(R.id.ivMotivacion)
        cbAgua = findViewById(R.id.cbAgua)
        cbEjercicio = findViewById(R.id.cbEjercicio)
        cbDescanso = findViewById(R.id.cbDescanso)
        cbAlimentacion = findViewById(R.id.cbAlimentacion)
        btnGuardar = findViewById(R.id.btnGuardar)
        val tvSaludo = findViewById<TextView>(R.id.tvSaludo)
        val etNombre = findViewById<EditText>(R.id.etNombre)
        val btnGuardarNombre = findViewById<Button>(R.id.btnGuardarNombre)

        seguridad = SeguridadHelper(this)
        db = AppDatabase.getDatabase(this)

        val nombreGuardado = seguridad.obtenerNombreUsuario()
        etNombre.setText(nombreGuardado)
        tvSaludo.text = if (nombreGuardado.isBlank()) {
            "Hola, bienvenido"
        } else {
            "Hola, $nombreGuardado"
        }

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

        Glide.with(this)
            .load(android.R.drawable.btn_star_big_on)
            .into(ivMotivacion)

        actualizarSensorPasos(permitirDetector = false)

        val listenerHabitos = CompoundButton.OnCheckedChangeListener { button, isChecked ->
            if (!registroCargado || cargandoRegistro) return@OnCheckedChangeListener
            if (fechaRegistro != obtenerFechaHoy()) {
                cargarRegistro(
                    obtenerFechaHoy(),
                    guardarRegistroAnterior = false,
                    cambioPendiente = button to isChecked
                )
                return@OnCheckedChangeListener
            }
            if (isChecked) reproducirSonidoMotivacion()
            guardarAutomaticamente()
        }
        cbAgua.setOnCheckedChangeListener(listenerHabitos)
        cbEjercicio.setOnCheckedChangeListener(listenerHabitos)
        cbDescanso.setOnCheckedChangeListener(listenerHabitos)
        cbAlimentacion.setOnCheckedChangeListener(listenerHabitos)

        btnGuardar.setOnClickListener { guardarRegistroManual() }

        // Cargo el registro del dia antes de iniciar el conteo.
        cargarRegistro(obtenerFechaHoy())
        solicitarPermisosIniciales()
    }

    override fun onResume() {
        super.onResume()
        val permisoActividadConcedido =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.ACTIVITY_RECOGNITION
                ) == PackageManager.PERMISSION_GRANTED
        actualizarSensorPasos(permisoActividadConcedido)
        sincronizarRecordatorios()
        when {
            !registroCargado && !cargandoRegistro -> cargarRegistro(obtenerFechaHoy())
            registroCargado && fechaRegistro != obtenerFechaHoy() ->
                cargarRegistro(obtenerFechaHoy())
            else -> iniciarSensor()
        }
        handlerDia.removeCallbacks(revisarCambioDia)
        handlerDia.postDelayed(revisarCambioDia, INTERVALO_REVISION_DIA)
    }

    override fun onPause() {
        super.onPause()
        handlerDia.removeCallbacks(revisarCambioDia)
        guardarAlPausar()
        detenerSensor()
    }

    override fun onDestroy() {
        toneGenerator?.release()
        super.onDestroy()
    }

    private fun cargarRegistro(
        fecha: String,
        guardarRegistroAnterior: Boolean = true,
        cambioPendiente: Pair<CompoundButton, Boolean>? = null
    ) {
        if (cargandoRegistro || (registroCargado && fechaRegistro == fecha)) return

        val registroAnterior = if (guardarRegistroAnterior && registroCargado) {
            fechaRegistro?.let { crearRegistro(it) }
        } else {
            null
        }

        guardadoAutomatico?.cancel()
        registroCargado = false
        cargandoRegistro = true
        btnGuardar.isEnabled = false
        tvEstadoRegistro.text = "Cargando registro..."
        detenerSensor()

        lifecycleScope.launch {
            try {
                registroAnterior?.let { guardarEnBaseDeDatos(it) }
                val registro = db.registroDao().obtenerPorFecha(fecha)
                contadorPasos = registro?.pasos ?: 0
                cbAgua.isChecked = registro?.agua ?: false
                cbEjercicio.isChecked = registro?.ejercicio ?: false
                cbDescanso.isChecked = registro?.descanso ?: false
                cbAlimentacion.isChecked = registro?.alimentacion ?: false
                cambioPendiente?.let { (habito, cumplido) ->
                    habito.isChecked = cumplido
                    if (cumplido) reproducirSonidoMotivacion()
                }
                fechaRegistro = fecha
                registroCargado = true
                tvEstadoRegistro.text = "Los cambios se guardan automáticamente"
            } catch (error: SQLiteException) {
                mostrarErrorRegistro("No se pudo cargar el registro de hoy", error)
            } finally {
                cargandoRegistro = false
                btnGuardar.isEnabled = registroCargado
                if (registroCargado) {
                    actualizarTextoPasos()
                    iniciarSensor()
                    if (cambioPendiente != null) guardarAutomaticamente()
                }
            }
        }
    }

    private fun registrarPaso() {
        if (!registroCargado || cargandoRegistro) return
        if (fechaRegistro != obtenerFechaHoy()) {
            cargarRegistro(obtenerFechaHoy())
            return
        }

        contadorPasos++
        actualizarTextoPasos()
        guardarAutomaticamente()
    }

    private fun guardarAutomaticamente() {
        if (!registroCargado || cargandoRegistro) return
        if (fechaRegistro != obtenerFechaHoy()) {
            cargarRegistro(obtenerFechaHoy())
            return
        }

        val registro = crearRegistro(fechaRegistro ?: return)
        guardadoAutomatico?.cancel()
        tvEstadoRegistro.text = "Guardando..."
        guardadoAutomatico = lifecycleScope.launch {
            // Agrupo cambios seguidos del sensor para no escribir en Room en cada lectura.
            delay(700)
            try {
                guardarEnBaseDeDatos(registro)
                tvEstadoRegistro.text = "Cambios guardados"
            } catch (error: SQLiteException) {
                mostrarErrorRegistro("No se pudo guardar el registro", error)
            }
        }
    }

    private fun guardarRegistroManual() {
        val fecha = obtenerFechaHoy()
        if (!registroCargado || fechaRegistro != fecha) {
            cargarRegistro(fecha)
            return
        }

        val registro = crearRegistro(fecha)
        guardadoAutomatico?.cancel()
        btnGuardar.isEnabled = false
        lifecycleScope.launch {
            try {
                guardarEnBaseDeDatos(registro)
                tvEstadoRegistro.text = "Registro de hoy guardado"
                Toast.makeText(
                    this@MainActivity,
                    "Registro guardado (${registro.habitosCumplidos} habitos)",
                    Toast.LENGTH_SHORT
                ).show()
            } catch (error: SQLiteException) {
                mostrarErrorRegistro("No se pudo guardar el registro", error)
            } finally {
                btnGuardar.isEnabled = registroCargado
            }
        }
    }

    private fun guardarAlPausar() {
        if (!registroCargado) return

        val registro = crearRegistro(fechaRegistro ?: return)
        guardadoAutomatico?.cancel()
        lifecycleScope.launch {
            try {
                guardarEnBaseDeDatos(registro)
            } catch (error: SQLiteException) {
                mostrarErrorRegistro("No se pudo guardar el registro", error)
            }
        }
    }

    private suspend fun guardarEnBaseDeDatos(registro: RegistroDiario) {
        guardadoMutex.withLock {
            db.registroDao().guardar(registro)
        }
    }

    private fun crearRegistro(fecha: String): RegistroDiario {
        val habitosCumplidos = listOf(cbAgua, cbEjercicio, cbDescanso, cbAlimentacion)
            .count { it.isChecked }
        return RegistroDiario(
            fecha = fecha,
            pasos = contadorPasos,
            habitosCumplidos = habitosCumplidos,
            agua = cbAgua.isChecked,
            ejercicio = cbEjercicio.isChecked,
            descanso = cbDescanso.isChecked,
            alimentacion = cbAlimentacion.isChecked
        )
    }

    private fun mostrarErrorRegistro(mensaje: String, error: SQLiteException) {
        Log.e(TAG, mensaje, error)
        tvEstadoRegistro.text = mensaje
        Toast.makeText(this, mensaje, Toast.LENGTH_LONG).show()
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

    private fun detenerSensor() {
        if (::sensorPasos.isInitialized) {
            sensorPasos.detener()
            sensorActivo = false
        }
    }

    private fun actualizarSensorPasos(permitirDetector: Boolean) {
        val detectorDisponible = permitirDetector && SensorPasos.hayDetectorPasos(this)
        if (::sensorPasos.isInitialized && usaDetectorPasos == detectorDisponible) return

        detenerSensor()
        usaDetectorPasos = detectorDisponible
        sensorPasos = SensorPasos(this, usaDetectorPasos) {
            runOnUiThread { registrarPaso() }
        }
        iniciarSensor()
    }

    private fun solicitarPermisosIniciales() {
        val necesitaPermisoActividad =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                SensorPasos.hayDetectorPasos(this) &&
                ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.ACTIVITY_RECOGNITION
                ) != PackageManager.PERMISSION_GRANTED

        if (necesitaPermisoActividad) {
            solicitudPermisoActividad.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        } else {
            actualizarSensorPasos(permitirDetector = true)
            solicitarPermisoNotificaciones()
        }
    }

    private fun solicitarPermisoNotificaciones() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            cancelarRecordatorios()
            solicitudPermisoNotificaciones.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            programarRecordatorios()
        }
    }

    private fun sincronizarRecordatorios() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            programarRecordatorios()
        } else {
            cancelarRecordatorios()
        }
    }

    private fun programarRecordatorios() {
        val work = PeriodicWorkRequestBuilder<RecordatorioWorker>(4, TimeUnit.HOURS).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            work
        )
    }

    private fun cancelarRecordatorios() {
        WorkManager.getInstance(this).cancelUniqueWork(WORK_NAME)
    }

    private fun obtenerFechaHoy(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }

    companion object {
        private const val TAG = "MainActivity"
        private const val WORK_NAME = "recordatorio_habitos"
        private const val INTERVALO_REVISION_DIA = 30_000L
    }
}
