package hk.nextbus.app

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import hk.nextbus.kernel.FAVOURITE_KEY_VERSION
import hk.nextbus.kernel.bumpRecent
import hk.nextbus.kernel.formatFavoriteRouteKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

internal val Context.preferences by preferencesDataStore(
    name = "preferences",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** The saved routes, as `poleId|routeId` keys, oldest first. */
class FavouriteStore(context: Context) {
    private val data = context.preferences

    val keys: Flow<List<String>> = data.data.map { it.saved() }.distinctUntilChanged()

    suspend fun toggle(poleId: String, routeId: String) {
        val key = formatFavoriteRouteKey(poleId, routeId)
        data.edit {
            val saved = it.saved()
            it[ROUTES] = Json.encodeToString(if (key in saved) saved - key else saved + key)
            it[KEY_VERSION] = FAVOURITE_KEY_VERSION
        }
    }

    suspend fun clear() {
        data.edit { it -= ROUTES }
    }

    private fun Preferences.saved(): List<String> = strings(ROUTES)

    private companion object {
        val ROUTES = stringPreferencesKey("favoriteRoutes")
        val KEY_VERSION = intPreferencesKey("favouriteKeyVersion")
    }
}

/** What the rider last opened from a search, newest first. */
class RecentStore(context: Context, name: String) {
    private val data = context.preferences
    private val key = stringPreferencesKey(name)

    val ids: Flow<List<String>> = data.data.map { it.strings(key) }.distinctUntilChanged()

    suspend fun add(id: String) {
        data.edit { it[key] = Json.encodeToString(bumpRecent(it.strings(key), id)) }
    }

    suspend fun clear() {
        data.edit { it -= key }
    }
}

private fun Preferences.strings(key: Preferences.Key<String>): List<String> =
    this[key]?.let { Json.decodeFromString<List<String>>(it) }.orEmpty()
