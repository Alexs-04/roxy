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
import com.korebit.roxy.data.RoxyRepository
import com.korebit.roxy.data.StoredReceipt
import com.korebit.roxy.data.Summary
import com.korebit.roxy.shared.Cents
import com.korebit.roxy.shared.ReceiptStatus
import com.korebit.roxy.ui.theme.LocalRoxyColors
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlin.time.Clock

data class ReceiptFilter(val pending: Boolean = true, val query: String = "")

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(repository: RoxyRepository) : ViewModel() {
    val filter = MutableStateFlow(ReceiptFilter())
    val summary = repository.summary.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** `null` while loading, to avoid flashing an empty message. */
    val receipts = filter.flatMapLatest { repository.receipts(it.pending, it.query) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun HomeScreen(
    onCharge: () -> Unit,
    onReceive: () -> Unit,
    onOpen: (String) -> Unit,
    padding: PaddingValues,
    viewModel: HomeViewModel = roxyViewModel { HomeViewModel(it.repository) },
) {
    val summary by viewModel.summary.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val receipts by viewModel.receipts.collectAsStateWithLifecycle()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
        item {
            Column(Modifier.padding(20.dp)) {
                Text(
                    summary?.let(::headline).orEmpty(),
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.heightIn(min = 37.dp),
                )
                Spacer(Modifier.height(20.dp))
                PrimaryButton("Cobrar importe", onCharge, Modifier.fillMaxWidth(), R.drawable.ic_plus)
                Spacer(Modifier.height(10.dp))
                SecondaryButton("Recibir envases", onReceive, Modifier.fillMaxWidth(), R.drawable.ic_scan)
            }
        }
        item {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("Pendientes" to true, "Devueltos" to false).forEachIndexed { i, (text, pending) ->
                        SegmentedButton(
                            selected = filter.pending == pending,
                            onClick = { viewModel.filter.value = filter.copy(pending = pending) },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                            icon = {},
                        ) { Text(text) }
                    }
                }
                OutlinedTextField(
                    value = filter.query,
                    onValueChange = { viewModel.filter.value = filter.copy(query = it) },
                    placeholder = { Text("Buscar por código") },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        val list = receipts
        if (list?.isEmpty() == true) {
            item {
                Text(
                    when {
                        filter.query.isNotBlank() -> "Ningún stored tiene ese código."
                        filter.pending -> "Nadie te debe envases. Cuando cobres un importe aparecerá aquí."
                        else -> "Todavía no te han devuelto envases."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(40.dp),
                )
            }
        }
        items(list.orEmpty(), key = { it.receipt.id.toString() }) { stored ->
            ReceiptRow(stored, { onOpen(stored.receipt.id.toString()) }, Modifier.animateItem())
        }
    }
}

private fun headline(summary: Summary): String {
    if (summary.receipts == 0) return "No tienes importes por devolver"
    return "Tienes ${Cents(summary.cents).short()} por devolver"
}

@Composable
private fun ReceiptRow(stored: StoredReceipt, onClick: () -> Unit, modifier: Modifier) {
    val receipt = stored.receipt
    val context = LocalContext.current
    val status = receipt.status(Clock.System.now())
    val (text, color) = when (status) {
        ReceiptStatus.REFUNDED -> "Devuelto" to LocalRoxyColors.current.refunded
        ReceiptStatus.EXPIRED -> "Venció el ${receipt.expiresAt?.date(context)}" to MaterialTheme.colorScheme.error
        ReceiptStatus.ACTIVE -> {
            val missing = receipt.pending.sum()
            val total = receipt.lines.sumOf { it.quantity }
            val detail = if (missing < total) "${missingText(missing)} de $total" else receipt.createdAt.date(context)
            detail to MaterialTheme.colorScheme.onSurfaceVariant
        }
    }
    // While something is pending show what is missing; once refunded, what was charged.
    val items = if (status == ReceiptStatus.REFUNDED) receipt.lines.map { it.quantity } else receipt.pending
    val description = receipt.lines.zip(items)
        .filter { (_, quantity) -> quantity > 0 }
        .joinToString { (line, quantity) -> "$quantity × ${line.name}" }
    Column(modifier.clickable(onClick = onClick).padding(horizontal = 20.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    description,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    receipt.code.value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                val amount = if (status == ReceiptStatus.REFUNDED) receipt.total else receipt.totalPending
                Text(amount.short(), style = MaterialTheme.typography.titleLarge)
                Text(text, style = MaterialTheme.typography.bodySmall, color = color)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}
