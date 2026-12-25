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
import com.korebit.roxy.AppContainer
import com.korebit.roxy.data.ActiveAccount
import com.korebit.roxy.data.OtherAccountException
import com.korebit.roxy.data.ServerException
import com.korebit.roxy.data.SyncState
import com.korebit.roxy.data.Synchronizer
import com.korebit.roxy.data.ThemeMode
import com.korebit.roxy.shared.ErrorCode
import com.korebit.roxy.shared.FieldError
import com.korebit.roxy.shared.RegisterSeller
import com.korebit.roxy.shared.SignIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    private val synchronizer = container.synchronizer
    private val whileSubscribed = SharingStarted.WhileSubscribed(5_000)

    val hasServer = container.hasServer
    val themeMode = container.preferences.themeMode.stateIn(viewModelScope, whileSubscribed, ThemeMode.SYSTEM)
    val account = synchronizer.account.stateIn(viewModelScope, whileSubscribed, null)
    val needsUpload = synchronizer.pendingUploads.stateIn(viewModelScope, whileSubscribed, 0)
    val sync = synchronizer.state

    fun setThemeMode(themeMode: ThemeMode) {
        viewModelScope.launch { container.preferences.setThemeMode(themeMode) }
    }

    fun syncNow() = container.syncNow()

    fun signOut() {
        viewModelScope.launch {
            synchronizer.signOut()
            container.repository.seedCatalog()
        }
    }
}

