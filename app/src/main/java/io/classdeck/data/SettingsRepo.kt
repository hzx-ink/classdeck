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
 * API 配置。
 *
 * Key 只存在这台设备上，不上传、不内置。
 * 注意 allowBackup 已在清单里关掉，否则这个文件会进云备份。
 */
class SettingsRepo(private val context: Context) {

    private val KEY_API = stringPreferencesKey("api_config")

    /** 带 ignoreUnknownKeys：将来加字段再回滚版本时，旧版仍能读出配置而不是整段丢失 */
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val apiConfig: Flow<ApiConfig> = context.store.data.map { prefs ->
        val raw = prefs[KEY_API] ?: return@map ApiConfig()
        runCatching { json.decodeFromString(ApiConfig.serializer(), raw) }
            .getOrElse {
                // 解析失败时清掉这段坏数据，但不影响用户手填（下次保存会覆盖）
                ApiConfig()
            }
    }

    suspend fun apiConfigOnce(): ApiConfig = apiConfig.first()

    suspend fun saveApi(config: ApiConfig) {
        context.store.edit { it[KEY_API] = json.encodeToString(ApiConfig.serializer(), config) }
    }
}
