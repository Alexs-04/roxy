package com.korebit.roxy.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.korebit.roxy.R
import com.korebit.roxy.datos.Fotos
import com.korebit.roxy.datos.Repositorio
import com.korebit.roxy.datos.valor
import com.korebit.roxy.shared.Categoria
import com.korebit.roxy.shared.Centavos
import com.korebit.roxy.shared.ErrorCampo
import com.korebit.roxy.shared.GuardarTipoImporte
import com.korebit.roxy.ui.theme.LocalColoresRoxy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

class CatalogoModelo(repositorio: Repositorio, val fotos: Fotos) : ViewModel() {
    val productos = repositorio.catalogo.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

@Composable
fun PantallaCatalogo(
    onEditar: (String?) -> Unit,
    margenes: PaddingValues,
    modelo: CatalogoModelo = modelo { CatalogoModelo(it.repositorio, it.fotos) },
) {
    val productos by modelo.productos.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = margenes) {
        item {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Text("Tus importes", style = MaterialTheme.typography.headlineLarge)
                BotonPrincipal("Nuevo importe", { onEditar(null) }, Modifier.fillMaxWidth(), R.drawable.ic_mas)
            }
        }
        items(productos.sortedBy { !it.activo }, key = { it.id }) { tipo ->
            Column(Modifier.animateItem().clickable { onEditar(tipo.id) }.padding(horizontal = 20.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ImagenProducto(tipo.fotoArchivo?.let(modelo.fotos::archivo), tipo.categoria, Modifier.size(60.dp))
                    Column(Modifier.weight(1f)) {
                        Text(tipo.nombre, style = MaterialTheme.typography.titleMedium)
                        if (!tipo.activo) Text(
                            "Ya no lo cobras",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(tipo.valor.corto(), style = MaterialTheme.typography.titleLarge)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

data class EstadoEditar(
    val nombre: String = "",
    val categoria: Categoria = Categoria.REFRESCO,
    val pesos: String = "",
    val activo: Boolean = true,
    /** Un [File] ya guardado o los bytes de una foto recién elegida. */
    val foto: Any? = null,
    val guardando: Boolean = false,
    val errores: List<ErrorCampo> = emptyList(),
) {
    fun error(campo: String) = errores.firstOrNull { it.campo == campo }?.mensaje
}

/** Lee lo que se teclea en el precio: "10", "10.5", "1,250.00". `null` si no es un monto. */
internal fun leerPesos(texto: String): Centavos? {
    val monto = texto.trim().removePrefix("$").replace(",", "").toBigDecimalOrNull() ?: return null
    return runCatching { Centavos(monto.movePointRight(2).longValueExact()) }.getOrNull()
}

class EditarModelo(private val id: String?, private val repositorio: Repositorio, private val fotos: Fotos) : ViewModel() {
    private val _estado = MutableStateFlow(EstadoEditar())
    val estado = _estado.asStateFlow()

    init {
        if (id != null) viewModelScope.launch {
            val tipo = repositorio.tipo(id) ?: return@launch
            _estado.value = EstadoEditar(
                nombre = tipo.nombre,
                categoria = tipo.categoria,
                pesos = tipo.valor.corto().removePrefix("$"),
                activo = tipo.activo,
                foto = tipo.fotoArchivo?.let(fotos::archivo),
            )
        }
    }

    fun cambiar(cambio: EstadoEditar.() -> EstadoEditar) = _estado.update { it.cambio().copy(errores = emptyList()) }

    fun ponerFoto(uri: Uri) {
        viewModelScope.launch {
            val foto = fotos.preparar(uri)
            if (foto != null) cambiar { copy(foto = foto) }
            else _estado.update { it.copy(errores = listOf(ErrorCampo("foto", "No se pudo abrir esa imagen. Prueba con otra."))) }
        }
    }

    fun guardar(alTerminar: () -> Unit) {
        val actual = _estado.value
        if (actual.guardando) return
        val valor = leerPesos(actual.pesos)
        val datos = GuardarTipoImporte(actual.nombre, actual.categoria, valor ?: Centavos(0), actual.activo)
        val errores = datos.validar().map {
            if (it.campo == "valor" && valor == null) it.copy(mensaje = "Escribe el monto en pesos, por ejemplo 10 o 12.50") else it
        }
        _estado.update { it.copy(errores = errores, guardando = errores.isEmpty()) }
        if (errores.isEmpty()) viewModelScope.launch {
            repositorio.guardarTipo(id, datos, actual.foto as? ByteArray)
            alTerminar()
        }
    }
}

@Composable
fun PantallaEditar(
    id: String?,
    onAtras: () -> Unit,
    modelo: EditarModelo = modelo { EditarModelo(id, it.repositorio, it.fotos) },
) {
    val estado by modelo.estado.collectAsStateWithLifecycle()
    val contexto = LocalContext.current
    val archivoCamara = File(contexto.cacheDir, "compartir/camara.jpg")
    val elegir = rememberLauncherForActivityResult(PickVisualMedia()) { it?.let(modelo::ponerFoto) }
    val fotografiar = rememberLauncherForActivityResult(TakePicture()) { tomada ->
        if (tomada) modelo.ponerFoto(Uri.fromFile(archivoCamara))
    }

    Scaffold(
        topBar = { BarraSuperior(if (id == null) "Nuevo importe" else "Editar importe", onAtras) },
        bottomBar = {
            BarraInferior {
                BotonPrincipal("Guardar", { modelo.guardar(onAtras) }, Modifier.weight(1f), activo = !estado.guardando)
            }
        },
        modifier = Modifier.imePadding(),
    ) { margenes ->
        Column(
            Modifier.padding(margenes).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(132.dp, 160.dp)
                        .background(LocalColoresRoxy.current.hueco, RoundedCornerShape(16.dp)).padding(10.dp),
                ) { ImagenProducto(estado.foto, estado.categoria, Modifier.fillMaxSize()) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BotonSecundario("Tomar foto", icono = R.drawable.ic_camara, onClick = {
                        archivoCamara.parentFile?.mkdirs()
                        fotografiar.launch(
                            FileProvider.getUriForFile(contexto, "${contexto.packageName}.archivos", archivoCamara),
                        )
                    })
                    BotonSecundario("Elegir foto", icono = R.drawable.ic_imagen, onClick = {
                        elegir.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                    })
                }
            }
            estado.error("foto")?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Categoria.entries.forEach { categoria ->
                    FilterChip(
                        selected = estado.categoria == categoria,
                        onClick = { modelo.cambiar { copy(categoria = categoria) } },
                        label = { Text(categoria.texto) },
                    )
                }
            }
            OutlinedTextField(
                value = estado.nombre,
                onValueChange = { modelo.cambiar { copy(nombre = it) } },
                label = { Text("Producto") },
                placeholder = { Text("Envase Coca-Cola 2 L") },
                isError = estado.error("nombre") != null,
                supportingText = estado.error("nombre")?.let { { Text(it) } },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = estado.pesos,
                onValueChange = { modelo.cambiar { copy(pesos = it) } },
                label = { Text("Importe") },
                prefix = { Text("$") },
                suffix = { Text("MXN") },
                isError = estado.error("valor") != null,
                supportingText = { Text(estado.error("valor") ?: "Los cobros ya hechos conservan su importe.") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            if (id != null) Row(
                Modifier.fillMaxWidth()
                    .toggleable(estado.activo, role = Role.Switch) { modelo.cambiar { copy(activo = it) } }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Mostrar al cobrar", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(estado.activo, onCheckedChange = null)
            }
        }
    }
}

private val Categoria.texto
    get() = when (this) {
        Categoria.REFRESCO -> "Refresco"
        Categoria.CERVEZA -> "Cerveza"
        Categoria.AGUA -> "Garrafón"
        Categoria.OTRO -> "Otro"
    }
