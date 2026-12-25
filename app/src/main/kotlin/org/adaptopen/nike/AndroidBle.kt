package org.adaptopen.nike

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.*
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.adaptopen.nike.core.*
import java.lang.ref.WeakReference
import java.util.UUID

private val SERVICE: UUID = UUID.fromString("1A2328AF-3D0B-4B04-A2AA-973C239D3904")
private val CH_WRITE: UUID = UUID.fromString("226BAEA6-1543-40C2-8EAE-A69B02171B08")
private val CH_NOTIFY: UUID = UUID.fromString("30C4142F-B083-42CF-865A-D5B91801BCD7")
private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

@SuppressLint("MissingPermission")
class AndroidBle(private val app: Context) : BlePort {
    var activity = WeakReference<Activity>(null)
    private var scanCb: ScanCallback? = null
    private val adapter get() = (app.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter

    private fun needed(): Array<String> =
        if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    override fun hasPermissions() = needed().all { app.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    override fun requestPermissions() { activity.get()?.let { a -> a.runOnUiThread { a.requestPermissions(needed(), 1) } } }
    override fun isEnabled() = adapter?.isEnabled == true
    override fun requestEnable() {
        try { activity.get()?.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) } catch (_: Exception) {}
    }

    /** Lato dedotto dai dati del produttore, come fa l'app originale. */
    private fun sideOf(r: ScanResult): Side? {
        val md = r.scanRecord?.getManufacturerSpecificData(0x78) ?: return null
        if (md.size < 8) return null
        return if ((md[7].toInt() and 1) == 1) Side.RIGHT else Side.LEFT
    }

    override fun startScan(nikeOnly: Boolean, onFound: (Found) -> Unit, onFail: (Int) -> Unit): Boolean {
        val scanner = adapter?.bluetoothLeScanner ?: return false
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, r: ScanResult) =
                onFound(Found(r.device.address, r.device.name, r.rssi, sideOf(r)))
            override fun onScanFailed(errorCode: Int) = onFail(errorCode)
        }
        val filters = if (nikeOnly)
            listOf(ScanFilter.Builder().setManufacturerData(0x78, byteArrayOf(0xAF.toByte(), 0x28)).build())
        else emptyList()
        scanner.startScan(filters, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
        scanCb = cb
        return true
    }

    override fun stopScan() {
        val cb = scanCb ?: return
        try { adapter?.bluetoothLeScanner?.stopScan(cb) } catch (_: Exception) {}
        scanCb = null
    }

    override fun removeBond(address: String): Boolean = try {
        val d = adapter.getRemoteDevice(address)
        d.bondState == BluetoothDevice.BOND_NONE || d.javaClass.getMethod("removeBond").invoke(d) as? Boolean == true
    } catch (_: Exception) { false }

    override fun connect(address: String, label: String, listener: LinkListener, log: (String) -> Unit): BleLink? = try {
        GattLink(app, adapter.getRemoteDevice(address), label, listener, log).also { it.open() }
    } catch (e: Exception) {
        log(S.t("l_pair_error", label, e.message ?: ""))
        null
    }
}

@SuppressLint("MissingPermission")
private class GattLink(
    private val ctx: Context,
    private val device: BluetoothDevice,
    private val label: String,
    private val listener: LinkListener,
    private val log: (String) -> Unit
) : BleLink {
    private var gatt: BluetoothGatt? = null
    private var chWrite: BluetoothGattCharacteristic? = null
    private val writeMutex = Mutex()
    @Volatile private var writeDone: CompletableDeferred<Unit>? = null
    @Volatile private var closed = false
    private var receiver: BroadcastReceiver? = null
    private val main = Handler(Looper.getMainLooper())

    fun open() {
        gatt = device.connectGatt(ctx, false, callback, BluetoothDevice.TRANSPORT_LE)
    }

    private fun bondName(st: Int) = when (st) {
        BluetoothDevice.BOND_NONE -> S.t("bond_none")
        BluetoothDevice.BOND_BONDING -> S.t("bond_bonding")
        BluetoothDevice.BOND_BONDED -> S.t("bond_bonded")
        else -> "?$st"
    }

    private fun discover() {
        main.postDelayed({
            if (!closed) { log(S.t("l_discovering", label)); gatt?.discoverServices() }
        }, 600)
    }

    private fun fail() { if (!closed) listener.onClosed(true) }

    private fun registerBond() {
        if (receiver != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                @Suppress("DEPRECATION")
                val d: BluetoothDevice? = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                if (d?.address != device.address) return
                val st = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                val prev = i.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.ERROR)
                log(S.t("l_bond_change", label, bondName(prev), bondName(st)))
                if (st == BluetoothDevice.BOND_BONDED) discover()
                else if (st == BluetoothDevice.BOND_NONE && prev == BluetoothDevice.BOND_BONDING) {
                    log(S.t("l_bond_failed", label)); fail()
                }
            }
        }
        val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(r, filter, Context.RECEIVER_EXPORTED)
        else ctx.registerReceiver(r, filter)
        receiver = r
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (closed) return
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                log(S.t("l_connected", label, status, bondName(device.bondState)))
                registerBond()
                when (device.bondState) {
                    BluetoothDevice.BOND_BONDED -> discover()
                    BluetoothDevice.BOND_BONDING -> { listener.onBonding(); log(S.t("l_bonding_wait", label)) }
                    else -> {
                        listener.onBonding()
                        log(S.t("l_bonding_start", label))
                        log(S.t("l_bond_request", label, device.createBond()))
                    }
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                log(S.t("l_disconnected", label, status))
                listener.onClosed(false)
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val s = g.getService(SERVICE)
            if (s == null) { log(S.t("l_no_service", label, g.services.joinToString { it.uuid.toString() })); fail(); return }
            chWrite = s.getCharacteristic(CH_WRITE)
            val n = s.getCharacteristic(CH_NOTIFY)
            if (chWrite == null || n == null) { log(S.t("l_no_chars", label, chWrite != null, n != null)); fail(); return }
            g.setCharacteristicNotification(n, true)
            val d = n.getDescriptor(CCCD)
            if (d == null) { log(S.t("l_no_cccd", label)); fail(); return }
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            } else {
                @Suppress("DEPRECATION")
                run { d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE; g.writeDescriptor(d) }
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            log(S.t("l_notify_on", label, status))
            if (status != BluetoothGatt.GATT_SUCCESS) { log(S.t("l_notify_fail", label, status)); fail(); return }
            listener.onReady()
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) log(S.t("l_gatt_write", label, status))
            writeDone?.complete(Unit)
        }

        // Android 13+ chiama la variante con `value`, le versioni precedenti quella senza
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) c.value?.let { listener.onNotify(it.copyOf()) }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            listener.onNotify(value.copyOf())
        }
    }

    override suspend fun write(data: ByteArray): Boolean = writeMutex.withLock {
        val g = gatt ?: return@withLock false
        val ch = chWrite ?: return@withLock false
        val done = CompletableDeferred<Unit>()
        writeDone = done
        val type = if (ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0)
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        val ok = if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(ch, data, type) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            run { ch.writeType = type; ch.value = data; g.writeCharacteristic(ch) }
        }
        ok && withTimeoutOrNull(2000) { done.await() } != null
    }

    override fun close() {
        if (closed) return
        closed = true
        receiver?.let { try { ctx.unregisterReceiver(it) } catch (_: Exception) {} }
        receiver = null
        try { gatt?.disconnect(); gatt?.close() } catch (_: Exception) {}
        gatt = null
    }
}
