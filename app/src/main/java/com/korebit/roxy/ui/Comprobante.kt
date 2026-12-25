package com.korebit.roxy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.korebit.roxy.R
import com.korebit.roxy.datos.ComprobanteGuardado
import com.korebit.roxy.datos.Fotos
import com.korebit.roxy.datos.Repositorio
import com.korebit.roxy.datos.ResultadoDevolucion
import com.korebit.roxy.datos.Sincronizador
import com.korebit.roxy.datos.TipoImporteLocal
import com.korebit.roxy.shared.Categoria
import com.korebit.roxy.shared.Centavos
import com.korebit.roxy.shared.Comprobante
import com.korebit.roxy.shared.ContenidoQr
import com.korebit.roxy.shared.EstadoComprobante
import com.korebit.roxy.shared.PiezasDevueltas
import com.korebit.roxy.shared.Renglon
import com.korebit.roxy.ui.theme.LocalColoresRoxy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Clock

data class EstadoComprobanteUi(
    val guardado: ComprobanteGuardado,
    val productos: Map<String, TipoImporteLocal>,
    val negocio: String?,
    /** Lo que el vendedor quitó de la devolución; por defecto se regresa todo lo pendiente. */
    val elegidas: Map<Int, Int>,
    /** Monto ya devuelto en esta visita, o `null` si aún no se confirma. */
    val entregado: Centavos?,
) {
    val comprobante get() = guardado.comprobante
    val piezas: List<PiezasDevueltas> = guardado.comprobante.pendientes.mapIndexedNotNull { i, pendientes ->
        minOf(elegidas[i] ?: pendientes, pendientes).takeIf { it > 0 }?.let { PiezasDevueltas(i, it) }
    }
}

