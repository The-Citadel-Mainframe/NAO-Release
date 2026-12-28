package org.adaptopen.nike.core

import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Servizi di piattaforma non legati al Bluetooth. */
interface SystemPort {
    fun vibrate(ms: Long)
    fun openUrl(url: String)
    fun copy(text: String)
    fun share(text: String)
    fun openAppSettings()
    /** Modello del telefono e versione del sistema, per il log inviato. */
    fun device(): String
    fun timestamp(): String
    fun languageIsItalian(): Boolean
    fun presetsChanged()
    /** Effetto luci attivo: tiene viva l'app a schermo spento e mostra la notifica con Stop. */
    fun lightsActive(on: Boolean)
    fun today(): String
}

data class Preset(val name: String, val position: Int?)

data class ShoeUi(
    val state: LinkState? = null,
    val position: Int? = null,
    val battery: BatteryInfo? = null,
    val fill: Float = 0f,
    val refused: Boolean = false
)

data class UiState(
    val lang: String = "en",
    val shoes: Map<Side, ShoeUi> = emptyMap(),
    val scanning: Boolean = false,
    val found: List<Found> = emptyList(),
    val log: String = "",
    val update: UpdateState = UpdateState.Idle,
    val lowBattery: Int = 20,
    val vibration: Boolean = true,
    val revision: Int = 0,
    val guide: GuideUi? = null,
    val light: LightUi? = null,
    val lightTest: LightTestUi? = null
) {
    fun shoe(s: Side) = shoes[s] ?: ShoeUi()
}

