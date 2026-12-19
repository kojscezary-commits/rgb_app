package pl.mat.swiatlo

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import pl.mat.swiatlo.data.LightRepository
import pl.mat.swiatlo.data.SettingsStore

class SwiatloApp : Application() {
    /** Zakres życia całej aplikacji. Wszystko biegnie na wątku głównym, sieć w OkHttp/IO. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var store: SettingsStore
        private set
    lateinit var repo: LightRepository
        private set

    override fun onCreate() {
        super.onCreate()
        store = SettingsStore(this)
        repo = LightRepository(appScope, store)
        repo.start()
    }
}
