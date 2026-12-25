package org.adaptopen.nike.core

const val APP_VERSION = "2.0.2"
const val REPO_URL = "https://github.com/The-Citadel-Mainframe/NAO-Release"
const val LATEST_URL = "https://api.github.com/repos/The-Citadel-Mainframe/NAO-Release/releases/latest"
const val DISCORD_URL = "https://discord.gg/CBAVmcbUM5"

data class Release(val tag: String, val notes: String, val apkUrl: String)

sealed class UpdateState {
    data object Idle : UpdateState()
    data object Checking : UpdateState()
    data object UpToDate : UpdateState()
    data class Available(val release: Release) : UpdateState()
    data class Downloading(val percent: Int) : UpdateState()
    data object Confirm : UpdateState()
    data object NeedPermission : UpdateState()
    data class Error(val message: String) : UpdateState()
}

/** Confronta "v2.0.1" con "2.0.0". Parti mancanti = 0; suffissi ignorati. */
fun isNewer(remote: String, local: String): Boolean {
    fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V")
        .substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val a = parts(remote)
    val b = parts(local)
    for (i in 0 until maxOf(a.size, b.size)) {
        val d = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
        if (d != 0) return d > 0
    }
    return false
}

interface Updater {
    /** True se Android permette a NAO di installare app. */
    fun canInstall(): Boolean
    /** Ultima release pubblicata, oppure null se il repository non ne ha con un APK. */
    suspend fun latest(): Release?
    suspend fun install(release: Release, onState: (UpdateState) -> Unit)
}
