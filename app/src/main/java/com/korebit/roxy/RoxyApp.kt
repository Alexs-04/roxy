package com.korebit.roxy

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.korebit.roxy.datos.ApiRoxy
import com.korebit.roxy.datos.BaseLocal
import com.korebit.roxy.datos.Fotos
import com.korebit.roxy.datos.Preferencias
import com.korebit.roxy.datos.Repositorio
import com.korebit.roxy.datos.SincronizarWorker
import com.korebit.roxy.datos.Sincronizador
import com.korebit.roxy.datos.almacenPreferencias
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class RoxyApp : Application() {
    val contenedor by lazy { Contenedor(this) }

    override fun onCreate() {
        super.onCreate()
        contenedor.arrancar()
    }
}

/** Dependencias de toda la app, creadas a mano. */
class Contenedor(private val contexto: Context, servidor: String = BuildConfig.SERVIDOR) {
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val base = Room.databaseBuilder(contexto, BaseLocal::class.java, "roxy.db").build()

    /** Sin servidor configurado no se ofrece la cuenta de respaldo. */
    val hayServidor = servidor.isNotEmpty()
    val preferencias = Preferencias(contexto.almacenPreferencias)
    val fotos = Fotos(contexto)
    val repositorio = Repositorio(base, fotos, alCambiar = ::programarSync)
    val sincronizador = Sincronizador(base, ApiRoxy(servidor), preferencias, fotos, alEntrar = ::programarSync)

    fun arrancar() {
        ambito.launch { repositorio.sembrarCatalogo() }
    }

    /** Al abrir la app no se espera a WorkManager, que podría estar en pausa tras un fallo. */
    fun sincronizarAhora() {
        if (hayServidor) ambito.launch { sincronizador.sincronizar() }
    }

    private fun programarSync() {
        if (hayServidor) SincronizarWorker.programar(contexto)
    }
}
