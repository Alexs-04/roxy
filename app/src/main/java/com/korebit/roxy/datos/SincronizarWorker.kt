package com.korebit.roxy.datos

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.korebit.roxy.RoxyApp
import java.util.concurrent.TimeUnit

/** Sincroniza en cuanto haya internet, aunque la app ya se haya cerrado. */
class SincronizarWorker(contexto: Context, parametros: WorkerParameters) : CoroutineWorker(contexto, parametros) {
    override suspend fun doWork(): Result =
        when ((applicationContext as RoxyApp).contenedor.sincronizador.sincronizar()) {
            EstadoSync.SinConexion -> Result.retry()
            // Un rechazo no se arregla insistiendo; se vuelve a intentar con el siguiente cambio.
            else -> Result.success()
        }

    companion object {
        fun programar(contexto: Context) {
            val trabajo = OneTimeWorkRequestBuilder<SincronizarWorker>()
                .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
                .setBackoffCriteria(BackoffPolicy.LINEAR, 1, TimeUnit.MINUTES)
                .build()
            // Si ya hay una en curso, esta corre después: así incluye el cambio más reciente.
            WorkManager.getInstance(contexto)
                .enqueueUniqueWork("sincronizar", ExistingWorkPolicy.APPEND_OR_REPLACE, trabajo)
        }
    }
}
