package com.korebit.roxy.ui

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.korebit.roxy.Contenedor
import com.korebit.roxy.R
import com.korebit.roxy.RoxyApp
import com.korebit.roxy.shared.Centavos
import kotlin.time.Instant

/** Crea el ViewModel de una pantalla con las dependencias de la app. */
@Composable
inline fun <reified T : ViewModel> modelo(crossinline crear: (Contenedor) -> T): T {
    val contenedor = (LocalContext.current.applicationContext as RoxyApp).contenedor
    return viewModel { crear(contenedor) }
}

/** La acción principal: una sola por pantalla, amarilla y fácil de alcanzar con el pulgar. */
@Composable
fun BotonPrincipal(
    texto: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icono: Int? = null,
    activo: Boolean = true,
) = Button(
    onClick = onClick,
    enabled = activo,
    shape = RoundedCornerShape(16.dp),
    colors = ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ),
    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
    modifier = modifier.heightIn(min = 58.dp),
) {
    if (icono != null) Icon(painterResource(icono), null, Modifier.padding(end = 10.dp).size(24.dp))
    Text(texto, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
}

@Composable
fun BotonSecundario(
    texto: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icono: Int? = null,
    activo: Boolean = true,
) = OutlinedButton(
    onClick = onClick,
    enabled = activo,
    shape = RoundedCornerShape(16.dp),
    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    modifier = modifier.heightIn(min = 52.dp),
) {
    if (icono != null) Icon(painterResource(icono), null, Modifier.padding(end = 10.dp).size(22.dp))
    Text(texto, textAlign = TextAlign.Center)
}

@Composable
fun BarraInferior(contenido: @Composable RowScope.() -> Unit) = Surface(
    color = MaterialTheme.colorScheme.surfaceContainer,
    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
) {
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { contenido() }
}

@Composable
fun BarraSuperior(titulo: String, onAtras: (() -> Unit)? = null, acciones: @Composable () -> Unit = {}) = TopAppBar(
    title = { Text(titulo, style = MaterialTheme.typography.headlineSmall) },
    navigationIcon = {
        if (onAtras != null) IconButton(onAtras) { Icon(painterResource(R.drawable.ic_atras), "Atrás") }
    },
    actions = { acciones() },
    colors = TopAppBarDefaults.topAppBarColors(
        containerColor = MaterialTheme.colorScheme.background,
        scrolledContainerColor = MaterialTheme.colorScheme.background,
    ),
)

/** Selector de cantidad. [que] completa las descripciones para lectores de pantalla. */
@Composable
fun Contador(
    cantidad: Int,
    maximo: Int,
    que: String,
    onCambio: (Int) -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
) = Row(
    modifier,
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
) {
    FilledTonalIconButton({ onCambio(cantidad - 1) }, enabled = cantidad > 0) {
        Icon(painterResource(R.drawable.ic_menos), "Quitar $que")
    }
    Text(
        "$cantidad",
        color = color,
        style = MaterialTheme.typography.titleLarge,
        textAlign = TextAlign.Center,
        modifier = Modifier.widthIn(min = 40.dp).semantics {
            liveRegion = LiveRegionMode.Polite
            contentDescription = "$cantidad de $que"
        },
    )
    FilledTonalIconButton({ onCambio(cantidad + 1) }, enabled = cantidad < maximo) {
        Icon(painterResource(R.drawable.ic_mas), "Agregar $que")
    }
}

/** `$10` en vez de `$10.00 MXN`; la moneda completa va en el comprobante del cliente. */
fun Centavos.corto(): String = formatear().removeSuffix(" MXN").removeSuffix(".00")

private val ANTES_DE_UNIDAD = Regex("""(?<=\d) (?=(L|l|ml|mL|kg|g)\b)""")

/** Evita que "2 L" se parta y deje la unidad sola en otro renglón. */
fun String.sinPartirUnidades() = replace(ANTES_DE_UNIDAD, "\u00A0")

fun faltan(cantidad: Int) = if (cantidad == 1) "Falta 1" else "Faltan $cantidad"

fun envases(cantidad: Int) = if (cantidad == 1) "1 envase" else "$cantidad envases"

fun Instant.fecha(contexto: Context): String = DateUtils.formatDateTime(
    contexto,
    toEpochMilliseconds(),
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH,
)

fun Instant.fechaYHora(contexto: Context): String = DateUtils.formatDateTime(
    contexto,
    toEpochMilliseconds(),
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME,
)
