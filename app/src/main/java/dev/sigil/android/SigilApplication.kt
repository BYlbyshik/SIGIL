package dev.sigil.android

import android.app.Application
import android.util.Log
import dev.sigil.android.data.*
import org.opencv.android.OpenCVLoader

class SigilApplication : Application() {
    lateinit var repository: SigilRepository
    lateinit var settings: Settings
    lateinit var identity: AuthorIdentity
    var visionReady = false
    override fun onCreate() {
        super.onCreate()
        repository = SigilRepository(this); settings = Settings(this); identity = AuthorIdentity(this)
        visionReady = runCatching { OpenCVLoader.initLocal() }.getOrDefault(false)
        Log.i("SIGIL", "OpenCV ready=$visionReady; optical-format=1; envelope=1")
    }
}
