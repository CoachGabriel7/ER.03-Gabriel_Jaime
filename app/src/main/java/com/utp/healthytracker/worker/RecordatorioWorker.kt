package com.utp.healthytracker.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Worker
import androidx.work.WorkerParameters

// Worker para mandar recordatorios de habitos cada cierto tiempo
class RecordatorioWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result {
        if (!NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()) {
            Log.w(TAG, "Las notificaciones estan desactivadas")
            return Result.failure()
        }
        mostrarNotificacion()
        return Result.success()
    }

    private fun mostrarNotificacion() {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "canal_habitos"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val canal = NotificationChannel(
                channelId,
                "Recordatorios de Salud",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            manager.createNotificationChannel(canal)
        }

        val notificacion = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Healthy Tracker")
            .setContentText("No olvides tomar agua y registrar tus habitos de hoy")
            .setAutoCancel(true)
            .build()

        manager.notify(101, notificacion)
    }

    companion object {
        private const val TAG = "RecordatorioWorker"
    }
}
