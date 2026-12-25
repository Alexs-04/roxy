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
import com.korebit.roxy.AppContainer
import com.korebit.roxy.R
import com.korebit.roxy.RoxyApp
import com.korebit.roxy.shared.Cents
import kotlin.time.Instant

/** Creates a screen's ViewModel with the app dependencies. */
@Composable
inline fun <reified T : ViewModel> roxyViewModel(crossinline create: (AppContainer) -> T): T {
    val container = (LocalContext.current.applicationContext as RoxyApp).container
    return viewModel { create(container) }
}

/** The main action: one per screen, yellow and within easy reach of the thumb. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    enabled: Boolean = true,
) = Button(
    onClick = onClick,
    enabled = enabled,
    shape = RoundedCornerShape(16.dp),
    colors = ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ),
    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
    modifier = modifier.heightIn(min = 58.dp),
) {
    if (icon != null) Icon(painterResource(icon), null, Modifier.padding(end = 10.dp).size(24.dp))
    Text(text, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
}

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    enabled: Boolean = true,
) = OutlinedButton(
    onClick = onClick,
    enabled = enabled,
    shape = RoundedCornerShape(16.dp),
    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    modifier = modifier.heightIn(min = 52.dp),
) {
    if (icon != null) Icon(painterResource(icon), null, Modifier.padding(end = 10.dp).size(22.dp))
    Text(text, textAlign = TextAlign.Center)
}

@Composable
fun BottomBar(content: @Composable RowScope.() -> Unit) = Surface(
    color = MaterialTheme.colorScheme.surfaceContainer,
    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
) {
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) = TopAppBar(
    title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
    navigationIcon = {
        if (onBack != null) IconButton(onBack) { Icon(painterResource(R.drawable.ic_back), "Atrás") }
    },
    actions = { actions() },
    colors = TopAppBarDefaults.topAppBarColors(
        containerColor = MaterialTheme.colorScheme.background,
        scrolledContainerColor = MaterialTheme.colorScheme.background,
    ),
)

/** Quantity picker. [what] completes the descriptions for screen readers. */
@Composable
fun QuantityStepper(
    quantity: Int,
    max: Int,
    what: String,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
) = Row(
    modifier,
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
) {
    FilledTonalIconButton({ onChange(quantity - 1) }, enabled = quantity > 0) {
        Icon(painterResource(R.drawable.ic_minus), "Quitar $what")
    }
    Text(
        "$quantity",
        color = color,
        style = MaterialTheme.typography.titleLarge,
        textAlign = TextAlign.Center,
        modifier = Modifier.widthIn(min = 40.dp).semantics {
            liveRegion = LiveRegionMode.Polite
            contentDescription = "$quantity de $what"
        },
    )
    FilledTonalIconButton({ onChange(quantity + 1) }, enabled = quantity < max) {
        Icon(painterResource(R.drawable.ic_plus), "Agregar $what")
    }
}

/** `$10` instead of `$10.00 MXN`; the full currency goes on the customer's receipt. */
fun Cents.short(): String = format().removeSuffix(" MXN").removeSuffix(".00")

private val BEFORE_UNIT = Regex("""(?<=\d) (?=(L|l|ml|mL|kg|g)\b)""")

/** Keeps "2 L" from wrapping and leaving the unit alone on the next line. */
fun String.keepUnitsTogether() = replace(BEFORE_UNIT, "\u00A0")

fun missingText(quantity: Int) = if (quantity == 1) "Falta 1" else "Faltan $quantity"

fun containersText(quantity: Int) = if (quantity == 1) "1 envase" else "$quantity envases"

fun Instant.date(context: Context): String = DateUtils.formatDateTime(
    context,
    toEpochMilliseconds(),
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH,
)

fun Instant.dateTime(context: Context): String = DateUtils.formatDateTime(
    context,
    toEpochMilliseconds(),
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME,
)
