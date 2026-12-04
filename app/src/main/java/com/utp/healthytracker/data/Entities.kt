package com.utp.healthytracker.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// Tabla para guardar los datos basicos del usuario
@Entity(tableName = "usuarios")
data class Usuario(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val nombre: String,
    val metaPasos: Int = 5000
)

// Tabla para los habitos (agua, ejercicio, descanso, alimentacion)
@Entity(tableName = "habitos")
data class Habito(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val nombre: String,
    val categoria: String,
    val completado: Boolean = false
)

// Tabla para el registro de cada dia
@Entity(
    tableName = "registros_diarios",
    indices = [Index(value = ["fecha"], unique = true)]
)
data class RegistroDiario(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val fecha: String,
    val pasos: Int,
    val habitosCumplidos: Int,
    @ColumnInfo(defaultValue = "0") val agua: Boolean = false,
    @ColumnInfo(defaultValue = "0") val ejercicio: Boolean = false,
    @ColumnInfo(defaultValue = "0") val descanso: Boolean = false,
    @ColumnInfo(defaultValue = "0") val alimentacion: Boolean = false
)
