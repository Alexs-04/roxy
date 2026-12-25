package com.korebit.roxy.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.korebit.roxy.R
import com.korebit.roxy.data.RoxyRepository
import com.korebit.roxy.data.SyncState
import com.korebit.roxy.data.Synchronizer
import com.korebit.roxy.shared.QrContent
import com.korebit.roxy.shared.ReceiptCode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ReceiveState(val code: String = "", val searching: Boolean = false, val error: String? = null)

class ReceiveViewModel(private val repository: RoxyRepository, private val synchronizer: Synchronizer) : ViewModel() {
    private val _state = MutableStateFlow(ReceiveState())
    val state = _state.asStateFlow()

    fun typeCode(code: String) = _state.update { ReceiveState(code.uppercase()) }

    fun fail(message: String) = _state.update { it.copy(searching = false, error = message) }

    fun search(text: String, onFound: (String) -> Unit) {
        if (_state.value.searching) return
        if (QrContent.parse(text) == null && ReceiptCode.parse(text) == null) {
            fail("Ese código no es de un comprobante. Son 6 letras y números después de RX.")
            return
        }
        _state.update { it.copy(searching = true, error = null) }
        viewModelScope.launch {
            // If it is not here, it may have been charged on another phone a moment ago.
            val id = repository.search(text) ?: run {
                val sync = synchronizer.sync()
                repository.search(text) ?: return@launch fail(
                    if (sync == SyncState.Offline) "No está en este teléfono y no hay conexión para buscarlo en los demás."
                    else "No existe ningún cobro tuyo con ese código.",
                )
            }
            _state.update { it.copy(searching = false) }
            onFound(id)
        }
    }
}

@Composable
fun ReceiveScreen(
    onBack: () -> Unit,
    onFound: (String) -> Unit,
    viewModel: ReceiveViewModel = roxyViewModel { ReceiveViewModel(it.repository, it.synchronizer) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    Scaffold(topBar = { TopBar("Recibir envases", onBack) }) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            PrimaryButton(
                "Escanear el QR del cliente",
                { scan(context, { viewModel.search(it, onFound) }, viewModel::fail) },
                Modifier.fillMaxWidth(),
                R.drawable.ic_scan,
                enabled = !state.searching,
            )
            Text(
                "Si no trae el QR, escribe el código que te dicte.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
            OutlinedTextField(
                value = state.code,
                onValueChange = viewModel::typeCode,
                label = { Text("Código") },
                placeholder = { Text("RX-7K4M2P") },
                supportingText = state.error?.let { { Text(it) } },
                isError = state.error != null,
                singleLine = true,
                textStyle = MaterialTheme.typography.headlineSmall,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Search,
                ),
                keyboardActions = KeyboardActions { viewModel.search(state.code, onFound) },
                modifier = Modifier.fillMaxWidth(),
            )
            SecondaryButton(
                if (state.searching) "Buscando…" else "Buscar",
                { viewModel.search(state.code, onFound) },
                Modifier.fillMaxWidth(),
                enabled = state.code.isNotBlank() && !state.searching,
            )
        }
    }
}

/** Google Play Services runs the scanner, so the app needs no camera permission. */
private fun scan(context: Context, onRead: (String) -> Unit, onFailure: (String) -> Unit) {
    val options = GmsBarcodeScannerOptions.Builder()
        .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
        .enableAutoZoom()
        .build()
    GmsBarcodeScanning.getClient(context, options).startScan()
        .addOnSuccessListener { onRead(it.rawValue.orEmpty()) }
        .addOnFailureListener { onFailure("El escáner no está disponible en este teléfono. Escribe el código.") }
}
