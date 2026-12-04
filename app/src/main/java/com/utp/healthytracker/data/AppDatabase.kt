package com.utp.healthytracker.data

import android.content.Context
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import com.utp.healthytracker.security.SeguridadHelper

@Database(entities = [Usuario::class, Habito::class, RegistroDiario::class], version = 3)
abstract class AppDatabase : RoomDatabase() {
    abstract fun habitoDao(): HabitoDao
    abstract fun registroDao(): RegistroDao
    abstract fun usuarioDao(): UsuarioDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                System.loadLibrary("sqlcipher")
                val appContext = context.applicationContext
                val clave = SeguridadHelper(appContext).obtenerClaveBaseDatos()
                val factory = SupportOpenHelperFactory(clave)
                val instance = Room.databaseBuilder(
                    appContext,
                    AppDatabase::class.java,
                    DATABASE_NAME
                ).openHelperFactory(factory)
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .addCallback(legacyDatabaseCallback(appContext))
                    .build()
                INSTANCE = instance
                instance
            }
        }

        private fun legacyDatabaseCallback(context: Context) = object : Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                // La base sin cifrar se importa una sola vez cuando Room abre la nueva.
                importarRegistrosAnteriores(context, db)
            }
        }

        private fun importarRegistrosAnteriores(
            context: Context,
            database: SupportSQLiteDatabase
        ) {
            val archivoAnterior = context.getDatabasePath(LEGACY_DATABASE_NAME)
            if (!archivoAnterior.exists()) return

            val anterior = SQLiteDatabase.openDatabase(
                archivoAnterior.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY
            )
            try {
                val columnas = mutableSetOf<String>()
                anterior.rawQuery("PRAGMA table_info(registros_diarios)", null).use { cursor ->
                    val nombreColumna = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) {
                        columnas.add(cursor.getString(nombreColumna))
                    }
                }

                if (columnas.isNotEmpty()) {
                    val requeridas = listOf("fecha", "pasos")
                    check(columnas.containsAll(requeridas)) {
                        "La base anterior no contiene las columnas necesarias"
                    }
                    anterior.rawQuery(
                        "SELECT * FROM registros_diarios ORDER BY id DESC",
                        null
                    ).use { cursor ->
                        val fechaIndex = cursor.getColumnIndexOrThrow("fecha")
                        val pasosIndex = cursor.getColumnIndexOrThrow("pasos")
                        val cumplidosIndex = cursor.getColumnIndex("habitosCumplidos")
                        val aguaIndex = cursor.getColumnIndex("agua")
                        val ejercicioIndex = cursor.getColumnIndex("ejercicio")
                        val descansoIndex = cursor.getColumnIndex("descanso")
                        val alimentacionIndex = cursor.getColumnIndex("alimentacion")

                        while (cursor.moveToNext()) {
                            val fecha = cursor.getString(fechaIndex) ?: continue
                            val valores = ContentValues().apply {
                                put("fecha", fecha)
                                put("pasos", cursor.getInt(pasosIndex))
                                put("habitosCumplidos", cursor.enteroOZero(cumplidosIndex))
                                put("agua", cursor.enteroOZero(aguaIndex))
                                put("ejercicio", cursor.enteroOZero(ejercicioIndex))
                                put("descanso", cursor.enteroOZero(descansoIndex))
                                put("alimentacion", cursor.enteroOZero(alimentacionIndex))
                            }
                            database.insert(
                                "registros_diarios",
                                SQLiteDatabase.CONFLICT_IGNORE,
                                valores
                            )
                        }
                    }
                }
            } finally {
                anterior.close()
            }

            check(context.deleteDatabase(LEGACY_DATABASE_NAME)) {
                "No se pudo eliminar la base anterior sin cifrar"
            }
            Log.i(TAG, "Se migraron los registros a la base cifrada")
        }

        private fun android.database.Cursor.enteroOZero(indice: Int): Int {
            return if (indice < 0 || isNull(indice)) 0 else getInt(indice)
        }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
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

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "DELETE FROM registros_diarios WHERE id NOT IN " +
                        "(SELECT MAX(id) FROM registros_diarios GROUP BY fecha)"
                )
                database.execSQL(
                    "CREATE UNIQUE INDEX index_registros_diarios_fecha " +
                        "ON registros_diarios(fecha)"
                )
            }
        }

        private const val DATABASE_NAME = "healthy_tracker_cifrada.db"
        private const val LEGACY_DATABASE_NAME = "healthy_tracker_db"
        private const val TAG = "AppDatabase"
    }
}
