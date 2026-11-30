package io.openmaic.mobile

import android.app.Application
import android.webkit.WebView

class MaicApp : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
    }

    companion object {
        lateinit var instance: MaicApp
            private set

        lateinit var prefs: Prefs
            private set

        /** 真机上的默认猜测地址；SetupActivity 会给出可编辑建议。 */
        const val DEFAULT_SERVER = "http://192.168.1.10:3000"

        /** 官方在线演示站，仅用于快速体验，不可作为持久配置。 */
        const val DEMO_SERVER = "https://open.maic.chat"
    }
}
