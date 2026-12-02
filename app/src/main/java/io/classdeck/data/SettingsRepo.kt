package io.classdeck.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

private val Context.store by preferencesDataStore(name = "classdeck")

/**
 * 本地设置：API 配置。Key 只存在这台设备上，不上传、不内置。
 */
class SettingsRepo(private val context: Context) {

    private val KEY_API = stringPreferencesKey("api_config")

    val apiConfig: Flow<ApiConfig> = context.store.data.map { prefs ->
        prefs[KEY_API]?.let { runCatching { Json.decodeFromString<ApiConfig>(it) }.getOrNull() }
            ?: ApiConfig()
    }

    suspend fun apiConfigOnce(): ApiConfig = apiConfig.first()

    suspend fun saveApi(config: ApiConfig) {
        context.store.edit { it[KEY_API] = Json.encodeToString(ApiConfig.serializer(), config) }
    }
}
