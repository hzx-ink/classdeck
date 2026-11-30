package io.openmaic.mobile

import android.content.Context
import android.content.SharedPreferences

/**
 * 只保存"连哪台服务器"这类设备级设置。课程、会话、媒体都在服务器上，
 * 这里不缓存任何教学内容。
 */
class Prefs(context: Context) {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("openmaic_mobile", Context.MODE_PRIVATE)

    var serverUrl: String?
        get() = sp.getString(KEY_SERVER, null)
        set(value) {
            sp.edit().apply {
                if (value.isNullOrBlank()) remove(KEY_SERVER) else putString(KEY_SERVER, value)
            }.apply()
        }

    var lastPath: String?
        get() = sp.getString(KEY_LAST_PATH, null)
        set(value) {
            sp.edit().putString(KEY_LAST_PATH, value).apply()
        }

    var acceptedCameraOnce: Boolean
        get() = sp.getBoolean(KEY_CAMERA_NUDGE, false)
        set(value) {
            sp.edit().putBoolean(KEY_CAMERA_NUDGE, value).apply()
        }

    private companion object {
        const val KEY_SERVER = "server_url"
        const val KEY_LAST_PATH = "last_path"
        const val KEY_CAMERA_NUDGE = "camera_nudge"
    }
}
