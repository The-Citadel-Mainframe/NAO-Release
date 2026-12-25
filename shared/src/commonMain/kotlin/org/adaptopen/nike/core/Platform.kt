package org.adaptopen.nike.core

/** Contratto tra il codice condiviso e la piattaforma (Android oggi, iOS nella 2.1.0). */
interface Storage {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}

/** Eventi di un collegamento BLE. Possono arrivare da qualunque thread. */
interface LinkListener {
    /** Il telefono sta chiedendo all'utente di accoppiare la scarpa. */
    fun onBonding() {}
    fun onReady()
    fun onNotify(data: ByteArray)
    fun onClosed(failed: Boolean)
}

interface BleLink {
    /** Scrive sulla caratteristica di comando e aspetta la conferma. */
    suspend fun write(data: ByteArray): Boolean
    fun close()
}

data class Found(val address: String, val name: String?, val rssi: Int, val side: Side?)

interface BlePort {
    fun hasPermissions(): Boolean
    fun requestPermissions()
    fun isEnabled(): Boolean
    /** Chiede al sistema di accendere il Bluetooth. */
    fun requestEnable()
    /** Restituisce false se la scansione non parte. */
    fun startScan(nikeOnly: Boolean, onFound: (Found) -> Unit, onFail: (Int) -> Unit): Boolean
    fun stopScan()
    /** Rimuove l'accoppiamento di sistema, anche a scarpa scollegata. True se non resta accoppiata. */
    fun removeBond(address: String): Boolean
    fun connect(address: String, label: String, listener: LinkListener, log: (String) -> Unit): BleLink?
}

enum class Side(val tag: String) { LEFT("SX"), RIGHT("DX") }

val BOTH: Set<Side> = Side.entries.toSet()

val Side.title: String get() = S.t(if (this == Side.LEFT) "side_left_title" else "side_right_title")
val Side.short: String get() = S.t(if (this == Side.LEFT) "side_left" else "side_right")
