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
import com.korebit.roxy.data.Photos
import com.korebit.roxy.data.RoxyRepository
import com.korebit.roxy.data.amount
import com.korebit.roxy.shared.Category
import com.korebit.roxy.shared.Cents
import com.korebit.roxy.shared.FieldError
import com.korebit.roxy.shared.SaveDepositType
import com.korebit.roxy.ui.theme.LocalRoxyColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

class CatalogViewModel(repository: RoxyRepository, val photos: Photos) : ViewModel() {
    val products = repository.catalog.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

@Composable
fun CatalogScreen(
    onEdit: (String?) -> Unit,
    padding: PaddingValues,
    viewModel: CatalogViewModel = roxyViewModel { CatalogViewModel(it.repository, it.photos) },
) {
    val products by viewModel.products.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
        item {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Text("Tus importes", style = MaterialTheme.typography.headlineLarge)
                PrimaryButton("Nuevo importe", { onEdit(null) }, Modifier.fillMaxWidth(), R.drawable.ic_plus)
            }
        }
        items(products.sortedBy { !it.active }, key = { it.id }) { type ->
            Column(Modifier.animateItem().clickable { onEdit(type.id) }.padding(horizontal = 20.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProductImage(type.photoFile?.let(viewModel.photos::file), type.category, Modifier.size(60.dp))
                    Column(Modifier.weight(1f)) {
                        Text(type.name, style = MaterialTheme.typography.titleMedium)
                        if (!type.active) Text(
                            "Ya no lo cobras",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(type.amount.short(), style = MaterialTheme.typography.titleLarge)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

data class EditState(
    val name: String = "",
    val category: Category = Category.SODA,
    val pesos: String = "",
    val active: Boolean = true,
    /** A stored [File] or the bytes of a newly picked photo. */
    val photo: Any? = null,
    val saving: Boolean = false,
    val errors: List<FieldError> = emptyList(),
) {
    fun error(field: String) = errors.firstOrNull { it.field == field }?.message
}

/** Parses what is typed as a price: "10", "10.5", "1,250.00". `null` if it is not an amount. */
internal fun parsePesos(text: String): Cents? {
    val amount = text.trim().removePrefix("$").replace(",", "").toBigDecimalOrNull() ?: return null
    return runCatching { Cents(amount.movePointRight(2).longValueExact()) }.getOrNull()
}

class EditViewModel(private val id: String?, private val repository: RoxyRepository, private val photos: Photos) : ViewModel() {
    private val _state = MutableStateFlow(EditState())
    val state = _state.asStateFlow()

    init {
        if (id != null) viewModelScope.launch {
            val type = repository.type(id) ?: return@launch
            _state.value = EditState(
                name = type.name,
                category = type.category,
                pesos = type.amount.short().removePrefix("$"),
                active = type.active,
                photo = type.photoFile?.let(photos::file),
            )
        }
    }

    fun change(change: EditState.() -> EditState) = _state.update { it.change().copy(errors = emptyList()) }

    fun setPhoto(uri: Uri) {
        viewModelScope.launch {
            val photo = photos.prepare(uri)
            if (photo != null) change { copy(photo = photo) }
            else _state.update { it.copy(errors = listOf(FieldError("photo", "No se pudo abrir esa imagen. Prueba con otra."))) }
        }
    }

    fun save(onDone: () -> Unit) {
        val current = _state.value
        if (current.saving) return
        val amount = parsePesos(current.pesos)
        val data = SaveDepositType(current.name, current.category, amount ?: Cents(0), current.active)
        val errors = data.validate().map {
            if (it.field != "amount" || amount != null) it
            else it.copy(message = "Escribe el monto en pesos, por ejemplo 10 o 12.50")
        }
        _state.update { it.copy(errors = errors, saving = errors.isEmpty()) }
        if (errors.isEmpty()) viewModelScope.launch {
            repository.saveType(id, data, current.photo as? ByteArray)
            onDone()
        }
    }
}

@Composable
fun EditScreen(
    id: String?,
    onBack: () -> Unit,
    viewModel: EditViewModel = roxyViewModel { EditViewModel(id, it.repository, it.photos) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val cameraFile = File(context.cacheDir, "shared/camera.jpg")
    val pickPhoto = rememberLauncherForActivityResult(PickVisualMedia()) { it?.let(viewModel::setPhoto) }
    val takePhoto = rememberLauncherForActivityResult(TakePicture()) { taken ->
        if (taken) viewModel.setPhoto(Uri.fromFile(cameraFile))
    }

    Scaffold(
        topBar = { TopBar(if (id == null) "Nuevo importe" else "Editar importe", onBack) },
        bottomBar = {
            BottomBar {
                PrimaryButton("Guardar", { viewModel.save(onBack) }, Modifier.weight(1f), enabled = !state.saving)
            }
        },
        modifier = Modifier.imePadding(),
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(132.dp, 160.dp)
                        .background(LocalRoxyColors.current.slot, RoundedCornerShape(16.dp)).padding(10.dp),
                ) { ProductImage(state.photo, state.category, Modifier.fillMaxSize()) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton("Tomar foto", icon = R.drawable.ic_camera, onClick = {
                        cameraFile.parentFile?.mkdirs()
                        takePhoto.launch(
                            FileProvider.getUriForFile(context, "${context.packageName}.files", cameraFile),
                        )
                    })
                    SecondaryButton("Elegir foto", icon = R.drawable.ic_image, onClick = {
                        pickPhoto.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                    })
                }
            }
            state.error("photo")?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Category.entries.forEach { category ->
                    FilterChip(
                        selected = state.category == category,
                        onClick = { viewModel.change { copy(category = category) } },
                        label = { Text(category.text) },
                    )
                }
            }
            OutlinedTextField(
                value = state.name,
                onValueChange = { viewModel.change { copy(name = it) } },
                label = { Text("Producto") },
                placeholder = { Text("Envase Coca-Cola 2 L") },
                isError = state.error("name") != null,
                supportingText = state.error("name")?.let { { Text(it) } },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.pesos,
                onValueChange = { viewModel.change { copy(pesos = it) } },
                label = { Text("Importe") },
                prefix = { Text("$") },
                suffix = { Text("MXN") },
                isError = state.error("amount") != null,
                supportingText = { Text(state.error("amount") ?: "Los cobros ya hechos conservan su importe.") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            if (id != null) Row(
                Modifier.fillMaxWidth()
                    .toggleable(state.active, role = Role.Switch) { viewModel.change { copy(active = it) } }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Mostrar al cobrar", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(state.active, onCheckedChange = null)
            }
        }
    }
}

private val Category.text
    get() = when (this) {
        Category.SODA -> "Refresco"
        Category.BEER -> "Cerveza"
        Category.WATER -> "Garrafón"
        Category.OTHER -> "Otro"
    }
