package com.utp.healthytracker.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface HabitoDao {
    @Query("SELECT * FROM habitos")
    suspend fun obtenerTodos(): List<Habito>

    @Insert
    suspend fun insertar(habito: Habito)

    @Update
    suspend fun actualizar(habito: Habito)

    @Query("SELECT COUNT(*) FROM habitos WHERE completado = 1")
    suspend fun contarCompletados(): Int
}

@Dao
interface RegistroDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun guardar(registro: RegistroDiario)

    @Query("SELECT * FROM registros_diarios WHERE fecha = :fecha ORDER BY id DESC LIMIT 1")
    suspend fun obtenerPorFecha(fecha: String): RegistroDiario?

    @Query("SELECT * FROM registros_diarios ORDER BY id DESC")
    suspend fun obtenerRegistros(): List<RegistroDiario>
}

@Dao
interface UsuarioDao {
    @Insert
    suspend fun insertar(usuario: Usuario)

    @Query("SELECT * FROM usuarios LIMIT 1")
    suspend fun obtenerUsuario(): Usuario?
}
