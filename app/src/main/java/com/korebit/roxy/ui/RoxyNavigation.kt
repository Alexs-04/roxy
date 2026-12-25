package com.korebit.roxy.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.korebit.roxy.R
import kotlinx.serialization.Serializable

@Serializable internal data object ReceiptsRoute
@Serializable internal data object CatalogRoute
@Serializable internal data object SettingsRoute
@Serializable internal data object ChargeRoute
@Serializable internal data object ReceiveRoute
@Serializable internal data class ReceiptRoute(val id: String)
@Serializable internal data class RefundRoute(val id: String)
@Serializable internal data class EditRoute(val id: String?)
@Serializable internal data class AccountRoute(val isNew: Boolean)

@Composable
fun RoxyNavigation() {
    val nav = rememberNavController()
    NavHost(nav, startDestination = ReceiptsRoute) {
        composable<ReceiptsRoute> {
            WithTabs(nav, ReceiptsRoute) { padding ->
                HomeScreen(
                    onCharge = { nav.navigate(ChargeRoute) },
                    onReceive = { nav.navigate(ReceiveRoute) },
                    onOpen = { nav.navigate(ReceiptRoute(it)) },
                    padding = padding,
                )
            }
        }
        composable<CatalogRoute> {
            WithTabs(nav, CatalogRoute) { padding -> CatalogScreen({ nav.navigate(EditRoute(it)) }, padding) }
        }
        composable<SettingsRoute> {
            WithTabs(nav, SettingsRoute) { padding -> SettingsScreen({ nav.navigate(AccountRoute(it)) }, padding) }
        }
        composable<ChargeRoute> {
            ChargeScreen(
                onBack = nav::navigateUp,
                onNewDeposit = { nav.navigate(EditRoute(null)) },
                // Back from the receipt returns home, not to the already submitted form.
                onCharged = { nav.navigate(ReceiptRoute(it)) { popUpTo<ReceiptsRoute>() } },
            )
        }
        composable<ReceiveRoute> {
            ReceiveScreen(nav::navigateUp, { nav.navigate(RefundRoute(it)) { popUpTo<ReceiptsRoute>() } })
        }
        composable<ReceiptRoute> { entry ->
            val id = entry.toRoute<ReceiptRoute>().id
            ReceiptScreen(id, nav::navigateUp, { nav.navigate(RefundRoute(id)) })
        }
        composable<RefundRoute> { entry ->
            RefundScreen(
                entry.toRoute<RefundRoute>().id,
                onBack = nav::navigateUp,
                onDone = { nav.popBackStack<ReceiptsRoute>(inclusive = false) },
            )
        }
        composable<EditRoute> { EditScreen(it.toRoute<EditRoute>().id, nav::navigateUp) }
        composable<AccountRoute> { AccountScreen(it.toRoute<AccountRoute>().isNew, nav::navigateUp) }
    }
}

@Composable
private fun WithTabs(nav: NavController, current: Any, content: @Composable (PaddingValues) -> Unit) = Scaffold(
    bottomBar = {
        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
            listOf(
                Triple(ReceiptsRoute, "Cobros", R.drawable.ic_receipts),
                Triple(CatalogRoute, "Importes", R.drawable.ic_crate),
                Triple(SettingsRoute, "Ajustes", R.drawable.ic_settings),
            ).forEach { (route, text, icon) ->
                NavigationBarItem(
                    selected = route == current,
                    onClick = {
                        nav.navigate(route) {
                            popUpTo<ReceiptsRoute> { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    icon = { Icon(painterResource(icon), null) },
                    label = { Text(text) },
                )
            }
        }
    },
    content = content,
)
