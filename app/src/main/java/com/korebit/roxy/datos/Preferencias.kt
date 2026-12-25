package com.korebit.roxy.datos

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class Tema { SISTEMA, CLARO, OSCURO }

/** El archivo queda fuera de las copias de seguridad (ver res/xml) porque contiene el token. */
val Context.almacenPreferencias: DataStore<Preferences> by preferencesDataStore("preferencias")

class Preferencias(private val almacen: DataStore<Preferences>) {
    val tema: Flow<Tema> = almacen.data.map { datos ->
        Tema.entries.firstOrNull { it.name == datos[TEMA] } ?: Tema.SISTEMA
    }

    val token: Flow<String?> = almacen.data.map { it[TOKEN] }

    suspend fun token(): String? = token.first()

    suspend fun cambiarTema(tema: Tema) {
        almacen.edit { it[TEMA] = tema.name }
    }

    suspend fun cambiarToken(token: String?) {
        almacen.edit { if (token == null) it.remove(TOKEN) else it[TOKEN] = token }
    }

    private companion object {
        val TEMA = stringPreferencesKey("tema")
        val TOKEN = stringPreferencesKey("token")
    }
}
