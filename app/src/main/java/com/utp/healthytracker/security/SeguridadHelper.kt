package com.utp.healthytracker.security

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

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
}
