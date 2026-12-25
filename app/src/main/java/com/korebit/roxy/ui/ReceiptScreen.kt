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
import com.korebit.roxy.data.LocalDepositType
import com.korebit.roxy.data.Photos
import com.korebit.roxy.data.RefundResult
import com.korebit.roxy.data.RoxyRepository
import com.korebit.roxy.data.StoredReceipt
import com.korebit.roxy.data.Synchronizer
import com.korebit.roxy.shared.Category
import com.korebit.roxy.shared.Cents
import com.korebit.roxy.shared.QrContent
import com.korebit.roxy.shared.Receipt
import com.korebit.roxy.shared.ReceiptLine
import com.korebit.roxy.shared.ReceiptStatus
import com.korebit.roxy.shared.RefundedItem
import com.korebit.roxy.ui.theme.LocalRoxyColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Clock

data class ReceiptState(
    val stored: StoredReceipt,
    val products: Map<String, LocalDepositType>,
    val businessName: String?,
    /** Quantities changed by the seller; by default everything pending is refunded. */
    val selected: Map<Int, Int>,
    /** Amount refunded during this visit, or `null` until it is confirmed. */
    val handedOver: Cents?,
) {
    val receipt get() = stored.receipt
    val items: List<RefundedItem> = stored.receipt.pending.mapIndexedNotNull { i, pending ->
        minOf(selected[i] ?: pending, pending).takeIf { it > 0 }?.let { RefundedItem(i, it) }
    }
}

