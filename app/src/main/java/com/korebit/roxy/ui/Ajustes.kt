package com.korebit.roxy.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.korebit.roxy.Contenedor
import com.korebit.roxy.datos.CuentaActiva
import com.korebit.roxy.datos.ErrorServidor
import com.korebit.roxy.datos.EstadoSync
import com.korebit.roxy.datos.OtraCuentaException
import com.korebit.roxy.datos.Sincronizador
import com.korebit.roxy.datos.Tema
import com.korebit.roxy.shared.CodigoError
import com.korebit.roxy.shared.ErrorCampo
import com.korebit.roxy.shared.IniciarSesion
import com.korebit.roxy.shared.RegistrarVendedor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

class AjustesModelo(private val contenedor: Contenedor) : ViewModel() {
    private val sincronizador = contenedor.sincronizador
    private val alSuscribir = SharingStarted.WhileSubscribed(5_000)

    val hayServidor = contenedor.hayServidor
    val tema = contenedor.preferencias.tema.stateIn(viewModelScope, alSuscribir, Tema.SISTEMA)
    val cuenta = sincronizador.cuenta.stateIn(viewModelScope, alSuscribir, null)
    val porSubir = sincronizador.cambiosPorSubir.stateIn(viewModelScope, alSuscribir, 0)
    val sync = sincronizador.estado

    fun cambiarTema(tema: Tema) {
        viewModelScope.launch { contenedor.preferencias.cambiarTema(tema) }
    }

    fun sincronizar() = contenedor.sincronizarAhora()

    fun cerrarSesion() {
        viewModelScope.launch {
            sincronizador.cerrarSesion()
            contenedor.repositorio.sembrarCatalogo()
        }
    }
}

