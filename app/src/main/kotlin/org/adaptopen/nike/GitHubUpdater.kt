package org.adaptopen.nike

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.adaptopen.nike.core.LATEST_URL
import org.adaptopen.nike.core.Release
import org.adaptopen.nike.core.UpdateState
import org.adaptopen.nike.core.Updater
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Aggiornamenti dalle release di GitHub. Android verifica che la firma coincida con quella installata. */
class GitHubUpdater(private val app: Context) : Updater {
    private fun open(url: String): HttpURLConnection {
        require(url.startsWith("https://")) { "URL non HTTPS" }
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "NAO")
        }
    }

    override fun canInstall() = app.packageManager.canRequestPackageInstalls()

    override suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        val c = open(LATEST_URL)
        try {
            c.setRequestProperty("Accept", "application/vnd.github+json")
            if (c.responseCode == 404) return@withContext null
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            val json = JSONObject(c.inputStream.bufferedReader().readText())
            val assets = json.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.getString("name").endsWith(".apk", true) } ?: return@withContext null
            Release(json.getString("tag_name"), json.optString("body", ""), apk.getString("browser_download_url"))
        } finally {
            c.disconnect()
        }
    }

    override suspend fun install(release: Release, onState: (UpdateState) -> Unit): Unit = withContext(Dispatchers.IO) {
        if (!canInstall()) {
            app.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            onState(UpdateState.NeedPermission)
            return@withContext
        }
        val file = File(app.cacheDir, "update.apk")
        val c = open(release.apkUrl)
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            val total = c.contentLengthLong
            var done = 0L
            var shown = 0
            c.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val pct = if (total > 0) (done * 100 / total).toInt() else 0
                        if (pct != shown) { shown = pct; onState(UpdateState.Downloading(pct)) }
                    }
                }
            }
        } finally {
            c.disconnect()
        }
        val info = app.packageManager.getPackageArchiveInfo(file.path, 0)
        if (info?.packageName != app.packageName) error("APK non valido")

        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(app.packageName)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("nao.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pi = PendingIntent.getBroadcast(app, id, Intent(app, InstallReceiver::class.java), flags)
            onState(UpdateState.Confirm)
            session.commit(pi.intentSender)
        }
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val controller = (context.applicationContext as NaoApp).controller
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> {}
            else -> controller.updateResult(
                UpdateState.Error(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status")
            )
        }
    }
}
