package app.margin

import android.app.Application
import app.margin.tts.ReadAloud

class MarginApp : Application() {
    lateinit var settings: Settings
        private set

    /** One read-aloud engine for the process, shared by the UI and the playback service. */
    val readAloud: ReadAloud by lazy { ReadAloud(this, settings) }

    override fun onCreate() {
        super.onCreate()
        instance = this
        settings = Settings(this)
    }

    companion object {
        lateinit var instance: MarginApp
            private set
    }
}
