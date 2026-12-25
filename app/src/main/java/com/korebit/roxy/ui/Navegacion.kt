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

@Serializable internal data object Cobros
@Serializable internal data object Importes
@Serializable internal data object Ajustes
@Serializable internal data object Cobrar
@Serializable internal data object Recibir
@Serializable internal data class Detalle(val id: String)
@Serializable internal data class Devolver(val id: String)
@Serializable internal data class Editar(val id: String?)
@Serializable internal data class Cuenta(val nueva: Boolean)

@Composable
fun Navegacion() {
    val nav = rememberNavController()
    NavHost(nav, startDestination = Cobros) {
        composable<Cobros> {
            ConPestanas(nav, Cobros) { margenes ->
                PantallaInicio({ nav.navigate(Cobrar) }, { nav.navigate(Recibir) }, { nav.navigate(Detalle(it)) }, margenes)
            }
        }
        composable<Importes> {
            ConPestanas(nav, Importes) { margenes -> PantallaCatalogo({ nav.navigate(Editar(it)) }, margenes) }
        }
        composable<Ajustes> {
            ConPestanas(nav, Ajustes) { margenes -> PantallaAjustes({ nav.navigate(Cuenta(it)) }, margenes) }
        }
        composable<Cobrar> {
            PantallaCobrar(
                onAtras = nav::navigateUp,
                onNuevoImporte = { nav.navigate(Editar(null)) },
                // Atrás desde el comprobante vuelve al inicio, no al formulario ya cobrado.
                onCobrado = { nav.navigate(Detalle(it)) { popUpTo<Cobros>() } },
            )
        }
        composable<Recibir> {
            PantallaRecibir(nav::navigateUp, { nav.navigate(Devolver(it)) { popUpTo<Cobros>() } })
        }
        composable<Detalle> { entrada ->
            val id = entrada.toRoute<Detalle>().id
            PantallaComprobante(id, nav::navigateUp, { nav.navigate(Devolver(id)) })
        }
        composable<Devolver> { entrada ->
            PantallaDevolver(
                entrada.toRoute<Devolver>().id,
                onAtras = nav::navigateUp,
                onListo = { nav.popBackStack<Cobros>(inclusive = false) },
            )
        }
        composable<Editar> { PantallaEditar(it.toRoute<Editar>().id, nav::navigateUp) }
        composable<Cuenta> { PantallaCuenta(it.toRoute<Cuenta>().nueva, nav::navigateUp) }
    }
}

@Composable
private fun ConPestanas(nav: NavController, actual: Any, contenido: @Composable (PaddingValues) -> Unit) = Scaffold(
    bottomBar = {
        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
            listOf(
                Triple(Cobros, "Cobros", R.drawable.ic_cobros),
                Triple(Importes, "Importes", R.drawable.ic_reja),
                Triple(Ajustes, "Ajustes", R.drawable.ic_ajustes),
            ).forEach { (ruta, texto, icono) ->
                NavigationBarItem(
                    selected = ruta == actual,
                    onClick = {
                        nav.navigate(ruta) {
                            popUpTo<Cobros> { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    icon = { Icon(painterResource(icono), null) },
                    label = { Text(texto) },
                )
            }
        }
    },
    content = contenido,
)