@Composable
fun PantallaAjustes(
    onCuenta: (nueva: Boolean) -> Unit,
    margenes: PaddingValues,
    modelo: AjustesModelo = modelo { AjustesModelo(it) },
) {
    val tema by modelo.tema.collectAsStateWithLifecycle()
    val cuenta by modelo.cuenta.collectAsStateWithLifecycle()
    val porSubir by modelo.porSubir.collectAsStateWithLifecycle()
    val sync by modelo.sync.collectAsStateWithLifecycle()
    var confirmarCierre by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(margenes).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Ajustes", style = MaterialTheme.typography.headlineLarge)
        Text("Apariencia", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 12.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val opciones = listOf(Tema.CLARO to "Claro", Tema.OSCURO to "Oscuro", Tema.SISTEMA to "Automático")
            opciones.forEachIndexed { i, (opcion, texto) ->
                SegmentedButton(
                    selected = tema == opcion,
                    onClick = { modelo.cambiarTema(opcion) },
                    shape = SegmentedButtonDefaults.itemShape(i, opciones.size),
                    icon = {},
                ) { Text(texto) }
            }
        }

        Text("Respaldo", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp))
        val actual = cuenta
        when {
            !modelo.hayServidor -> Text("Tus cobros se guardan en este teléfono.")
            actual == null -> {
                Text(
                    "Tus cobros solo están en este teléfono. Con una cuenta no los pierdes si se " +
                        "descompone y puedes usar varios teléfonos en la misma tienda.",
                )
                BotonPrincipal("Crear cuenta", { onCuenta(true) }, Modifier.fillMaxWidth())
                TextButton({ onCuenta(false) }, Modifier.fillMaxWidth()) { Text("Ya tengo cuenta") }
            }
            else -> {
                Text(actual.negocio, style = MaterialTheme.typography.titleMedium)
                Text(actual.correo, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    describir(actual, sync, porSubir),
                    color = if (actual.sesionVencida || sync is EstadoSync.Error) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                if (actual.sesionVencida) BotonPrincipal("Volver a entrar", { onCuenta(false) }, Modifier.fillMaxWidth())
                else BotonSecundario(
                    "Sincronizar ahora",
                    modelo::sincronizar,
                    Modifier.fillMaxWidth(),
                    activo = sync != EstadoSync.Sincronizando,
                )
                TextButton({ confirmarCierre = true }, Modifier.fillMaxWidth()) {
                    Text("Cerrar sesión", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (confirmarCierre) AlertDialog(
        onDismissRequest = { confirmarCierre = false },
        title = { Text("¿Cerrar sesión?") },
        text = {
            Text(
                if (porSubir > 0) "Hay ${cambios(porSubir)} sin subir que se perderán. Sincroniza antes de cerrar."
                else "Tus cobros se borrarán de este teléfono, pero seguirán en tu cuenta.",
            )
        },
        confirmButton = {
            TextButton({
                confirmarCierre = false
                modelo.cerrarSesion()
            }) { Text(if (porSubir > 0) "Cerrar y perderlos" else "Cerrar sesión", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton({ confirmarCierre = false }) { Text("Cancelar") } },
    )
}

private fun cambios(cantidad: Int) = if (cantidad == 1) "1 cambio" else "$cantidad cambios"

private fun describir(cuenta: CuentaActiva, sync: EstadoSync, porSubir: Int) = when {
    cuenta.sesionVencida -> "Tu sesión terminó. Tus cobros siguen en este teléfono."
    sync == EstadoSync.Sincronizando -> "Sincronizando…"
    sync is EstadoSync.Error -> sync.mensaje
    sync == EstadoSync.SinConexion && porSubir > 0 -> "Sin conexión. Hay ${cambios(porSubir)} por subir."
    sync == EstadoSync.SinConexion -> "Sin conexión."
    porSubir > 0 -> "Hay ${cambios(porSubir)} por subir."
    else -> "Todo está respaldado."
}

data class EstadoCuenta(
    val negocio: String = "",
    val correo: String = "",
    val enviando: Boolean = false,
    val errores: List<ErrorCampo> = emptyList(),
    val error: String? = null,
) {
    fun error(campo: String) = errores.firstOrNull { it.campo == campo }?.mensaje
}

class CuentaModelo(private val sincronizador: Sincronizador) : ViewModel() {
    private val _estado = MutableStateFlow(EstadoCuenta())
    val estado = _estado.asStateFlow()

    /** Aparte del estado: los campos de contraseña de Compose manejan su propio texto. */
    val contrasena = TextFieldState()

    fun cambiar(cambio: EstadoCuenta.() -> EstadoCuenta) =
        _estado.update { it.cambio().copy(errores = emptyList(), error = null) }

    fun enviar(nueva: Boolean, alTerminar: () -> Unit) {
        val actual = _estado.value
        if (actual.enviando) return
        val registro = RegistrarVendedor(actual.negocio, actual.correo, contrasena.text.toString())
        val errores = if (nueva) registro.validar().distinctBy { it.campo } else emptyList()
        _estado.update { it.copy(errores = errores, error = null, enviando = errores.isEmpty()) }
        if (errores.isNotEmpty()) return
        viewModelScope.launch {
            val fallo = try {
                if (nueva) sincronizador.registrar(registro)
                else sincronizador.iniciarSesion(IniciarSesion(actual.correo, registro.contrasena))
                null
            } catch (_: IOException) {
                "No hay conexión con el servidor. Inténtalo de nuevo."
            } catch (e: ErrorServidor) {
                if (e.codigo == CodigoError.CORREO_EN_USO) "Ya hay una cuenta con ese correo. Entra con ella."
                else e.message
            } catch (e: OtraCuentaException) {
                e.message
            }
            _estado.update { it.copy(enviando = false, error = fallo) }
            if (fallo == null) alTerminar()
        }
    }
}

@Composable
fun PantallaCuenta(
    nueva: Boolean,
    onAtras: () -> Unit,
    modelo: CuentaModelo = modelo { CuentaModelo(it.sincronizador) },
) {
    val estado by modelo.estado.collectAsStateWithLifecycle()
    Scaffold(
        topBar = { BarraSuperior(if (nueva) "Crear cuenta" else "Entrar a tu cuenta", onAtras) },
        bottomBar = {
            BarraInferior {
                BotonPrincipal(
                    if (nueva) "Crear cuenta" else "Entrar",
                    { modelo.enviar(nueva, onAtras) },
                    Modifier.weight(1f),
                    activo = !estado.enviando,
                )
            }
        },
        modifier = Modifier.imePadding(),
    ) { margenes ->
        Column(
            Modifier.padding(margenes).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (nueva) Campo("Nombre de tu tienda", estado.negocio, estado.error("negocio")) {
                modelo.cambiar { copy(negocio = it) }
            }
            Campo("Correo", estado.correo, estado.error("correo"), KeyboardType.Email) {
                modelo.cambiar { copy(correo = it) }
            }
            val errorContrasena = estado.error("contrasena")
            OutlinedSecureTextField(
                state = modelo.contrasena,
                label = { Text("Contraseña") },
                isError = errorContrasena != null,
                supportingText = errorContrasena?.let { { Text(it) } },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            estado.error?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}

@Composable
private fun Campo(
    etiqueta: String,
    valor: String,
    error: String?,
    teclado: KeyboardType = KeyboardType.Text,
    onCambio: (String) -> Unit,
) = OutlinedTextField(
    value = valor,
    onValueChange = onCambio,
    label = { Text(etiqueta) },
    isError = error != null,
    supportingText = error?.let { { Text(it) } },
    singleLine = true,
    shape = RoundedCornerShape(16.dp),
    keyboardOptions = KeyboardOptions(keyboardType = teclado),
    modifier = Modifier.fillMaxWidth(),
)