class ReceiptViewModel(
    private val id: String,
    private val repository: RoxyRepository,
    synchronizer: Synchronizer,
    val photos: Photos,
) : ViewModel() {
    private val selected = MutableStateFlow(emptyMap<Int, Int>())
    private val handedOver = MutableStateFlow<Cents?>(null)
    private var refunding = false

    val state = combine(
        repository.receipt(id), repository.catalog, synchronizer.account, selected, handedOver,
    ) { stored, catalog, account, selected, handedOver ->
        stored?.let {
            ReceiptState(it, catalog.associateBy { type -> type.id }, account?.businessName, selected, handedOver)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun select(line: Int, quantity: Int) {
        selected.value += line to quantity
    }

    /** [acceptExpired] is only `true` when the tapped button said so. */
    fun refund(acceptExpired: Boolean) {
        val current = state.value ?: return
        if (refunding || current.items.isEmpty()) return
        refunding = true
        viewModelScope.launch {
            val amount = current.receipt.amountOf(current.items)
            val result = repository.refund(id, current.items, acceptExpired)
            if (result == RefundResult.Done) handedOver.value = amount
            refunding = false
        }
    }
}

@Composable
private fun receiptViewModel(id: String) = roxyViewModel { ReceiptViewModel(id, it.repository, it.synchronizer, it.photos) }

@Composable
fun ReceiptScreen(id: String, onBack: () -> Unit, onReceive: () -> Unit) {
    val viewModel = receiptViewModel(id)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val current = state ?: return
    val receipt = current.receipt
    val refunded = receipt.status(Clock.System.now()) == ReceiptStatus.REFUNDED

    Scaffold(
        topBar = { TopBar("Comprobante", onBack) },
        bottomBar = {
            if (!refunded) BottomBar {
                SecondaryButton("Recibir envases", onReceive, Modifier.weight(1f))
                PrimaryButton(
                    "Enviar",
                    { scope.launch { share(context, receipt, current.businessName) } },
                    Modifier.weight(1f),
                    R.drawable.ic_share,
                )
            }
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (refunded) FullyRefunded(receipt) else CustomerCode(receipt)
            Spacer(Modifier.height(24.dp))
            ExpirationNotice(receipt)
            receipt.lines.forEachIndexed { i, line ->
                val pending = receipt.pending[i]
                ReceiptLineRow(line, current.products, viewModel.photos) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(line.subtotal.short(), style = MaterialTheme.typography.titleLarge)
                        if (!refunded && pending < line.quantity) Text(
                            if (pending == 0) "Devuelto" else missingText(pending),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (pending == 0) LocalRoxyColors.current.refunded
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            History(current.stored)
        }
    }
}

@Composable
private fun CustomerCode(receipt: Receipt) = Column(
    // Always white: not every scanner can read a QR on a dark background.
    Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(24.dp)).padding(20.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    val content = QrContent.encode(receipt.id)
    val qr = remember(content) { qrMatrix(content) }
    QrCode(qr, Modifier.size(208.dp).semantics { contentDescription = "Código QR del comprobante" })
    Spacer(Modifier.height(12.dp))
    Text(receipt.code.value, style = MaterialTheme.typography.headlineLarge, color = TicketInk)
}

@Composable
private fun FullyRefunded(receipt: Receipt) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    CheckMark()
    Spacer(Modifier.height(12.dp))
    Text("Todo devuelto", style = MaterialTheme.typography.headlineLarge)
    Text(receipt.code.value, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun CheckMark() = Box(
    Modifier.size(84.dp).background(LocalRoxyColors.current.refunded, CircleShape),
    Alignment.Center,
) {
    Icon(painterResource(R.drawable.ic_check), null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.background)
}

@Composable
private fun ExpirationNotice(receipt: Receipt) {
    val context = LocalContext.current
    val expiresAt = receipt.expiresAt ?: return
    when (receipt.status(Clock.System.now())) {
        ReceiptStatus.REFUNDED -> return
        ReceiptStatus.EXPIRED -> Text("Venció el ${expiresAt.date(context)}", color = MaterialTheme.colorScheme.error)
        ReceiptStatus.ACTIVE -> Text("Vence el ${expiresAt.date(context)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun ReceiptLineRow(
    line: ReceiptLine,
    products: Map<String, LocalDepositType>,
    photos: Photos,
    final: @Composable () -> Unit,
) {
    val type = products[line.depositTypeId.toString()]
    Row(
        Modifier.fillMaxWidth().padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ProductImage(type?.photoFile?.let(photos::file), type?.category ?: Category.OTHER, Modifier.size(48.dp))
        Column(Modifier.weight(1f)) {
            Text(line.name.keepUnitsTogether(), style = MaterialTheme.typography.titleMedium)
            Text(
                "${line.quantity} × ${line.amount.short()}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        final()
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun History(stored: StoredReceipt) {
    val context = LocalContext.current
    val receipt = stored.receipt
    Column(
        Modifier.fillMaxWidth().padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        Text("Cobrado el ${receipt.createdAt.dateTime(context)}", color = muted)
        receipt.refunds.forEach {
            Text(
                "Devueltos ${containersText(it.items.sumOf { p -> p.quantity })} (${receipt.amountOf(it.items).short()}) " +
                    "el ${it.refundedAt.dateTime(context)}",
                color = muted,
            )
        }
        stored.rejected.forEach {
            Text(
                "El ${it.refundedAt.dateTime(context)} entregaste ${receipt.amountOf(it.items).short()} en este " +
                    "teléfono, pero esos envases ya se habían devuelto en otro.",
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
fun RefundScreen(id: String, onBack: () -> Unit, onDone: () -> Unit) {
    val viewModel = receiptViewModel(id)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val current = state ?: return
    current.handedOver?.let {
        HandedOver(it, current.receipt, onDone)
        return
    }
    val context = LocalContext.current
    val receipt = current.receipt
    val status = receipt.status(Clock.System.now())
    val expired = status == ReceiptStatus.EXPIRED

    Scaffold(
        topBar = { TopBar("¿Qué envases regresa?", onBack) },
        bottomBar = {
            BottomBar {
                val amount = receipt.amountOf(current.items).short()
                PrimaryButton(
                    if (expired) "Aceptar vencido y devolver $amount" else "Devolver $amount",
                    { viewModel.refund(acceptExpired = expired) },
                    Modifier.weight(1f),
                    enabled = current.items.isNotEmpty(),
                )
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text(receipt.code.value, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (expired) Text(
                "Venció el ${receipt.expiresAt?.date(context)}. Tú decides si lo aceptas.",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 12.dp),
            )
            if (status == ReceiptStatus.REFUNDED) Text(
                "Este importe ya se devolvió completo.",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(top = 12.dp),
            )
            receipt.lines.forEachIndexed { i, line ->
                val pending = receipt.pending[i]
                ReceiptLineRow(line, current.products, viewModel.photos) {
                    if (pending == 0) {
                        Text("Devuelto", color = LocalRoxyColors.current.refunded)
                    } else {
                        val selected = current.items.firstOrNull { it.line == i }?.quantity ?: 0
                        QuantityStepper(selected, pending, line.name, { viewModel.select(i, it) })
                    }
                }
            }
            History(current.stored)
        }
    }
}

@Composable
private fun HandedOver(amount: Cents, receipt: Receipt, onDone: () -> Unit) = Scaffold(
    bottomBar = { BottomBar { PrimaryButton("Listo", onDone, Modifier.weight(1f)) } },
) { padding ->
    Column(
        Modifier.padding(padding).fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CheckMark()
        Spacer(Modifier.height(20.dp))
        Text(
            "Entrega ${amount.short()} al cliente",
            style = MaterialTheme.typography.displaySmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        val missing = receipt.pending.sum()
        Text(
            if (missing == 0) "Ya no quedan envases pendientes."
            else "Le falta regresar ${containersText(missing)} con el mismo código.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
