package io.classdeck

import android.app.Application
import io.classdeck.data.SettingsRepo
import io.classdeck.net.OpenMaicClient
import io.classdeck.net.PersistentCookieJar

class ClassDeckApp : Application() {

    lateinit var settings: SettingsRepo
        private set
    lateinit var cookies: PersistentCookieJar
        private set
    lateinit var client: OpenMaicClient
        private set

    override fun onCreate() {
        super.onCreate()
        settings = SettingsRepo(this)
        cookies = PersistentCookieJar(this)
        client = OpenMaicClient(cookies)
    }
}
