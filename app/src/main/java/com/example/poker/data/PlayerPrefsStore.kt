package com.example.poker.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.pokerPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "lan_poker_prefs"
)

class PlayerPrefsStore(private val context: Context) {

    private val keyPlayerName = stringPreferencesKey("player_name")

    val playerNameFlow: Flow<String> = context.pokerPrefsDataStore.data.map { prefs ->
        prefs[keyPlayerName] ?: ""
    }

    suspend fun savePlayerName(name: String) {
        val clean = name.trim().take(20)
        if (clean.isEmpty()) return
        context.pokerPrefsDataStore.edit { prefs ->
            prefs[keyPlayerName] = clean
        }
    }
}
