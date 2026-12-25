package org.adaptopen.nike

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import androidx.core.content.FileProvider
import org.adaptopen.nike.core.CryptoEngine
import org.adaptopen.nike.core.Storage
import org.adaptopen.nike.core.SystemPort
import java.io.File
import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

class AndroidStorage(ctx: Context) : Storage {
    private val sp = ctx.getSharedPreferences("nao", Context.MODE_PRIVATE)
    override fun get(key: String): String? = sp.getString(key, null)
    override fun put(key: String, value: String?) {
        sp.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }
}

class AndroidCrypto : CryptoEngine {
    private fun unsigned(v: BigInteger): ByteArray {
        val b = v.toByteArray()
        return if (b.size > 1 && b[0].toInt() == 0) b.copyOfRange(1, b.size) else b
    }
    override fun modPow(base: ByteArray, exp: ByteArray, mod: ByteArray) =
        unsigned(BigInteger(1, base).modPow(BigInteger(1, exp), BigInteger(1, mod)))
    override fun md5(data: ByteArray): ByteArray = MessageDigest.getInstance("MD5").digest(data)
    override fun aesEcb(data: ByteArray, key: ByteArray): ByteArray {
        require(data.size % 16 == 0)
        val c = Cipher.getInstance("AES/ECB/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        return c.doFinal(data)
    }
    override fun random(n: Int) = ByteArray(n).also { SecureRandom().nextBytes(it) }
}

class AndroidSystem(private val app: Context, private val activity: () -> Activity?) : SystemPort {
    private val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val date = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())

    @Suppress("DEPRECATION")
    override fun vibrate(ms: Long) {
        val v = app.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    override fun openUrl(url: String) {
        try { app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Exception) {}
    }

    override fun copy(text: String) {
        (app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("log", text))
    }

    override fun share(text: String) {
        // come file: le app di messaggi tagliano i testi lunghi
        try {
            val f = File(app.cacheDir, "log/nao-log.txt")
            f.parentFile?.mkdirs()
            f.writeText(text)
            val uri = FileProvider.getUriForFile(app, app.packageName + ".files", f)
            val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            i.clipData = ClipData.newRawUri(null, uri)
            app.startActivity(Intent.createChooser(i, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {}
    }

    override fun openAppSettings() {
        val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.packageName))
        try { app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }

    override fun device() = Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE

    override fun lightsActive(on: Boolean) {
        val i = Intent(app, LightService::class.java)
        try {
            if (on) {
                // senza permesso l'effetto funziona lo stesso, ma la notifica non si vede
                if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                    activity()?.let { a -> a.runOnUiThread { a.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2) } }
                app.startForegroundService(i)
            } else if (LightService.running) app.stopService(i) // altrimenti si ferma da solo appena parte
        } catch (_: Exception) {}
    }

    @Synchronized
    override fun today(): String = date.format(Date())

    @Synchronized
    override fun timestamp(): String = time.format(Date())
    override fun languageIsItalian() = Locale.getDefault().language == "it"

    override fun presetsChanged() {
        val m = AppWidgetManager.getInstance(app)
        PresetWidget.render(app, m, m.getAppWidgetIds(ComponentName(app, PresetWidget::class.java)))
    }
}
