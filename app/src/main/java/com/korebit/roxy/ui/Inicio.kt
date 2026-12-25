package com.korebit.roxy.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.korebit.roxy.R
import com.korebit.roxy.datos.ComprobanteGuardado
import com.korebit.roxy.datos.Repositorio
import com.korebit.roxy.datos.Resumen
import com.korebit.roxy.shared.Centavos
import com.korebit.roxy.shared.EstadoComprobante
import com.korebit.roxy.ui.theme.LocalColoresRoxy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlin.time.Clock

data class FiltroCobros(val pendientes: Boolean = true, val busqueda: String = "")

@OptIn(ExperimentalCoroutinesApi::class)
class InicioModelo(repositorio: Repositorio) : ViewModel() {
    val filtro = MutableStateFlow(FiltroCobros())
    val resumen = repositorio.resumen.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** `null` mientras carga, para no mostrar un "no hay nada" que dura un parpadeo. */
    val cobros = filtro.flatMapLatest { repositorio.comprobantes(it.pendientes, it.busqueda) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun PantallaInicio(
    onCobrar: () -> Unit,
    onRecibir: () -> Unit,
    onAbrir: (String) -> Unit,
    margenes: PaddingValues,
    modelo: InicioModelo = modelo { InicioModelo(it.repositorio) },
) {
    val resumen by modelo.resumen.collectAsStateWithLifecycle()
    val filtro by modelo.filtro.collectAsStateWithLifecycle()
    val cobros by modelo.cobros.collectAsStateWithLifecycle()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = margenes) {
        item {
            Column(Modifier.padding(20.dp)) {
                Text(
                    resumen?.let(::titular).orEmpty(),
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.heightIn(min = 37.dp),
                )
                Spacer(Modifier.height(20.dp))
                BotonPrincipal("Cobrar importe", onCobrar, Modifier.fillMaxWidth(), R.drawable.ic_mas)
                Spacer(Modifier.height(10.dp))
                BotonSecundario("Recibir envases", onRecibir, Modifier.fillMaxWidth(), R.drawable.ic_escanear)
            }
        }
        item {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("Pendientes" to true, "Devueltos" to false).forEachIndexed { i, (texto, pendientes) ->
                        SegmentedButton(
                            selected = filtro.pendientes == pendientes,
                            onClick = { modelo.filtro.value = filtro.copy(pendientes = pendientes) },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                            icon = {},
                        ) { Text(texto) }
                    }
                }
                OutlinedTextField(
                    value = filtro.busqueda,
                    onValueChange = { modelo.filtro.value = filtro.copy(busqueda = it) },
                    placeholder = { Text("Buscar por código") },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_buscar), null) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        val lista = cobros
        if (lista?.isEmpty() == true) {
            item {
                Text(
                    when {
                        filtro.busqueda.isNotBlank() -> "Ningún cobro tiene ese código."
                        filtro.pendientes -> "Nadie te debe envases. Cuando cobres un importe aparecerá aquí."
                        else -> "Todavía no te han devuelto envases."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(40.dp),
                )
            }
        }
        items(lista.orEmpty(), key = { it.comprobante.id.toString() }) { cobro ->
            FilaCobro(cobro, { onAbrir(cobro.comprobante.id.toString()) }, Modifier.animateItem())
        }
    }
}

private fun titular(resumen: Resumen): String {
    if (resumen.comprobantes == 0) return "No tienes importes por devolver"
    return "Tienes ${Centavos(resumen.centavos).corto()} por devolver"
}

@Composable
private fun FilaCobro(cobro: ComprobanteGuardado, onClick: () -> Unit, modifier: Modifier) {
    val comprobante = cobro.comprobante
    val contexto = LocalContext.current
    val estado = comprobante.estado(Clock.System.now())
    val (texto, color) = when (estado) {
        EstadoComprobante.DEVUELTO -> "Devuelto" to LocalColoresRoxy.current.devuelto
        EstadoComprobante.VENCIDO -> "Venció el ${comprobante.venceEn?.fecha(contexto)}" to MaterialTheme.colorScheme.error
        EstadoComprobante.VIGENTE -> {
            val faltan = comprobante.pendientes.sum()
            val total = comprobante.renglones.sumOf { it.cantidad }
            val detalle = if (faltan < total) "${faltan(faltan)} de $total" else comprobante.creadoEn.fecha(contexto)
            detalle to MaterialTheme.colorScheme.onSurfaceVariant
        }
    }
    // Mientras algo falte, importa lo que falta; ya devuelto, lo que se había cobrado.
    val piezas = if (estado == EstadoComprobante.DEVUELTO) comprobante.renglones.map { it.cantidad } else comprobante.pendientes
    val descripcion = comprobante.renglones.zip(piezas)
        .filter { (_, cantidad) -> cantidad > 0 }
        .joinToString { (renglon, cantidad) -> "$cantidad × ${renglon.nombre}" }
    Column(modifier.clickable(onClick = onClick).padding(horizontal = 20.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    descripcion,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    comprobante.codigo.valor,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                val monto = if (estado == EstadoComprobante.DEVUELTO) comprobante.total else comprobante.totalPendiente
                Text(monto.corto(), style = MaterialTheme.typography.titleLarge)
                Text(texto, style = MaterialTheme.typography.bodySmall, color = color)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}
