package org.adaptopen.nike

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import org.adaptopen.nike.ui.App
import java.lang.ref.WeakReference

class MainActivity : ComponentActivity() {
    private val nao get() = application as NaoApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        nao.ble.activity = WeakReference(this)
        val fromWidget = intent.hasExtra(PresetWidget.EXTRA_SLOT)
        val font = FontFamily(Font(R.font.vt323))
        setContent {
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                App(nao.controller, font, painterResource(R.drawable.citadel_logo), fromWidget) { enabled, onBack ->
                    BackHandler(enabled, onBack)
                }
            }
        }
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        val c = nao.controller
        if (!c.termsAccepted) return
        val slot = intent.getIntExtra(PresetWidget.EXTRA_SLOT, -1)
        if (slot in 0..2) c.applyPresetWhenReady(slot) else c.autoReconnect()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1 && nao.ble.hasPermissions() && nao.controller.ui.value.guide == null) nao.controller.scan(true)
    }

    override fun onResume() {
        super.onResume()
        nao.controller.resumeUpdate()
    }

    override fun onStop() {
        nao.controller.stopScan()
        super.onStop()
    }
}
