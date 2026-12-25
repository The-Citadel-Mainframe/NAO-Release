package org.adaptopen.nike

import android.app.Application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.adaptopen.nike.core.Controller

class NaoApp : Application() {
    lateinit var ble: AndroidBle
        private set
    lateinit var controller: Controller
        private set

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onCreate() {
        super.onCreate()
        ble = AndroidBle(this)
        controller = Controller(
            ble, AndroidSystem(this) { ble.activity.get() }, AndroidStorage(this), AndroidCrypto(), GitHubUpdater(this),
            Dispatchers.Default.limitedParallelism(1)
        )
    }
}
