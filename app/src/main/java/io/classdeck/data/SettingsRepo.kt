package io.classdeck.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.store by preferencesDataStore(name = "classdeck")

/**
 * 只存"连哪台服务器"。模型、Key、生成参数全在 OpenMAIC 服务端配置，
 * App 不持有这些，也就没有泄露面。
 */
class SettingsRepo(private val context: Context) {

    private val KEY_SERVER = stringPreferencesKey("server_url")

    val serverUrl: Flow<String?> = context.store.data.map { it[KEY_SERVER] }

    suspend fun serverUrlOnce(): String? = serverUrl.first()

    suspend fun saveServer(url: String) {
        context.store.edit { it[KEY_SERVER] = url }
    }

    suspend fun clearServer() {
        context.store.edit { it.remove(KEY_SERVER) }
    }
}
