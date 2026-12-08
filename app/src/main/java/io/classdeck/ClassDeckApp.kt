package io.classdeck

import android.app.Application
import io.classdeck.data.LibraryRepo
import io.classdeck.data.SettingsRepo
import io.classdeck.kb.MaterialIngestor

class ClassDeckApp : Application() {

    lateinit var library: LibraryRepo
        private set
    lateinit var settings: SettingsRepo
        private set
    lateinit var ingestor: MaterialIngestor
        private set

    override fun onCreate() {
        super.onCreate()
        library = LibraryRepo(this)
        settings = SettingsRepo(this)
        ingestor = MaterialIngestor(this, library)
    }
}
