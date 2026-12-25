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
import com.korebit.roxy.data.LocalDepositType
import com.korebit.roxy.data.Photos
import com.korebit.roxy.data.RoxyRepository
import com.korebit.roxy.data.amount
import com.korebit.roxy.shared.Cents
import com.korebit.roxy.shared.Limits
import com.korebit.roxy.ui.theme.LocalRoxyColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days

enum class Validity(val text: String, val duration: Duration?) {
    NEVER("No vence", null),
    MONTH("30 días", 30.days),
    QUARTER("90 días", 90.days),
    HALF_YEAR("6 meses", 180.days),
}

data class ChargeState(
    val products: List<LocalDepositType> = emptyList(),
    val quantities: Map<String, Int> = emptyMap(),
    val validity: Validity = Validity.NEVER,
    val saving: Boolean = false,
) {
    val selected = products.mapNotNull { type -> quantities[type.id]?.takeIf { it > 0 }?.let { type to it } }.toMap()
    val total = selected.entries.fold(Cents(0)) { sum, (type, quantity) -> sum + type.amount * quantity }
}

class ChargeViewModel(private val repository: RoxyRepository, val photos: Photos) : ViewModel() {
    private val form = MutableStateFlow(ChargeState())

    val state = combine(repository.catalog, form) { catalog, form ->
        form.copy(products = catalog.filter { it.active })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChargeState())

    fun change(type: LocalDepositType, quantity: Int) = form.update { current ->
        current.copy(quantities = current.quantities + (type.id to quantity.coerceIn(0, Limits.QUANTITY.last)))
    }

    fun validity(validity: Validity) = form.update { it.copy(validity = validity) }

    fun charge(onDone: (String) -> Unit) {
        val current = state.value
        if (current.saving || current.selected.isEmpty()) return
        form.update { it.copy(saving = true) }
        viewModelScope.launch { onDone(repository.charge(current.selected, current.validity.duration)) }
    }
}

@Composable
fun ChargeScreen(
    onBack: () -> Unit,
    onNewDeposit: () -> Unit,
    onCharged: (String) -> Unit,
    viewModel: ChargeViewModel = roxyViewModel { ChargeViewModel(it.repository, it.photos) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = { TopBar("¿Qué envases se lleva?", onBack) },
        bottomBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.background)) {
                ValidityPicker(state.validity, viewModel::validity)
                BottomBar {
                    Column(Modifier.weight(1f)) {
                        AnimatedContent(state.total, label = "total") {
                            Text(it.short(), style = MaterialTheme.typography.displaySmall, maxLines = 1)
                        }
                        Text(
                            containersText(state.selected.values.sum()),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    PrimaryButton(
                        "Cobrar",
                        { viewModel.charge(onCharged) },
                        enabled = state.selected.isNotEmpty() && !state.saving,
                    )
                }
            }
        },
    ) { padding ->
        Crate(state, viewModel, onNewDeposit, Modifier.padding(padding).padding(horizontal = 12.dp))
    }
}

/** The catalog as a soda crate: the yellow gaps are its walls. */
@Composable
private fun Crate(state: ChargeState, viewModel: ChargeViewModel, onNewDeposit: () -> Unit, modifier: Modifier) {
    val yellow = MaterialTheme.colorScheme.primaryContainer
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 148.dp),
        contentPadding = PaddingValues(10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.clip(RoundedCornerShape(24.dp)).background(yellow),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            // The handle the crate is carried by.
            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), Alignment.Center) {
                Spacer(
                    Modifier.size(width = 112.dp, height = 20.dp)
                        .background(MaterialTheme.colorScheme.background, CircleShape),
                )
            }
        }
        items(state.products, key = { it.id }) { type ->
            Slot(
                type = type,
                photo = type.photoFile?.let(viewModel.photos::file),
                quantity = state.quantities[type.id] ?: 0,
                onChange = { viewModel.change(type, it) },
            )
        }
        item {
            Column(
                Modifier.heightIn(min = SLOT_HEIGHT).clip(RoundedCornerShape(10.dp))
                    .background(LocalRoxyColors.current.slot.copy(alpha = 0.45f))
                    .clickable(role = Role.Button, onClick = onNewDeposit).padding(12.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val color = MaterialTheme.colorScheme.onPrimaryContainer
                Icon(painterResource(R.drawable.ic_plus), null, Modifier.size(32.dp), tint = color)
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

private val SLOT_HEIGHT = 214.dp

@Composable
private fun Slot(type: LocalDepositType, photo: Any?, quantity: Int, onChange: (Int) -> Unit) {
    val colors = LocalRoxyColors.current
    Column(
        Modifier.height(SLOT_HEIGHT).clip(RoundedCornerShape(10.dp)).background(colors.slot)
            .clickable(role = Role.Button, onClickLabel = "Agregar uno") { onChange(quantity + 1) }
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ProductImage(photo, type.category, Modifier.fillMaxWidth().weight(1f))
        Spacer(Modifier.height(6.dp))
        Text(
            type.name,
            style = MaterialTheme.typography.titleSmall,
            color = colors.onSlot,
            textAlign = TextAlign.Center,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Box(Modifier.fillMaxWidth().height(48.dp), Alignment.Center) {
            if (quantity == 0) {
                Text(type.amount.short(), style = MaterialTheme.typography.titleLarge, color = colors.onSlot)
            } else {
                QuantityStepper(quantity, Limits.QUANTITY.last, type.name, onChange, Modifier.fillMaxWidth(), colors.onSlot)
            }
        }
    }
}

@Composable
private fun ValidityPicker(selected: Validity, onSelect: (Validity) -> Unit) = Row(
    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text("Vigencia", style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.width(2.dp))
    Validity.entries.forEach { FilterChip(it == selected, { onSelect(it) }, { Text(it.text) }) }
}
