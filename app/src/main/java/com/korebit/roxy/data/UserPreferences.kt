package com.korebit.roxy.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** This file is excluded from backups (see res/xml) because it holds the token. */
val Context.preferencesStore: DataStore<Preferences> by preferencesDataStore("preferences")

class UserPreferences(private val store: DataStore<Preferences>) {
    val themeMode: Flow<ThemeMode> = store.data.map { data ->
        ThemeMode.entries.firstOrNull { it.name == data[THEME_MODE] } ?: ThemeMode.SYSTEM
    }

    val token: Flow<String?> = store.data.map { it[TOKEN] }

    suspend fun token(): String? = token.first()

    suspend fun setThemeMode(themeMode: ThemeMode) {
        store.edit { it[THEME_MODE] = themeMode.name }
    }

    suspend fun setToken(token: String?) {
        store.edit { if (token == null) it.remove(TOKEN) else it[TOKEN] = token }
    }

    private companion object {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val TOKEN = stringPreferencesKey("token")
    }
}
