package dev.magnitude.android

import android.app.Application
import dev.magnitude.android.catalog.ModelDownloader
import dev.magnitude.android.engine.InferenceEngineManager
import java.io.File

class MagnitudeApplication : Application() {
    lateinit var engineManager: InferenceEngineManager
        private set
    lateinit var modelDownloader: ModelDownloader
        private set

    override fun onCreate() {
        super.onCreate()
        engineManager = InferenceEngineManager()
        val modelsDir = File(filesDir, "models")
        modelDownloader = ModelDownloader(modelsDir)
    }
}
