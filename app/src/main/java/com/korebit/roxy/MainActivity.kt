package com.korebit.roxy

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.korebit.roxy.datos.Tema
import com.korebit.roxy.ui.Navegacion
import com.korebit.roxy.ui.theme.GestorDeImportesTheme

class MainActivity : ComponentActivity() {
    private val contenedor get() = (application as RoxyApp).contenedor

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val tema by contenedor.preferencias.tema.collectAsStateWithLifecycle(null)
            // Se espera a conocer el tema elegido para no parpadear del claro al oscuro.
            val oscuro = when (tema ?: return@setContent) {
                Tema.SISTEMA -> isSystemInDarkTheme()
                Tema.CLARO -> false
                Tema.OSCURO -> true
            }
            LaunchedEffect(oscuro) {
                val barras = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { oscuro }
                enableEdgeToEdge(barras, barras)
            }
            GestorDeImportesTheme(oscuro) { Navegacion() }
        }
    }

    override fun onStart() {
        super.onStart()
        contenedor.sincronizarAhora()
    }
}
