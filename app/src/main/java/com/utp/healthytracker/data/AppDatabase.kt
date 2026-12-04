package com.utp.healthytracker.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [Usuario::class, Habito::class, RegistroDiario::class], version = 2)
abstract class AppDatabase : RoomDatabase() {
    abstract fun habitoDao(): HabitoDao
    abstract fun registroDao(): RegistroDao
    abstract fun usuarioDao(): UsuarioDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        // Para tener una sola instancia de la bd en toda la app
        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "healthy_tracker_db"
                ).addMigrations(MIGRATION_1_2)
                    .build()
                INSTANCE = instance
                instance
            }
        }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // Agrego los habitos al registro sin borrar los datos existentes.
                database.execSQL(
                    "ALTER TABLE registros_diarios ADD COLUMN agua INTEGER NOT NULL DEFAULT 0"
                )
                database.execSQL(
                    "ALTER TABLE registros_diarios ADD COLUMN ejercicio INTEGER NOT NULL DEFAULT 0"
                )
                database.execSQL(
                    "ALTER TABLE registros_diarios ADD COLUMN descanso INTEGER NOT NULL DEFAULT 0"
                )
                database.execSQL(
                    "ALTER TABLE registros_diarios ADD COLUMN alimentacion INTEGER NOT NULL DEFAULT 0"
                )
            }
        }
    }
}
