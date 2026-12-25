package com.korebit.roxy.datos

import androidx.room.withTransaction
import com.korebit.roxy.shared.Cambios
import com.korebit.roxy.shared.CodigoError
import com.korebit.roxy.shared.Comprobante
import com.korebit.roxy.shared.CrearComprobante
import com.korebit.roxy.shared.GuardarTipoImporte
import com.korebit.roxy.shared.IniciarSesion
import com.korebit.roxy.shared.RegistrarDevolucion
import com.korebit.roxy.shared.RegistrarVendedor
import com.korebit.roxy.shared.Sesion
import com.korebit.roxy.shared.TipoImporte
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

sealed interface EstadoSync {
    data object EnEspera : EstadoSync
    data object Sincronizando : EstadoSync
    data object AlDia : EstadoSync
    data object SinConexion : EstadoSync
    data class Error(val mensaje: String) : EstadoSync
}

data class CuentaActiva(val negocio: String, val correo: String, val sesionVencida: Boolean)

class OtraCuentaException : Exception("Este teléfono tiene los datos de otra cuenta. Ciérrala antes de entrar con esta.")

/** Sube lo que se hizo en este teléfono y baja lo que cambió en los demás. */
class Sincronizador(
    private val base: BaseLocal,
    private val api: ApiRoxy,
    private val preferencias: Preferencias,
    private val fotos: Fotos,
    private val alEntrar: () -> Unit,
) {
    private val dao = base.dao()
    private val turno = Mutex()
    private val _estado = MutableStateFlow<EstadoSync>(EstadoSync.EnEspera)

    val estado: StateFlow<EstadoSync> = _estado.asStateFlow()
    val cambiosPorSubir: Flow<Int> = dao.cambiosPorSubir()
    val cuenta: Flow<CuentaActiva?> = combine(dao.observarCuenta(), preferencias.token) { cuenta, token ->
        cuenta?.let { CuentaActiva(it.negocio, it.correo, sesionVencida = token == null) }
    }

    suspend fun registrar(datos: RegistrarVendedor) = entrar(api.registrar(datos))

    suspend fun iniciarSesion(datos: IniciarSesion) = entrar(api.iniciarSesion(datos))

    /** Lo que ya se había registrado sin cuenta se conserva y se sube a la cuenta recién abierta. */
    private suspend fun entrar(sesion: Sesion) = turno.withLock {
        val actual = dao.cuenta()
        val vendedor = sesion.vendedor
        if (actual != null && actual.vendedorId != vendedor.id.toString()) {
            ignorandoFallos { api.cerrarSesion(sesion.token) }
            throw OtraCuentaException()
        }
        if (actual == null) dao.guardar(CuentaLocal(vendedor.id.toString(), vendedor.negocio, vendedor.correo))
        preferencias.cambiarToken(sesion.token)
        alEntrar()
    }

    /** Borra los datos de este teléfono; los que ya se subieron siguen en la cuenta. */
    suspend fun cerrarSesion() = turno.withLock {
        preferencias.token()?.let { token -> ignorandoFallos { api.cerrarSesion(token) } }
        preferencias.cambiarToken(null)
        base.withTransaction {
            dao.borrarComprobantes()
            dao.borrarCatalogo()
            dao.borrarCuenta()
        }
        fotos.borrarTodas()
        _estado.value = EstadoSync.EnEspera
    }

    suspend fun sincronizar(): EstadoSync = turno.withLock {
        val token = preferencias.token() ?: return EstadoSync.EnEspera
        if (dao.cuenta() == null) return EstadoSync.EnEspera
        _estado.value = EstadoSync.Sincronizando
        val resultado = try {
            val rechazo = subir(token)
            bajar(token)
            if (rechazo == null) EstadoSync.AlDia else EstadoSync.Error(rechazo)
        } catch (_: IOException) {
            EstadoSync.SinConexion
        } catch (e: ErrorServidor) {
            if (e.sesionVencida) preferencias.cambiarToken(null)
            EstadoSync.Error(if (e.sesionVencida) "Tu sesión terminó. Vuelve a entrar." else e.message.orEmpty())
        } catch (e: CancellationException) {
            _estado.value = EstadoSync.EnEspera
            throw e
        }
        _estado.value = resultado
        resultado
    }

    /** Devuelve el motivo si el servidor no aceptó algo; lo demás se sube de todos modos. */
    private suspend fun subir(token: String): String? {
        var rechazo: String? = null

        suspend fun intentar(que: String, bloque: suspend () -> Unit) {
            try {
                bloque()
            } catch (e: ErrorServidor) {
                if (e.error == null || e.codigo == CodigoError.INTERNO) throw e
                rechazo = "No se pudo subir $que: ${e.message}"
            }
        }

        for (tipo in dao.tiposPorSubir()) intentar(tipo.nombre) {
            api.guardarTipo(token, tipo.id, GuardarTipoImporte(tipo.nombre, tipo.categoria, tipo.valor, tipo.activo))
            dao.tipoSubido(tipo.id, tipo.version)
        }
        for (tipo in dao.fotosPorSubir()) intentar("la foto de ${tipo.nombre}") {
            val archivo = checkNotNull(tipo.fotoArchivo)
            val guardado = api.subirFoto(token, tipo.id, fotos.archivo(archivo).readBytes())
            dao.fotoSubida(tipo.id, archivo, guardado.fotoActualizadaEn?.toEpochMilliseconds())
        }
        for (completo in dao.comprobantesPorSubir()) {
            val nuevo = completo.aGuardado().comprobante
            intentar("el cobro ${nuevo.codigo}") {
                val datos = CrearComprobante(nuevo.codigo, nuevo.renglones, nuevo.creadoEn, nuevo.venceEn)
                api.crearComprobante(token, completo.comprobante.id, datos)
                dao.comprobanteSubido(completo.comprobante.id)
            }
        }
        for (completa in dao.devolucionesPorSubir()) {
            val local = completa.devolucion
            if (dao.comprobante(local.comprobanteId)?.comprobante?.porSubir != false) continue
            val devolucion = completa.aDevolucion()
            intentar("una devolución") {
                val datos = RegistrarDevolucion(
                    devolucion.id, devolucion.devueltoEn, devolucion.piezas, local.aceptarVencido,
                )
                val rechazada = try {
                    api.devolver(token, local.comprobanteId, datos)
                    false
                } catch (e: ErrorServidor) {
                    if (e.codigo != CodigoError.YA_DEVUELTO) throw e
                    true
                }
                base.withTransaction {
                    dao.devolucionResuelta(local.id, rechazada)
                    dao.recalcularPorDevolver(local.comprobanteId)
                }
            }
        }
        return rechazo
    }

    private suspend fun bajar(token: String) {
        do {
            val cambios = api.cambios(token, desde = checkNotNull(dao.cuenta()).revision)
            aplicar(cambios)
        } while (cambios.hayMas)
        for (tipo in dao.fotosPorBajar()) {
            val archivo = fotos.guardar(tipo.id, api.bajarFoto(token, tipo.id))
            // Si mientras tanto el vendedor puso otra foto, gana la suya.
            val sobrante = if (dao.fotoBajada(tipo.id, archivo) == 0) archivo else tipo.fotoArchivo
            sobrante?.let(fotos::borrar)
        }
    }

    /** Los datos y la revisión se guardan juntos: si algo falla, se vuelve a pedir el mismo tramo. */
    private suspend fun aplicar(cambios: Cambios) = base.withTransaction {
        cambios.tiposImporte.forEach { aplicar(it) }
        cambios.comprobantes.forEach { aplicar(it) }
        dao.avanzarRevision(cambios.revision)
    }

    private suspend fun aplicar(remoto: TipoImporte) {
        val id = remoto.id.toString()
        val local = dao.tipo(id)
        val versionFoto = remoto.fotoActualizadaEn?.toEpochMilliseconds()
        val conFoto = (local ?: TipoImporteLocal(id, remoto.nombre, remoto.categoria, remoto.valor.valor, remoto.activo))
            .let {
                val hayNueva = versionFoto != null && versionFoto != it.fotoActualizadaEn && !it.fotoPorSubir
                it.copy(fotoActualizadaEn = versionFoto, fotoPorBajar = it.fotoPorBajar || hayNueva)
            }
        // Lo editado aquí y aún sin subir es más reciente que lo del servidor.
        dao.guardar(
            if (conFoto.porSubir) conFoto
            else conFoto.copy(
                nombre = remoto.nombre,
                categoria = remoto.categoria,
                valorCentavos = remoto.valor.valor,
                activo = remoto.activo,
            ),
        )
    }

    private suspend fun aplicar(remoto: Comprobante) {
        val id = remoto.id.toString()
        dao.guardar(remoto.aLocal(porSubir = false))
        dao.guardarRenglones(remoto.renglonesLocales())
        remoto.devoluciones.forEach {
            dao.guardar(DevolucionLocal(it.id.toString(), id, it.devueltoEn.toEpochMilliseconds()))
            dao.guardarPiezas(it.piezasLocales())
        }
        // Puede haber devoluciones locales sin subir que el total del servidor no incluye.
        dao.recalcularPorDevolver(id)
    }

    private suspend fun ignorandoFallos(bloque: suspend () -> Unit) {
        try {
            bloque()
        } catch (_: IOException) {
        } catch (_: ErrorServidor) {
        }
    }
}
