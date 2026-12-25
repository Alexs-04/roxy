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
import com.korebit.roxy.datos.EstadoSync
import com.korebit.roxy.datos.Repositorio
import com.korebit.roxy.datos.Sincronizador
import com.korebit.roxy.shared.CodigoComprobante
import com.korebit.roxy.shared.ContenidoQr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EstadoRecibir(val codigo: String = "", val buscando: Boolean = false, val error: String? = null)

class RecibirModelo(private val repositorio: Repositorio, private val sincronizador: Sincronizador) : ViewModel() {
    private val _estado = MutableStateFlow(EstadoRecibir())
    val estado = _estado.asStateFlow()

    fun escribir(codigo: String) = _estado.update { EstadoRecibir(codigo.uppercase()) }

    fun fallar(mensaje: String) = _estado.update { it.copy(buscando = false, error = mensaje) }

    fun buscar(texto: String, alEncontrar: (String) -> Unit) {
        if (_estado.value.buscando) return
        if (ContenidoQr.leer(texto) == null && CodigoComprobante.leer(texto) == null) {
            fallar("Ese código no es de un comprobante. Son 6 letras y números después de RX.")
            return
        }
        _estado.update { it.copy(buscando = true, error = null) }
        viewModelScope.launch {
            // Si no está aquí, quizá se cobró en otro teléfono hace un momento.
            val id = repositorio.buscar(texto) ?: run {
                val sync = sincronizador.sincronizar()
                repositorio.buscar(texto) ?: return@launch fallar(
                    if (sync == EstadoSync.SinConexion) "No está en este teléfono y no hay conexión para buscarlo en los demás."
                    else "No existe ningún cobro tuyo con ese código.",
                )
            }
            _estado.update { it.copy(buscando = false) }
            alEncontrar(id)
        }
    }
}

@Composable
fun PantallaRecibir(
    onAtras: () -> Unit,
    onEncontrado: (String) -> Unit,
    modelo: RecibirModelo = modelo { RecibirModelo(it.repositorio, it.sincronizador) },
) {
    val estado by modelo.estado.collectAsStateWithLifecycle()
    val contexto = LocalContext.current
    Scaffold(topBar = { BarraSuperior("Recibir envases", onAtras) }) { margenes ->
        Column(
            Modifier.padding(margenes).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            BotonPrincipal(
                "Escanear el QR del cliente",
                { escanear(contexto, { modelo.buscar(it, onEncontrado) }, modelo::fallar) },
                Modifier.fillMaxWidth(),
                R.drawable.ic_escanear,
                activo = !estado.buscando,
            )
            Text(
                "Si no trae el QR, escribe el código que te dicte.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
            OutlinedTextField(
                value = estado.codigo,
                onValueChange = modelo::escribir,
                label = { Text("Código") },
                placeholder = { Text("RX-7K4M2P") },
                supportingText = estado.error?.let { { Text(it) } },
                isError = estado.error != null,
                singleLine = true,
                textStyle = MaterialTheme.typography.headlineSmall,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Search,
                ),
                keyboardActions = KeyboardActions { modelo.buscar(estado.codigo, onEncontrado) },
                modifier = Modifier.fillMaxWidth(),
            )
            BotonSecundario(
                if (estado.buscando) "Buscando…" else "Buscar",
                { modelo.buscar(estado.codigo, onEncontrado) },
                Modifier.fillMaxWidth(),
                activo = estado.codigo.isNotBlank() && !estado.buscando,
            )
        }
    }
}

/** El escáner lo abre Google Play Services, así que la app no necesita permiso de cámara. */
private fun escanear(contexto: Context, alLeer: (String) -> Unit, alFallar: (String) -> Unit) {
    val opciones = GmsBarcodeScannerOptions.Builder()
        .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
        .enableAutoZoom()
        .build()
    GmsBarcodeScanning.getClient(contexto, opciones).startScan()
        .addOnSuccessListener { alLeer(it.rawValue.orEmpty()) }
        .addOnFailureListener { alFallar("El escáner no está disponible en este teléfono. Escribe el código.") }
}