@Composable
fun SettingsScreen(
    onAccount: (isNew: Boolean) -> Unit,
    padding: PaddingValues,
    viewModel: SettingsViewModel = roxyViewModel { SettingsViewModel(it) },
) {
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val account by viewModel.account.collectAsStateWithLifecycle()
    val needsUpload by viewModel.needsUpload.collectAsStateWithLifecycle()
    val sync by viewModel.sync.collectAsStateWithLifecycle()
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Ajustes", style = MaterialTheme.typography.headlineLarge)
        Text("Apariencia", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 12.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val options = listOf(ThemeMode.LIGHT to "Claro", ThemeMode.DARK to "Oscuro", ThemeMode.SYSTEM to "Automático")
            options.forEachIndexed { i, (option, text) ->
                SegmentedButton(
                    selected = themeMode == option,
                    onClick = { viewModel.setThemeMode(option) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    icon = {},
                ) { Text(text) }
            }
        }

        Text("Respaldo", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp))
        val current = account
        when {
            !viewModel.hasServer -> Text("Tus cobros se guardan en este teléfono.")
            current == null -> {
                Text(
                    "Tus cobros solo están en este teléfono. Con una cuenta no los pierdes si se " +
                        "descompone y puedes usar varios teléfonos en la misma tienda.",
                )
                PrimaryButton("Crear cuenta", { onAccount(true) }, Modifier.fillMaxWidth())
                TextButton({ onAccount(false) }, Modifier.fillMaxWidth()) { Text("Ya tengo cuenta") }
            }
            else -> {
                Text(current.businessName, style = MaterialTheme.typography.titleMedium)
                Text(current.email, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    describe(current, sync, needsUpload),
                    color = if (current.sessionExpired || sync is SyncState.Error) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                if (current.sessionExpired) PrimaryButton("Volver a entrar", { onAccount(false) }, Modifier.fillMaxWidth())
                else SecondaryButton(
                    "Sincronizar ahora",
                    viewModel::syncNow,
                    Modifier.fillMaxWidth(),
                    enabled = sync != SyncState.Syncing,
                )
                TextButton({ confirmSignOut = true }, Modifier.fillMaxWidth()) {
                    Text("Cerrar sesión", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (confirmSignOut) AlertDialog(
        onDismissRequest = { confirmSignOut = false },
        title = { Text("¿Cerrar sesión?") },
        text = {
            Text(
                if (needsUpload > 0) "Hay ${changesText(needsUpload)} sin subir que se perderán. Sincroniza antes de cerrar."
                else "Tus cobros se borrarán de este teléfono, pero seguirán en tu cuenta.",
            )
        },
        confirmButton = {
            TextButton({
                confirmSignOut = false
                viewModel.signOut()
            }) { Text(if (needsUpload > 0) "Cerrar y perderlos" else "Cerrar sesión", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton({ confirmSignOut = false }) { Text("Cancelar") } },
    )
}

private fun changesText(quantity: Int) = if (quantity == 1) "1 cambio" else "$quantity cambios"

private fun describe(account: ActiveAccount, sync: SyncState, needsUpload: Int) = when {
    account.sessionExpired -> "Tu sesión terminó. Tus cobros siguen en este teléfono."
    sync == SyncState.Syncing -> "Sincronizando…"
    sync is SyncState.Error -> sync.message
    sync == SyncState.Offline && needsUpload > 0 -> "Sin conexión. Hay ${changesText(needsUpload)} por subir."
    sync == SyncState.Offline -> "Sin conexión."
    needsUpload > 0 -> "Hay ${changesText(needsUpload)} por subir."
    else -> "Todo está respaldado."
}

data class AccountState(
    val businessName: String = "",
    val email: String = "",
    val sending: Boolean = false,
    val errors: List<FieldError> = emptyList(),
    val error: String? = null,
) {
    fun error(field: String) = errors.firstOrNull { it.field == field }?.message
}

class AccountViewModel(private val synchronizer: Synchronizer) : ViewModel() {
    private val _state = MutableStateFlow(AccountState())
    val state = _state.asStateFlow()

    /** Kept out of the state: Compose password fields manage their own text. */
    val password = TextFieldState()

    fun change(change: AccountState.() -> AccountState) =
        _state.update { it.change().copy(errors = emptyList(), error = null) }

    fun submit(isNew: Boolean, onDone: () -> Unit) {
        val current = _state.value
        if (current.sending) return
        val registration = RegisterSeller(current.businessName, current.email, password.text.toString())
        val errors = if (isNew) registration.validate().distinctBy { it.field } else emptyList()
        _state.update { it.copy(errors = errors, error = null, sending = errors.isEmpty()) }
        if (errors.isNotEmpty()) return
        viewModelScope.launch {
            val failure = try {
                if (isNew) synchronizer.register(registration)
                else synchronizer.signIn(SignIn(current.email, registration.password))
                null
            } catch (_: IOException) {
                "No hay conexión con el servidor. Inténtalo de nuevo."
            } catch (e: ServerException) {
                if (e.code == ErrorCode.EMAIL_IN_USE) "Ya hay una cuenta con ese correo. Entra con ella."
                else e.message
            } catch (e: OtherAccountException) {
                e.message
            }
            _state.update { it.copy(sending = false, error = failure) }
            if (failure == null) onDone()
        }
    }
}

@Composable
fun AccountScreen(
    isNew: Boolean,
    onBack: () -> Unit,
    viewModel: AccountViewModel = roxyViewModel { AccountViewModel(it.synchronizer) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = { TopBar(if (isNew) "Crear cuenta" else "Entrar a tu cuenta", onBack) },
        bottomBar = {
            BottomBar {
                PrimaryButton(
                    if (isNew) "Crear cuenta" else "Entrar",
                    { viewModel.submit(isNew, onBack) },
                    Modifier.weight(1f),
                    enabled = !state.sending,
                )
            }
        },
        modifier = Modifier.imePadding(),
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (isNew) Field("Nombre de tu tienda", state.businessName, state.error("businessName")) {
                viewModel.change { copy(businessName = it) }
            }
            Field("Correo", state.email, state.error("email"), KeyboardType.Email) {
                viewModel.change { copy(email = it) }
            }
            val passwordError = state.error("password")
            OutlinedSecureTextField(
                state = viewModel.password,
                label = { Text("Contraseña") },
                isError = passwordError != null,
                supportingText = passwordError?.let { { Text(it) } },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            state.error?.let {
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
private fun Field(
    label: String,
    value: String,
    error: String?,
    keyboardType: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit,
) = OutlinedTextField(
    value = value,
    onValueChange = onChange,
    label = { Text(label) },
    isError = error != null,
    supportingText = error?.let { { Text(it) } },
    singleLine = true,
    shape = RoundedCornerShape(16.dp),
    keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
    modifier = Modifier.fillMaxWidth(),
)
