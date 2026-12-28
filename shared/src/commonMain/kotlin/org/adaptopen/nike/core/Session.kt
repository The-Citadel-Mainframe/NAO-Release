package org.adaptopen.nike.core

import kotlin.concurrent.Volatile
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class BatteryInfo(val percent: Int, val millivolts: Int, val tempC: Double, val state: Int)

enum class LinkState { DISCONNECTED, CONNECTING, READY, AUTHENTICATING, AUTHENTICATED, FAILED }

const val DIR_TIGHTEN = 1
const val DIR_LOOSEN = 3

/**
 * Sessione con UNA scarpa: frammentazione, controllo di flusso, pairing, autenticazione e comandi.
 * Porting di ShoeLink 1.5. `dispatcher` deve eseguire un solo blocco alla volta.
 * Ogni istanza vale per una sola connessione: close() libera tutto.
 */
class ShoeSession(
    val address: String,
    val label: String,
    private val crypto: CryptoEngine,
    private val storage: Storage,
    dispatcher: CoroutineDispatcher,
    private val log: (String) -> Unit,
    private val onChange: () -> Unit,
    private val onLost: (ShoeSession) -> Unit = {}
) : LinkListener {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private var link: BleLink? = null

    @Volatile var state = LinkState.DISCONNECTED
        private set
    @Volatile var position: Int? = null
        private set
    @Volatile var battery: BatteryInfo? = null
        private set
    @Volatile private var closed = false

    /** La scarpa non accetta questo telefono: serve il reset, riprovare non basta. */
    @Volatile var refused = false
        private set
    /** Falso durante il pairing o dopo un rifiuto: riconnettersi disturberebbe il reset della scarpa. */
    @Volatile var canRetry = true
        private set
    /** La scarpa aspetta la pressione di un suo pulsante per confermare il pairing. */
    @Volatile var pressNow = false
        private set
    /** Android sta aspettando la conferma dell'accoppiamento. */
    @Volatile var bonding = false
        private set
    val linked get() = link != null
    val active get() = !closed && state != LinkState.DISCONNECTED && state != LinkState.FAILED

    private var sendSeq = 0
    private var windowBase = 0
    private val windowMoved = Channel<Unit>(Channel.CONFLATED)
    private var recvCount = 0
    private var resends = 0
    private var ackBase = 0
    private val gather = ArrayList<ByteArray>()
    private val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    private val pending = HashMap<Int, CompletableDeferred<Frame>>()
    private var sawNakWait = false
    private val commandMutex = Mutex()
    private var moveJob: Job? = null
    private var timeoutJob: Job? = null

    init {
        scope.launch { for (d in incoming) process(d) }
    }

    /** `waitMs`: attesa se la scarpa e' stata appena scollegata, per non riusare il vecchio canale. */
    fun start(port: BlePort, waitMs: Long = 0) {
        set(LinkState.CONNECTING)
        log(S.t("l_connecting", label))
        timeoutJob = scope.launch {
            delay(waitMs)
            link = port.connect(address, label, this@ShoeSession, log)
            if (link == null) { finish(LinkState.FAILED, true); return@launch }
            // il pairing Android richiede la conferma dell'utente: margine ampio
            delay(45_000)
            if (state == LinkState.CONNECTING) { log(S.t("l_conn_timeout", label)); finish(LinkState.FAILED, true) }
        }
    }

    /** Usato dai test per collegare un BLE finto. */
    fun attach(l: BleLink) { link = l; set(LinkState.CONNECTING) }

    private fun set(s: LinkState) { state = s; onChange() }

    private fun finish(end: LinkState, lost: Boolean) {
        if (closed) return
        closed = true
        if (lost && state == LinkState.AUTHENTICATED) log(S.t("l_link_stats", label, recvCount, ackBase, sendSeq, windowBase))
        pending.values.forEach { it.completeExceptionally(IllegalStateException(S.t("ex_disconnected"))) }
        pending.clear()
        link?.close()
        link = null
        set(end)
        scope.cancel()
        if (lost) onLost(this)
    }

    /** Chiusura chiesta dall'utente: nessuna riconnessione, vale anche a connessione in corso. */
    fun close() = finish(LinkState.DISCONNECTED, false)

    override fun onBonding() { bonding = true }

    override fun onReady() {
        bonding = false
        scope.launch {
            set(LinkState.READY)
            commandMutex.withLock { authenticate() }
        }
    }

    override fun onNotify(data: ByteArray) { incoming.trySend(data) }

    override fun onClosed(failed: Boolean) {
        scope.launch { finish(if (failed || refused) LinkState.FAILED else LinkState.DISCONNECTED, true) }
    }

    // ---------------------------------------------------------------- trasporto

    /**
     * Non si interrompe a meta' e il contatore avanza solo per cio' che e' stato scritto:
     * un numero saltato fa rifiutare alla scarpa tutti i messaggi successivi.
     */
    private suspend fun sendFrame(f: Frame) = withContext(NonCancellable) {
        for (frag in Transport.fragment(f.encode(), sendSeq)) {
            val l = link ?: error(S.t("ex_disconnected"))
            if (!l.write(frag)) error(S.t("ex_write_failed"))
            sendSeq = (sendSeq + 1) % 64
            val last = (frag[0].toInt() and 0x80) != 0
            // la conferma puo' arrivare prima della fine della scrittura: in quel caso la distanza e' 0
            if (!last && Transport.dist(windowBase, sendSeq) > 4) {
                withTimeoutOrNull(1500) { while (Transport.dist(windowBase, sendSeq) > 4) windowMoved.receive() }
            }
        }
    }

    private fun process(data: ByteArray) {
        if (data.isEmpty()) return
        recvCount++
        val h = data[0].toInt() and 0xFF
        if (h and 0x40 != 0) { // controllo di flusso
            val s = h and 0x3F
            val kind = if (data.size >= 2) data[1].toInt() else 0
            if (kind == 0) { windowBase = (s + 1) % 64; windowMoved.trySend(Unit) }
            else {
                log(S.t("l_resend", label, hex(data)))
                // contatori disallineati: solo una nuova connessione li azzera
                if (++resends >= 2) finish(LinkState.DISCONNECTED, true)
            }
            return
        }
        val seq = h and 0x3F
        val last = (h and 0x80) != 0
        gather.add(data.copyOfRange(1, data.size))
        if (recvCount > 1 && Transport.dist(ackBase, seq) == 1) {
            scope.launch { link?.write(byteArrayOf((0xC0 or seq).toByte(), 0)) }
            ackBase = (seq + 1) % 64
        }
        if (last) {
            val sink = ByteSink()
            gather.forEach { sink.write(it) }
            gather.clear()
            val msg = sink.toByteArray()
            val f = Frame.decode(msg)
            if (f == null) log(S.t("l_bad_msg", label, hex(msg))) else dispatch(f)
        }
    }

    private fun dispatch(f: Frame) {
        if (f.action == Action.EVENT) {
            when (f.type) {
                Op.EXCHANGE_PUBLIC_KEY -> { refused = false; pressNow = true; log(S.t("l_press_button", label)) }
                0x05 -> {
                    position = (Pb.firstInt(f.payload, 2) ?: 0L).toInt()
                    onChange()
                }
                else -> log(S.t("l_event", label, f.type, Pb.describe(f.payload)))
            }
            return
        }
        // 0x6F "di attesa" inviato durante START_AUTH_KEY_GENERATION: va ignorato
        if (f.type == Op.EXCHANGE_PUBLIC_KEY && Op.START_AUTH_KEY_GENERATION in pending &&
            Op.EXCHANGE_PUBLIC_KEY !in pending) {
            if (!sawNakWait) { sawNakWait = true; refused = true; log(S.t("l_nak_wait", label)) }
            return
        }
        pending[f.type]?.complete(f)
            ?: log(S.t("l_unexpected", label, f.type, f.action, Pb.describe(f.payload)))
    }

    private suspend fun request(
        type: Int, payload: ByteArray = ByteArray(0), timeoutMs: Long = 5000, action: Int = Action.REQUEST
    ): Frame {
        val d = CompletableDeferred<Frame>()
        pending[type] = d
        try {
            sendFrame(Frame(type, action, payload))
            return withTimeoutOrNull(timeoutMs) { d.await() } ?: error(S.t("ex_timeout", type))
        } finally {
            pending.remove(type)
        }
    }

    // ---------------------------------------------------------------- pairing

    private suspend fun pair(): ByteArray {
        sawNakWait = false
        pressNow = false
        canRetry = false
        log(S.t("l_pairing_start", label))
        val r1 = request(Op.START_AUTH_KEY_GENERATION, timeoutMs = 30_000)
        refused = r1.action == Action.NAK
        if (refused) error(S.t("ex_pair_refused"))
        val idx = (Pb.firstInt(r1.payload, 1) ?: 0L).toInt()
        if (idx !in 0..3) error(S.t("ex_dh_index", idx))
        log(S.t("l_dh_group", label, idx))
        val dh = Dh(idx, crypto)
        val r2 = request(Op.EXCHANGE_PUBLIC_KEY, Pb.bytes(1, dh.publicBytes), 33_000)
        if (r2.action == Action.NAK) error(S.t("ex_kx_refused"))
        val peer = Pb.firstBytes(r2.payload, 1) ?: error(S.t("ex_no_pubkey", hex(r2.payload)))
        return dh.authKey(peer)
    }

    private suspend fun doAuth(key: ByteArray): Boolean {
        val r = request(Op.START_AUTHENTICATION, Pb.bytes(1, crypto.random(16)), 8000)
        if (r.action == Action.NAK) return false
        val challenge = Pb.firstBytes(r.payload, 2) ?: error(S.t("ex_no_challenge", hex(r.payload)))
        val r2 = request(Op.AUTHENTICATION_CHALLENGE, Pb.bytes(1, crypto.aesEcb(challenge, key)), 8000)
        return r2.action != Action.NAK
    }

    private suspend fun authenticate() {
        try {
            timeoutJob?.cancel()
            set(LinkState.AUTHENTICATING)
            val stored = storage.get("key_$address")
            if (stored != null) {
                log(S.t("l_auth_stored", label))
                if (doAuth(unhex(stored))) { authenticated("l_authenticated"); return }
                log(S.t("l_stored_rejected", label))
                refused = true
                canRetry = false
                set(LinkState.FAILED); return
            }
            for (attempt in 1..2) {
                val key = pair()
                if (doAuth(key)) {
                    storage.put("key_$address", hex(key))
                    authenticated("l_pair_done"); return
                }
                log(S.t("l_auth_after_pair_fail", label, attempt))
            }
            set(LinkState.FAILED)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log(S.t("l_pair_error", label, e.message ?: ""))
            set(LinkState.FAILED)
        }
    }

    private fun authenticated(msg: String) {
        refused = false
        canRetry = true
        set(LinkState.AUTHENTICATED)
        log(S.t(msg, label))
        readFirmware()
        refresh()
    }

    // ---------------------------------------------------------------- comandi

    private fun command(name: String, block: suspend () -> Unit) {
        scope.launch {
            commandMutex.withLock {
                if (state != LinkState.AUTHENTICATED) { log(S.t("l_cmd_not_auth", label, name)); return@withLock }
                try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    log(S.t("l_cmd_error", label, name, e.message ?: ""))
                }
            }
        }
    }

    private fun send(name: String, type: Int, payload: ByteArray = ByteArray(0)) = command(name) {
        val r = request(type, payload)
        val a = listOf("REQ", "ACK", "NAK", "EVT").getOrElse(r.action) { "?" }
        log("$label $name -> $a ${Pb.describe(r.payload)}")
    }

    private suspend fun fetchPosition(): Int {
        val r = request(Op.SERVO_POSITION_GET, timeoutMs = 3000)
        val p = (Pb.firstInt(r.payload, 1) ?: 0L).toInt()
        position = p
        onChange()
        return p
    }

    fun readPosition(cb: (Int) -> Unit = {}) = command(S.t("c_position_q")) { cb(fetchPosition()) }

    fun readBattery() = command(S.t("c_battery")) {
        val p = request(Op.BATTERY_GET, timeoutMs = 3000).payload
        val tb = Pb.parse(p).firstOrNull { it.num == 3 && it.wire == 1 }?.bytes
        var bits = 0L
        tb?.let { for (i in 7 downTo 0) bits = (bits shl 8) or (it[i].toLong() and 0xFF) }
        battery = BatteryInfo(
            (Pb.firstInt(p, 4) ?: 0L).toInt(), (Pb.firstInt(p, 2) ?: 0L).toInt(),
            if (tb != null) Double.fromBits(bits) else Double.NaN, (Pb.firstInt(p, 5) ?: 0L).toInt()
        )
        onChange()
    }

    fun refresh() { readPosition(); readBattery() }

    /** Un tocco = un passo; tenendo premuto continua fino al limite. */
    fun startMove(direction: Int, onLimit: () -> Unit = {}) {
        if (state != LinkState.AUTHENTICATED) { log(S.t("l_not_ready", label)); return }
        if (moveJob?.isActive == true) return
        moving = true
        moveJob = scope.launch {
            commandMutex.withLock {
                var count = 0
                var steps = 0
                var unchanged = 0
                var lastSeen = position
                val from = position
                try {
                    while (moving && state == LinkState.AUTHENTICATED) {
                        request(Op.SERVO_MOVE, Pb.int32(1, direction), 2000)
                        count++
                        if (count == 1) {
                            var waited = 0
                            while (moving && waited < 280) { delay(20); waited += 20 }
                        } else {
                            delay(30)
                            val p = position
                            if (p == lastSeen) unchanged++ else { unchanged = 0; lastSeen = p }
                            if (unchanged >= 10) { log(S.t("l_limit", label)); onLimit(); break }
                        }
                        if (++steps > 800) break
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log(S.t("l_move_stopped", label, e.message ?: ""))
                } finally {
                    moving = false
                    // la posizione finale arriva poco dopo l'ultimo comando
                    scope.launch {
                        delay(500)
                        log(S.t("l_moved", label, S.t(if (direction == DIR_TIGHTEN) "tighten" else "loosen"), from, position))
                    }
                }
            }
        }
    }

    @Volatile private var moving = false
    fun stopMove() { moving = false }

    fun setPosition(v: Int) = send(S.t("c_position", v), Op.SERVO_POSITION_SET, Pb.uint32(1, v.toLong()))
    fun identify() = send(S.t("c_identify"), Op.IDENTIFY)
    fun serial() = send(S.t("c_serial"), Op.SERIAL_NUMBER_GET)
    fun getPreset() = send(S.t("c_preset_q"), Op.SERVO_PRESET_GET)
    fun getLed() = send(S.t("c_led_q"), Op.GET_LED_BASE)
    fun footSensor(on: Boolean) = send(S.t(if (on) "c_foot_on" else "c_foot_off"), Op.FOOT_SENSOR, Pb.bool(1, on))

    // ---------------------------------------------------------------- luci

    /** Versione del firmware, per esempio "1.4.1". Le due scarpe possono averne una diversa. */
    val firmware: String? get() = storage.get("fw_$address")

    private fun readFirmware() {
        scope.launch {
            commandMutex.withLock {
                try {
                    val r = request(Op.GET_BLE_FW, timeoutMs = 2000)
                    if (r.action != Action.ACK) return@withLock
                    val v = (1..3).joinToString(".") { (Pb.firstInt(r.payload, it) ?: 0L).toString() }
                    storage.put("fw_$address", v)
                    log(S.t("l_firmware", label, v))
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    log(S.t("l_cmd_error", label, "BLE fw", e.message ?: ""))
                }
            }
        }
    }

    /** Comando che accende la luce di questa scarpa: quello trovato dalla prova luci, altrimenti secondo il firmware. */
    var lightMethod: LightMethod
        get() = LightMethod.entries.firstOrNull { it.name == storage.get("light_$address") }
            ?: if (firmware?.startsWith("1.") == true) LightMethod.COLOR else LightMethod.BASE
        set(m) { storage.put("light_$address", m.name); log(S.t("l_light_method", label, m.name)) }

    /** Vero se la luce resta accesa da sola, senza ripetere il comando. */
    var lightHold: Boolean
        get() = storage.get("hold_$address") == "1"
        set(v) { storage.put("hold_$address", if (v) "1" else null); log(S.t("l_light_hold", label, v)) }

    // ultimo colore salvato nella scarpa in questa connessione, e quando
    private var slotColor: Rgb? = null
    private var slotAt = TimeSource.Monotonic.markNow()

    /**
     * Imposta il colore e aspetta le risposte. Non si interrompe a meta': un messaggio
     * lasciato a meta' bloccherebbe quelli dopo. Vero se la scarpa ha confermato almeno un comando.
     */
    suspend fun light(c: Rgb, method: LightMethod = lightMethod, logged: Boolean = false): Boolean {
        val ok = sendLight(c, method, method.frames(c), logged)
        if (ok && method.slot) { slotColor = c; slotAt = TimeSource.Monotonic.markNow() }
        return ok
    }

    /** Un passo di un effetto. I colori salvati nella scarpa si riscrivono al massimo ogni 10 secondi. */
    suspend fun lightStep(c: Rgb, first: Boolean) {
        val m = lightMethod
        val saved = slotColor
        when {
            !m.slot || first -> light(c, m, logged = first)
            c.off -> {}
            saved == null || (c != saved && slotAt.elapsedNow().inWholeSeconds >= 10) -> light(c, m)
            !lightHold -> sendLight(saved, m, m.show(saved), false)
        }
    }

    private suspend fun sendLight(c: Rgb, method: LightMethod, frames: List<Frame>, logged: Boolean): Boolean =
        withContext(NonCancellable) {
            commandMutex.withLock {
                if (state != LinkState.AUTHENTICATED) return@withLock false
                try {
                    var ok = false
                    val replies = frames.map { f ->
                        // un comando ignorato dalla scarpa non deve fermare gli altri
                        val r = try {
                            request(f.type, f.payload, if (f.action == Action.EVENT) 700 else 2000, f.action).action
                        } catch (e: Exception) {
                            if (state != LinkState.AUTHENTICATED) throw e
                            null
                        }
                        if (r == Action.ACK) ok = true
                        f.type.toString(16).uppercase() + ":" + (r?.let { listOf("REQ", "ACK", "NAK", "EVT")[it] } ?: "-")
                    }
                    if (logged || !ok) log(S.t("l_light", label, c, method.name, replies.joinToString(" ")))
                    ok
                } catch (e: Exception) {
                    log(S.t("l_cmd_error", label, "LED $c", e.message ?: ""))
                    false
                }
            }
        }

    /** Sola lettura: stato delle luci e versioni, per confrontare le due scarpe nel log. */
    suspend fun logLightInfo(short: Boolean = false) = commandMutex.withLock {
        val color = { i: Int -> Triple("LED color $i", Op.GET_COLOR, Pb.uint32(1, i.toLong())) }
        val base = Triple("LED base", Op.GET_LED_BASE, ByteArray(0))
        for ((name, type, payload) in if (short) listOf(base, color(4)) else listOf(
            base, Triple("LED intensity", Op.GET_LED_INTENSITY, ByteArray(0)),
            Triple("BLE fw", Op.GET_BLE_FW, ByteArray(0)), Triple("MCU fw", Op.GET_MCU_FW, ByteArray(0))
        ) + (0..7).map(color)) {
            if (state != LinkState.AUTHENTICATED) return@withLock
            try {
                val r = request(type, payload, 2000)
                log("$label $name -> ${listOf("REQ", "ACK", "NAK", "EVT")[r.action]} ${Pb.describe(r.payload)}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("$label $name -> ${e.message}")
            }
        }
    }

    fun raw(type: Int, payload: ByteArray) = send("RAW 0x" + type.toString(16), type, payload)
}