class ComprobanteModelo(
    private val id: String,
    private val repositorio: Repositorio,
    sincronizador: Sincronizador,
    val fotos: Fotos,
) : ViewModel() {
    private val elegidas = MutableStateFlow(emptyMap<Int, Int>())
    private val entregado = MutableStateFlow<Centavos?>(null)
    private var devolviendo = false

    val estado = combine(
        repositorio.comprobante(id), repositorio.catalogo, sincronizador.cuenta, elegidas, entregado,
    ) { guardado, catalogo, cuenta, elegidas, entregado ->
        guardado?.let {
            EstadoComprobanteUi(it, catalogo.associateBy { tipo -> tipo.id }, cuenta?.negocio, elegidas, entregado)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun elegir(renglon: Int, cantidad: Int) {
        elegidas.value += renglon to cantidad
    }

    /** [aceptarVencido] solo es `true` cuando el botón que se tocó lo decía. */
    fun devolver(aceptarVencido: Boolean) {
        val actual = estado.value ?: return
        if (devolviendo || actual.piezas.isEmpty()) return
        devolviendo = true
        viewModelScope.launch {
            val monto = actual.comprobante.valorDe(actual.piezas)
            val resultado = repositorio.devolver(id, actual.piezas, aceptarVencido)
            if (resultado == ResultadoDevolucion.Hecha) entregado.value = monto
            devolviendo = false
        }
    }
}

@Composable
private fun modeloDe(id: String) = modelo { ComprobanteModelo(id, it.repositorio, it.sincronizador, it.fotos) }

@Composable
fun PantallaComprobante(id: String, onAtras: () -> Unit, onRecibir: () -> Unit) {
    val modelo = modeloDe(id)
    val estado by modelo.estado.collectAsStateWithLifecycle()
    val contexto = LocalContext.current
    val ambito = rememberCoroutineScope()
    val actual = estado ?: return
    val comprobante = actual.comprobante
    val devuelto = comprobante.estado(Clock.System.now()) == EstadoComprobante.DEVUELTO

    Scaffold(
        topBar = { BarraSuperior("Comprobante", onAtras) },
        bottomBar = {
            if (!devuelto) BarraInferior {
                BotonSecundario("Recibir envases", onRecibir, Modifier.weight(1f))
                BotonPrincipal(
                    "Enviar",
                    { ambito.launch { compartir(contexto, comprobante, actual.negocio) } },
                    Modifier.weight(1f),
                    R.drawable.ic_compartir,
                )
            }
        },
    ) { margenes ->
        Column(
            Modifier.padding(margenes).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (devuelto) Devuelto(comprobante) else CodigoParaCliente(comprobante)
            Spacer(Modifier.height(24.dp))
            Vigencia(comprobante)
            comprobante.renglones.forEachIndexed { i, renglon ->
                val pendientes = comprobante.pendientes[i]
                FilaRenglon(renglon, actual.productos, modelo.fotos) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(renglon.subtotal.corto(), style = MaterialTheme.typography.titleLarge)
                        if (!devuelto && pendientes < renglon.cantidad) Text(
                            if (pendientes == 0) "Devuelto" else faltan(pendientes),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (pendientes == 0) LocalColoresRoxy.current.devuelto else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Historial(actual.guardado)
        }
    }
}

@Composable
private fun CodigoParaCliente(comprobante: Comprobante) = Column(
    // Siempre blanco: un QR sobre fondo oscuro no lo leen todos los escáneres.
    Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(24.dp)).padding(20.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    val contenido = ContenidoQr.escribir(comprobante.id)
    val qr = remember(contenido) { matrizQr(contenido) }
    CodigoQr(qr, Modifier.size(208.dp).semantics { contentDescription = "Código QR del comprobante" })
    Spacer(Modifier.height(12.dp))
    Text(comprobante.codigo.valor, style = MaterialTheme.typography.headlineLarge, color = TintaTicket)
}

@Composable
private fun Devuelto(comprobante: Comprobante) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Palomita()
    Spacer(Modifier.height(12.dp))
    Text("Todo devuelto", style = MaterialTheme.typography.headlineLarge)
    Text(comprobante.codigo.valor, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Palomita() = Box(
    Modifier.size(84.dp).background(LocalColoresRoxy.current.devuelto, CircleShape),
    Alignment.Center,
) {
    Icon(painterResource(R.drawable.ic_listo), null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.background)
}

@Composable
private fun Vigencia(comprobante: Comprobante) {
    val contexto = LocalContext.current
    val vence = comprobante.venceEn ?: return
    when (comprobante.estado(Clock.System.now())) {
        EstadoComprobante.DEVUELTO -> return
        EstadoComprobante.VENCIDO -> Text("Venció el ${vence.fecha(contexto)}", color = MaterialTheme.colorScheme.error)
        EstadoComprobante.VIGENTE -> Text("Vence el ${vence.fecha(contexto)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun FilaRenglon(
    renglon: Renglon,
    productos: Map<String, TipoImporteLocal>,
    fotos: Fotos,
    final: @Composable () -> Unit,
) {
    val tipo = productos[renglon.tipoImporteId.toString()]
    Row(
        Modifier.fillMaxWidth().padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ImagenProducto(tipo?.fotoArchivo?.let(fotos::archivo), tipo?.categoria ?: Categoria.OTRO, Modifier.size(48.dp))
        Column(Modifier.weight(1f)) {
            Text(renglon.nombre.sinPartirUnidades(), style = MaterialTheme.typography.titleMedium)
            Text(
                "${renglon.cantidad} × ${renglon.valor.corto()}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        final()
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun Historial(guardado: ComprobanteGuardado) {
    val contexto = LocalContext.current
    val comprobante = guardado.comprobante
    Column(
        Modifier.fillMaxWidth().padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val suave = MaterialTheme.colorScheme.onSurfaceVariant
        Text("Cobrado el ${comprobante.creadoEn.fechaYHora(contexto)}", color = suave)
        comprobante.devoluciones.forEach {
            Text(
                "Devueltos ${envases(it.piezas.sumOf { p -> p.cantidad })} (${comprobante.valorDe(it.piezas).corto()}) " +
                    "el ${it.devueltoEn.fechaYHora(contexto)}",
                color = suave,
            )
        }
        guardado.rechazadas.forEach {
            Text(
                "El ${it.devueltoEn.fechaYHora(contexto)} entregaste ${comprobante.valorDe(it.piezas).corto()} en este " +
                    "teléfono, pero esos envases ya se habían devuelto en otro.",
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
fun PantallaDevolver(id: String, onAtras: () -> Unit, onListo: () -> Unit) {
    val modelo = modeloDe(id)
    val estado by modelo.estado.collectAsStateWithLifecycle()
    val actual = estado ?: return
    actual.entregado?.let {
        Entregado(it, actual.comprobante, onListo)
        return
    }
    val contexto = LocalContext.current
    val comprobante = actual.comprobante
    val situacion = comprobante.estado(Clock.System.now())
    val vencido = situacion == EstadoComprobante.VENCIDO

    Scaffold(
        topBar = { BarraSuperior("¿Qué envases regresa?", onAtras) },
        bottomBar = {
            BarraInferior {
                val monto = comprobante.valorDe(actual.piezas).corto()
                BotonPrincipal(
                    if (vencido) "Aceptar vencido y devolver $monto" else "Devolver $monto",
                    { modelo.devolver(aceptarVencido = vencido) },
                    Modifier.weight(1f),
                    activo = actual.piezas.isNotEmpty(),
                )
            }
        },
    ) { margenes ->
        Column(Modifier.padding(margenes).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text(comprobante.codigo.valor, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (vencido) Text(
                "Venció el ${comprobante.venceEn?.fecha(contexto)}. Tú decides si lo aceptas.",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 12.dp),
            )
            if (situacion == EstadoComprobante.DEVUELTO) Text(
                "Este importe ya se devolvió completo.",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(top = 12.dp),
            )
            comprobante.renglones.forEachIndexed { i, renglon ->
                val pendientes = comprobante.pendientes[i]
                FilaRenglon(renglon, actual.productos, modelo.fotos) {
                    if (pendientes == 0) {
                        Text("Devuelto", color = LocalColoresRoxy.current.devuelto)
                    } else {
                        val elegidos = actual.piezas.firstOrNull { it.renglon == i }?.cantidad ?: 0
                        Contador(elegidos, pendientes, renglon.nombre, { modelo.elegir(i, it) })
                    }
                }
            }
            Historial(actual.guardado)
        }
    }
}

@Composable
private fun Entregado(monto: Centavos, comprobante: Comprobante, onListo: () -> Unit) = Scaffold(
    bottomBar = { BarraInferior { BotonPrincipal("Listo", onListo, Modifier.weight(1f)) } },
) { margenes ->
    Column(
        Modifier.padding(margenes).fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Palomita()
        Spacer(Modifier.height(20.dp))
        Text(
            "Entrega ${monto.corto()} al cliente",
            style = MaterialTheme.typography.displaySmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        val faltan = comprobante.pendientes.sum()
        Text(
            if (faltan == 0) "Ya no quedan envases pendientes." else "Le falta regresar ${envases(faltan)} con el mismo código.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