/** Logica dell'app, condivisa tra le piattaforme. */
class Controller(
    private val ble: BlePort,
    private val system: SystemPort,
    private val storage: Storage,
    private val crypto: CryptoEngine,
    private val updater: Updater,
    private val dispatcher: CoroutineDispatcher
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    @Volatile private var sessions: Map<Side, ShoeSession> = emptyMap()
    private val retries = HashMap<Side, Int>()
    private val warned = HashSet<Side>()
    private val movedFrom = HashMap<Side, Pair<Int, Int>>() // direzione, posizione iniziale
    private var scanJob: Job? = null
    private var guideJob: Job? = null
    private var pendingUpdate: Release? = null
    private var saveJob: Job? = null
    private var lightJob: Job? = null
    private var lightTestJob: Job? = null
    private val lightMutex = Mutex() // un solo effetto alla volta anche con tocchi ravvicinati

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    init {
        S.lang = storage.get("lang") ?: if (system.languageIsItalian()) "it" else "en"
        _ui.update {
            it.copy(
                // il log resta tra un avvio e l'altro
                log = (storage.get("log") ?: "") + "=== NAO $APP_VERSION, ${system.today()} ===\n",
                lang = S.lang,
                lowBattery = storage.get("low_battery")?.toIntOrNull() ?: 20,
                vibration = storage.get("vibration") != "0"
            )
        }
    }

    // ------------------------------------------------------------ impostazioni

    val langChosen get() = storage.get("lang") != null
    val termsAccepted get() = (storage.get("terms_version")?.toIntOrNull() ?: 0) >= TERMS_VERSION
    val starAsked get() = storage.get("star_asked") != null

    fun setLang(l: String) { storage.put("lang", l); S.lang = l; _ui.update { it.copy(lang = l, revision = it.revision + 1) } }
    fun acceptTerms() { storage.put("terms_version", TERMS_VERSION.toString()); bump() }
    fun starDone() { storage.put("star_asked", "1"); bump() }
    fun setVibration(on: Boolean) { storage.put("vibration", if (on) "1" else "0"); _ui.update { it.copy(vibration = on) } }
    fun setLowBattery(v: Int) { storage.put("low_battery", v.toString()); warned.clear(); _ui.update { it.copy(lowBattery = v) } }
    private fun bump() = _ui.update { it.copy(revision = it.revision + 1) }
    fun open(url: String) = system.openUrl(url)
    fun copyLog() { system.copy(_ui.value.log); log(S.t("log_copied")) }
    /** Apre la condivisione di Android con log, versione e telefono. */
    fun shareLog() = system.share("NAO $APP_VERSION\n${system.device()}\n\n${_ui.value.log}")
    fun buzz(ms: Long = 25) { if (_ui.value.vibration) system.vibrate(ms) }

    fun log(msg: String) {
        _ui.update {
            val t = it.log + system.timestamp() + " " + msg + "\n"
            it.copy(log = if (t.length > 30_000) t.takeLast(24_000) else t)
        }
        if (saveJob?.isActive != true) saveJob = scope.launch { delay(2000); storage.put("log", _ui.value.log) }
    }

    // ------------------------------------------------------------ scansione e connessioni

    fun scan(nikeOnly: Boolean) {
        if (!ble.hasPermissions()) { ble.requestPermissions(); return }
        if (!ble.isEnabled()) { log(S.t("bt_off")); return }
        stopScan()
        _ui.update { it.copy(found = emptyList()) }
        val found = LinkedHashMap<String, Found>()
        var dirty = false
        val started = ble.startScan(nikeOnly, { f ->
            scope.launch {
                if (!nikeOnly && f.name == null) return@launch
                if (f.address !in found) {
                    dirty = true
                    log(S.t("l_found", f.name ?: "?", f.address.takeLast(5), f.side?.tag ?: "?", f.rssi))
                }
                found[f.address] = f
            }
        }, { code -> log(S.t("scan_failed", code)) })
        if (!started) { log(S.t("scanner_na")); return }
        _ui.update { it.copy(scanning = true) }
        log(S.t("scan_started", nikeOnly))
        // la lista si aggiorna al massimo ogni 700 ms; la scansione termina dopo 15 s
        scanJob = scope.launch {
            repeat(22) {
                delay(700)
                if (dirty) { dirty = false; _ui.update { s -> s.copy(found = found.values.toList()) } }
            }
            stopScan()
        }
    }

    fun stopScan() {
        if (!_ui.value.scanning) return
        scanJob?.cancel()
        ble.stopScan()
        _ui.update { it.copy(scanning = false) }
        log(S.t("scan_stopped"))
    }

    fun connect(address: String, side: Side) {
        stopScan()
        scope.launch {
            val cur = sessions[side]
            if (cur?.address == address && cur.active) { log(S.t("l_already", cur.label)); return@launch }
            retries[side] = 0
            open(address, side)
        }
    }

    // ------------------------------------------------------------ collegamento guidato

    private val guide = Guide(object : GuideHost {
        override val ble get() = this@Controller.ble
        override fun showGuide(ui: GuideUi?) {
            val old = _ui.value.guide
            if (ui != null && (old?.step != ui.step || old.side != ui.side)) log(S.t("l_guide", ui.step.name, ui.side.tag))
            _ui.update { it.copy(guide = ui) }
        }
        override fun ready(side: Side) = sessions[side]?.state == LinkState.AUTHENTICATED
        override suspend fun find(side: Side): String? {
            scan(true)
            while (_ui.value.scanning) {
                val best = _ui.value.found.filter { it.side == side }.maxByOrNull { it.rssi }
                if (best != null) { stopScan(); return best.address }
                delay(200)
            }
            return null
        }
        override fun openSession(address: String, side: Side): ShoeSession { open(address, side); return sessions.getValue(side) }
        override fun forgetNow(side: Side) = this@Controller.forgetNow(side)
        override fun openAppSettings() = system.openAppSettings()
        override fun buzz(ms: Long) = this@Controller.buzz(ms)
    })

    /** `resetSide`: scarpa che ha rifiutato il pairing, da resettare per prima. */
    fun startGuide(resetSide: Side? = null) {
        scope.launch {
            guideJob?.cancel()
            guideJob = scope.launch {
                guide.run(resetSide)
                _ui.update { it.copy(guide = null) }
                log(S.t("l_guide_end"))
            }
        }
    }

    fun guideTap(t: GuideTap) { log(S.t("l_guide_tap", t.name)); guide.tap(t) }

    fun stopGuide() {
        scope.launch {
            val side = _ui.value.guide?.side
            guideJob?.cancel()
            stopScan()
            _ui.update { it.copy(guide = null) }
            log(S.t("l_guide_end"))
            side?.let { sessions[it] }?.takeIf { it.active && it.state != LinkState.AUTHENTICATED }?.close()
        }
    }

    /** Riconnette le ultime scarpe usate. */
    fun autoReconnect() {
        if (!ble.hasPermissions() || !ble.isEnabled()) return
        scope.launch {
            for (side in Side.entries) {
                val a = storage.get("last_${side.name}") ?: continue
                val cur = sessions[side]?.state
                if (cur == null || cur == LinkState.DISCONNECTED || cur == LinkState.FAILED) { retries[side] = 0; open(a, side) }
            }
        }
    }

    private fun open(address: String, side: Side) {
        val other = Side.entries.first { it != side }
        val busy = sessions.values.any { it.address == address && it.linked }
        sessions[side]?.close()
        if (sessions[other]?.address == address) {
            sessions[other]?.close(); sessions = sessions - other; storage.put("last_${other.name}", null)
        }
        val s = ShoeSession(address, label(side, address), crypto, storage, dispatcher, ::log,
            { publish() }, { lost ->
                // durante la guida e' lei a decidere se riprovare
                if (lost.canRetry && _ui.value.guide?.side != side) scope.launch { retry(side, lost) }
            })
        sessions = sessions + (side to s)
        s.start(ble, if (busy) 1000 else 0)
    }

    private fun label(side: Side, address: String) = side.tag + " " + address.takeLast(5)

    private suspend fun retry(side: Side, lost: ShoeSession) {
        val n = (retries[side] ?: 0) + 1
        if (n > 3) return
        retries[side] = n
        delay(3000L * n)
        if (sessions[side] !== lost) return
        log(S.t("l_retry", lost.label, n))
        open(lost.address, side)
    }

    fun disconnect(side: Side) {
        scope.launch {
            sessions[side]?.close()
            sessions = sessions - side
            storage.put("last_${side.name}", null)
            publish()
        }
    }

    /** Cancella chiave e accoppiamento Android, anche a scarpa scollegata. Ferma le riconnessioni. */
    fun forget(side: Side) { scope.launch { forgetNow(side) } }

    private fun forgetNow(side: Side) {
        val address = sessions[side]?.address ?: storage.get("last_${side.name}")
        if (address == null) { log(S.t("no_shoe")); return }
        sessions[side]?.close()
        sessions = sessions - side
        storage.put("last_${side.name}", null)
        storage.put("key_$address", null)
        log(S.t("l_key_forgotten", label(side, address)))
        log(S.t(if (ble.removeBond(address)) "l_removebond_ok" else "l_removebond_fail", label(side, address)))
        publish()
    }

    private fun publish() {
        scope.launch {
            val shoes = sessions.mapValues { (side, s) ->
                if (s.state == LinkState.AUTHENTICATED) {
                    storage.put("last_${side.name}", s.address)
                    retries[side] = 0
                }
                s.position?.let { learn(side, it) }
                s.battery?.let { b ->
                    if (b.percent <= _ui.value.lowBattery && warned.add(side)) {
                        log(S.t("low_bat_now", s.label, b.percent)); buzz(400)
                    } else if (b.percent > _ui.value.lowBattery) warned.remove(side)
                }
                ShoeUi(s.state, s.position, s.battery, fill(side, s.position),
                    s.refused && s.state == LinkState.FAILED)
            }
            _ui.update { it.copy(shoes = shoes) }
        }
    }

    // ------------------------------------------------------------ disegno dei lacci

    /**
     * L'intervallo delle posizioni non e' noto: si impara il massimo visto e il verso
     * (se stringendo il numero sale o scende) dai movimenti dell'utente.
     */
    private fun learn(side: Side, p: Int) {
        if (p > (storage.get("max_${side.name}")?.toIntOrNull() ?: 0)) storage.put("max_${side.name}", p.toString())
        movedFrom[side]?.let { (dir, from) ->
            if (p != from) {
                val up = (p > from) == (dir == DIR_TIGHTEN)
                storage.put("sign_${side.name}", if (up) "1" else "-1")
                movedFrom.remove(side)
            }
        }
    }

    private fun fill(side: Side, p: Int?): Float {
        val max = storage.get("max_${side.name}")?.toIntOrNull() ?: 0
        if (p == null || max <= 0) return 0f
        val f = (p.toFloat() / max).coerceIn(0f, 1f)
        return if (storage.get("sign_${side.name}") == "-1") 1f - f else f
    }

    // ------------------------------------------------------------ comandi (una o entrambe)

    fun ready(sides: Set<Side>): List<Pair<Side, ShoeSession>> = sides.mapNotNull { side ->
        val s = sessions[side]?.takeIf { it.state == LinkState.AUTHENTICATED }
        if (s == null) { log(S.t("not_ready_log", side.short)); null } else side to s
    }

    fun each(sides: Set<Side>, block: (ShoeSession) -> Unit) = ready(sides).forEach { block(it.second) }

    fun startMove(sides: Set<Side>, direction: Int) {
        buzz()
        ready(sides).forEach { (side, s) ->
            s.position?.let { movedFrom[side] = direction to it }
            s.startMove(direction) { buzz(120) }
        }
    }

    fun stopMove(sides: Set<Side>) { sides.forEach { sessions[it]?.stopMove() } }

    fun preset(side: Side, slot: Int) = Preset(
        storage.get("${side.tag}_name_$slot") ?: S.t("preset_default", slot + 1),
        storage.get("${side.tag}_pos_$slot")?.toIntOrNull()
    )

    private fun presetsDone() { bump(); system.presetsChanged() }

    fun applyPreset(sides: Set<Side>, slot: Int): Boolean {
        var done = false
        ready(sides).forEach { (side, s) ->
            preset(side, slot).position?.let { s.setPosition(it); done = true }
        }
        if (done) buzz()
        return done
    }

    fun savePreset(sides: Set<Side>, slot: Int) {
        ready(sides).forEach { (side, s) ->
            s.readPosition { pos -> storage.put("${side.tag}_pos_$slot", pos.toString()); buzz(); presetsDone() }
        }
    }

    fun clearPreset(sides: Set<Side>, slot: Int) {
        sides.forEach { storage.put("${it.tag}_pos_$slot", null) }
        presetsDone()
    }

    fun renamePreset(sides: Set<Side>, slot: Int, name: String) {
        val n = name.trim().take(20).ifEmpty { null }
        sides.forEach { storage.put("${it.tag}_name_$slot", n) }
        presetsDone()
    }

    /** Dal widget: riconnette se serve, aspetta fino a 20 s e applica il preset alle scarpe pronte. */
    fun applyPresetWhenReady(slot: Int) {
        autoReconnect()
        scope.launch {
            val wanted = Side.entries.filter { storage.get("last_${it.name}") != null || sessions[it] != null }.toSet()
            if (wanted.isEmpty()) return@launch
            var waited = 0
            while (waited < 20_000 && wanted.any { sessions[it]?.state != LinkState.AUTHENTICATED }) {
                delay(250); waited += 250
            }
            applyPreset(wanted, slot)
        }
    }

    // ------------------------------------------------------------ luci

    /** Avvia o cambia l'effetto. Resta attivo finche' non si spegne, anche a schermo spento. */
    fun startLight(l: LightUi) {
        scope.launch { lightMutex.withLock {
            if (ready(l.sides).isEmpty()) return@withLock
            val old = _ui.value.light
            lightJob?.cancelAndJoin()
            // le scarpe uscite dall'effetto si spengono
            old?.sides?.minus(l.sides)?.forEach { sessions[it]?.light(Rgb.OFF) }
            log(S.t("l_effect", l.mode.name, l.color, l.speed, l.sides.joinToString(" ") { it.tag }))
            _ui.update { it.copy(light = l) }
            if (old == null) system.lightsActive(true)
            lightJob = scope.launch { runLight(l) }
        } }
    }

    private suspend fun runLight(l: LightUi) {
        var n = 0
        var missing = 0L
        var sinceBattery = 0L
        while (true) {
            val (color, hold) = l.step(n)
            val on = l.sides.mapNotNull { sessions[it] }.filter { it.state == LinkState.AUTHENTICATED }
            if (on.any { s -> s.battery?.let { it.percent <= _ui.value.lowBattery } == true }) {
                log(S.t("l_effect_battery"))
                scope.launch { endLight() }
                return
            }
            // scarpe scollegate: si aspetta la riconnessione per un minuto
            missing = if (on.isEmpty()) missing + hold else 0
            if (missing > 60_000) { scope.launch { endLight() }; return }
            coroutineScope { on.forEach { s -> launch { s.lightStep(color, first = n == 0) } } }
            sinceBattery += hold
            if (sinceBattery >= 60_000) { sinceBattery = 0; on.forEach { it.readBattery() } }
            delay(hold)
            n++
        }
    }

    private suspend fun endLight() = lightMutex.withLock {
        val l = _ui.value.light ?: return@withLock
        lightJob?.cancelAndJoin()
        _ui.update { it.copy(light = null) }
        system.lightsActive(false)
        l.sides.forEach { sessions[it]?.light(Rgb.OFF) }
        log(S.t("l_effect_end"))
    }

    /** Spegne le luci; con un effetto in corso lo ferma. */
    fun lightsOff(sides: Set<Side> = BOTH) {
        scope.launch { if (_ui.value.light != null) endLight() else ready(sides).forEach { (_, s) -> s.light(Rgb.OFF, logged = true) } }
    }

    /** Vero se una delle scarpe salva il colore in memoria: gli effetti sono piu' lenti. */
    fun slowLights(sides: Set<Side>) = sides.any { sessions[it]?.lightMethod?.slot == true }

    private val tester = LightTest({ sessions[it]?.takeIf { s -> s.state == LinkState.AUTHENTICATED } }) { t ->
        _ui.update { it.copy(lightTest = t) }
    }

    /** Prova guidata: trova il comando che accende la luce di ogni scarpa. */
    fun startLightTest(sides: Set<Side>) {
        scope.launch {
            if (lightTestJob?.isActive == true) return@launch // doppio tocco
            val on = ready(sides).map { it.first }.toSet()
            if (on.isEmpty()) return@launch
            lightTestJob = scope.launch {
                if (_ui.value.light != null) endLight()
                tester.run(on)
                _ui.update { it.copy(lightTest = null) }
            }
        }
    }

    fun lightAnswer(a: LightAnswer) { log(S.t("l_light_answer", a.name)); tester.answer(a) }

    fun stopLightTest() {
        scope.launch { lightTestJob?.cancelAndJoin(); _ui.update { it.copy(lightTest = null) } }
    }

    // ------------------------------------------------------------ aggiornamenti

    fun checkUpdate() {
        val u = _ui.value.update
        if (u is UpdateState.Checking || u is UpdateState.Downloading) return
        _ui.update { it.copy(update = UpdateState.Checking) }
        scope.launch {
            val next = try {
                val r = updater.latest()
                if (r != null && isNewer(r.tag, APP_VERSION)) UpdateState.Available(r) else UpdateState.UpToDate
            } catch (e: Exception) { UpdateState.Error(e.message ?: e.toString()) }
            _ui.update { it.copy(update = next) }
        }
    }

    fun installUpdate(r: Release) {
        if (_ui.value.update is UpdateState.Downloading) return
        pendingUpdate = r
        _ui.update { it.copy(update = UpdateState.Downloading(0)) }
        scope.launch {
            try { updater.install(r) { s -> _ui.update { it.copy(update = s) } } }
            catch (e: Exception) { _ui.update { it.copy(update = UpdateState.Error(e.message ?: e.toString())) } }
        }
    }

    /** Al ritorno dalle impostazioni: riprende l'installazione se il permesso e' stato dato. */
    fun resumeUpdate() {
        val r = pendingUpdate ?: return
        if (_ui.value.update is UpdateState.NeedPermission && updater.canInstall()) installUpdate(r)
    }

    /** Esito dell'installer di Android. */
    fun updateResult(state: UpdateState) = _ui.update { it.copy(update = state) }
}
