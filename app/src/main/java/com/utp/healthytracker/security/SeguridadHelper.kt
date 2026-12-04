package com.utp.healthytracker.security

import android.content.Context
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.SecureRandom

// Para guardar datos del usuario cifrados en el telefono
class SeguridadHelper(context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs = EncryptedSharedPreferences.create(
        context,
        "datos_seguros",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun guardarNombreUsuario(nombre: String) {
        prefs.edit().putString("usuario_nombre", nombre).apply()
    }

    fun obtenerNombreUsuario(): String {
        return prefs.getString("usuario_nombre", "") ?: ""
    }

    // Mantengo la clave cifrada para poder abrir la base en los siguientes inicios.
    fun obtenerClaveBaseDatos(): ByteArray {
        val claveGuardada = prefs.getString("clave_base_datos", null)
        if (claveGuardada != null) {
            return claveGuardada.toByteArray(Charsets.UTF_8)
        }

        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        val clave = Base64.encodeToString(bytes, Base64.NO_WRAP)
        check(prefs.edit().putString("clave_base_datos", clave).commit()) {
            "No se pudo guardar la clave de la base de datos"
        }
        return clave.toByteArray(Charsets.UTF_8)
    }
}
