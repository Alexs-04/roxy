package com.korebit.roxy.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.korebit.roxy.R
import com.korebit.roxy.datos.Fotos
import com.korebit.roxy.datos.Repositorio
import com.korebit.roxy.datos.TipoImporteLocal
import com.korebit.roxy.datos.valor
import com.korebit.roxy.shared.Centavos
import com.korebit.roxy.shared.Limites
import com.korebit.roxy.ui.theme.LocalColoresRoxy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days

enum class Vigencia(val texto: String, val duracion: Duration?) {
    SIEMPRE("No vence", null),
    MES("30 días", 30.days),
    TRIMESTRE("90 días", 90.days),
    SEMESTRE("6 meses", 180.days),
}

data class EstadoCobrar(
    val productos: List<TipoImporteLocal> = emptyList(),
    val cantidades: Map<String, Int> = emptyMap(),
    val vigencia: Vigencia = Vigencia.SIEMPRE,
    val guardando: Boolean = false,
) {
    val elegidos = productos.mapNotNull { tipo -> cantidades[tipo.id]?.takeIf { it > 0 }?.let { tipo to it } }.toMap()
    val total = elegidos.entries.fold(Centavos(0)) { suma, (tipo, cantidad) -> suma + tipo.valor * cantidad }
}

class CobrarModelo(private val repositorio: Repositorio, val fotos: Fotos) : ViewModel() {
    private val formulario = MutableStateFlow(EstadoCobrar())

    val estado = combine(repositorio.catalogo, formulario) { catalogo, formulario ->
        formulario.copy(productos = catalogo.filter { it.activo })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EstadoCobrar())

    fun cambiar(tipo: TipoImporteLocal, cantidad: Int) = formulario.update { actual ->
        actual.copy(cantidades = actual.cantidades + (tipo.id to cantidad.coerceIn(0, Limites.CANTIDAD.last)))
    }

    fun vigencia(vigencia: Vigencia) = formulario.update { it.copy(vigencia = vigencia) }

    fun cobrar(alTerminar: (String) -> Unit) {
        val actual = estado.value
        if (actual.guardando || actual.elegidos.isEmpty()) return
        formulario.update { it.copy(guardando = true) }
        viewModelScope.launch { alTerminar(repositorio.cobrar(actual.elegidos, actual.vigencia.duracion)) }
    }
}

@Composable
fun PantallaCobrar(
    onAtras: () -> Unit,
    onNuevoImporte: () -> Unit,
    onCobrado: (String) -> Unit,
    modelo: CobrarModelo = modelo { CobrarModelo(it.repositorio, it.fotos) },
) {
    val estado by modelo.estado.collectAsStateWithLifecycle()
    Scaffold(
        topBar = { BarraSuperior("¿Qué envases se lleva?", onAtras) },
        bottomBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.background)) {
                SelectorVigencia(estado.vigencia, modelo::vigencia)
                BarraInferior {
                    Column(Modifier.weight(1f)) {
                        AnimatedContent(estado.total, label = "total") {
                            Text(it.corto(), style = MaterialTheme.typography.displaySmall, maxLines = 1)
                        }
                        Text(
                            envases(estado.elegidos.values.sum()),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    BotonPrincipal(
                        "Cobrar",
                        { modelo.cobrar(onCobrado) },
                        activo = estado.elegidos.isNotEmpty() && !estado.guardando,
                    )
                }
            }
        },
    ) { margenes ->
        Reja(estado, modelo, onNuevoImporte, Modifier.padding(margenes).padding(horizontal = 12.dp))
    }
}

/** El catálogo como una reja de refresco: las separaciones amarillas son las paredes. */
@Composable
private fun Reja(estado: EstadoCobrar, modelo: CobrarModelo, onNuevoImporte: () -> Unit, modifier: Modifier) {
    val amarillo = MaterialTheme.colorScheme.primaryContainer
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 148.dp),
        contentPadding = PaddingValues(10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.clip(RoundedCornerShape(24.dp)).background(amarillo),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            // El asa, por donde se carga la reja.
            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), Alignment.Center) {
                Spacer(
                    Modifier.size(width = 112.dp, height = 20.dp)
                        .background(MaterialTheme.colorScheme.background, CircleShape),
                )
            }
        }
        items(estado.productos, key = { it.id }) { tipo ->
            Compartimento(
                tipo = tipo,
                foto = tipo.fotoArchivo?.let(modelo.fotos::archivo),
                cantidad = estado.cantidades[tipo.id] ?: 0,
                onCambio = { modelo.cambiar(tipo, it) },
            )
        }
        item {
            Column(
                Modifier.heightIn(min = ALTO_COMPARTIMENTO).clip(RoundedCornerShape(10.dp))
                    .background(LocalColoresRoxy.current.hueco.copy(alpha = 0.45f))
                    .clickable(role = Role.Button, onClick = onNuevoImporte).padding(12.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val color = MaterialTheme.colorScheme.onPrimaryContainer
                Icon(painterResource(R.drawable.ic_mas), null, Modifier.size(32.dp), tint = color)
                Text(
                    "Agregar otro producto",
                    style = MaterialTheme.typography.titleSmall,
                    color = color,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private val ALTO_COMPARTIMENTO = 214.dp

@Composable
private fun Compartimento(tipo: TipoImporteLocal, foto: Any?, cantidad: Int, onCambio: (Int) -> Unit) {
    val colores = LocalColoresRoxy.current
    Column(
        Modifier.height(ALTO_COMPARTIMENTO).clip(RoundedCornerShape(10.dp)).background(colores.hueco)
            .clickable(role = Role.Button, onClickLabel = "Agregar uno") { onCambio(cantidad + 1) }
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ImagenProducto(foto, tipo.categoria, Modifier.fillMaxWidth().weight(1f))
        Spacer(Modifier.height(6.dp))
        Text(
            tipo.nombre,
            style = MaterialTheme.typography.titleSmall,
            color = colores.sobreHueco,
            textAlign = TextAlign.Center,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Box(Modifier.fillMaxWidth().height(48.dp), Alignment.Center) {
            if (cantidad == 0) {
                Text(tipo.valor.corto(), style = MaterialTheme.typography.titleLarge, color = colores.sobreHueco)
            } else {
                Contador(cantidad, Limites.CANTIDAD.last, tipo.nombre, onCambio, Modifier.fillMaxWidth(), colores.sobreHueco)
            }
        }
    }
}

@Composable
private fun SelectorVigencia(elegida: Vigencia, onElegir: (Vigencia) -> Unit) = Row(
    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text("Vigencia", style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.width(2.dp))
    Vigencia.entries.forEach { FilterChip(it == elegida, { onElegir(it) }, { Text(it.texto) }) }
}
