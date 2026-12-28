package org.adaptopen.nike.core

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay

data class Rgb(val r: Int, val g: Int, val b: Int) {
    val off get() = r == 0 && g == 0 && b == 0
    override fun toString() = "$r,$g,$b"

    companion object { val OFF = Rgb(0, 0, 0) }
}

/** Colori offerti dall'app (chiave del testo, valore), nell'ordine usato dal ciclo. */
val LIGHT_COLORS = listOf(
    "red" to Rgb(255, 0, 0), "orange" to Rgb(255, 40, 0), "yellow" to Rgb(255, 255, 0), "green" to Rgb(0, 255, 0),
    "cyan" to Rgb(0, 255, 255), "blue" to Rgb(0, 0, 255), "purple" to Rgb(100, 0, 200), "white" to Rgb(255, 255, 255)
)

/**
 * Modi di accendere la luce. Le scarpe con firmware 2 rispondono a BASE; con il firmware 1.4.1 BASE viene
 * confermato ma la luce resta spenta. COLOR e' la sequenza dell'app originale (progetto openAdapt).
 * `slot`: il colore viene salvato nella scarpa (numero 4), quindi va riscritto il meno possibile.
 */
enum class LightMethod(val slot: Boolean) {
    BASE(false), STOP_BASE(false), COLOR(true), COLOR_ID(true), COLOR_BASE(true);

    /** Messaggi da inviare: comando, azione, dati. Ognuno sta in una sola scrittura BLE. */
    fun frames(c: Rgb): List<Frame> {
        val stop = Frame(Op.ANIMATION_STOP, Action.REQUEST, ByteArray(0))
        if (!slot) return if (this == BASE) show(c) else listOf(stop) + show(c)
        // componenti a 16 bit; quelle a zero si omettono
        val parts = listOf(c.r, c.g, c.b).mapIndexed { i, v -> if (v == 0) ByteArray(0) else Pb.uint32(i + 2, v * 256L) }
        val set = Frame(Op.SET_COLOR, Action.REQUEST, Pb.concat(Pb.uint32(1, SLOT), *parts.toTypedArray()))
        return if (c.off) listOf(stop, set) else listOf(stop, set) + show(c)
    }

    /** Mostra il colore senza salvarlo di nuovo. */
    fun show(c: Rgb): List<Frame> = when (this) {
        COLOR -> listOf(Frame(Op.IDENTIFY, Action.EVENT, ByteArray(0)))
        COLOR_ID -> listOf(Frame(Op.IDENTIFY, Action.REQUEST, ByteArray(0)))
        else -> listOf(Frame(Op.SET_LED_BASE, Action.REQUEST, Pb.concat(
            Pb.uint32(1, c.r.toLong()), Pb.uint32(2, c.g.toLong()), Pb.uint32(3, c.b.toLong()), Pb.int32(4, if (slot) SLOT.toInt() else 0))))
    }

    companion object {
        private const val SLOT = 4L
        /** Ordine della prova luci, dopo il comando gia' in uso. */
        val TEST_ORDER = listOf(COLOR, COLOR_ID, COLOR_BASE, STOP_BASE, BASE)
    }
}

enum class LightMode { FIXED, BLINK, CYCLE }

/** Effetto in corso. `speed` da 1 (lento) a 5 (veloce). */
data class LightUi(val mode: LightMode, val color: Rgb, val speed: Int, val sides: Set<Side>) {
    /** Colore e durata del passo n. La scarpa si spegne da sola dopo 5 o 6 secondi: mai oltre 4. */
    fun step(n: Int): Pair<Rgb, Long> {
        val ms = longArrayOf(2000, 1400, 900, 600, 350)[speed.coerceIn(1, 5) - 1]
        return when (mode) {
            LightMode.FIXED -> color to 4000L
            LightMode.BLINK -> (if (n % 2 == 0) color else Rgb.OFF) to ms
            LightMode.CYCLE -> LIGHT_COLORS[n % LIGHT_COLORS.size].second to ms * 2
        }
    }
}

enum class LightTestStep { READ, WAIT, WATCH, ASK, HOLD, ASK_HOLD, WORKS, FAILS, LOST }

/** `attempt` parte da 1; 0 fuori dalle prove dei comandi. */
data class LightTestUi(val step: LightTestStep, val side: Side, val attempt: Int = 0)

enum class LightAnswer { YES, NO, REPEAT }

/**
 * Trova il comando che accende la luce di una scarpa chiedendo all'utente cosa vede.
 * `session` da' la sessione attuale del lato, solo se autenticata: dopo una riconnessione cambia.
 */
class LightTest(private val session: (Side) -> ShoeSession?, private val show: (LightTestUi) -> Unit) {
    private val answers = Channel<LightAnswer>(Channel.CONFLATED)

    fun answer(a: LightAnswer) { answers.trySend(a) }

    private suspend fun ask(step: LightTestStep, side: Side, attempt: Int = 0): LightAnswer {
        show(LightTestUi(step, side, attempt))
        delay(600) // un doppio tocco non deve rispondere anche alla domanda dopo
        answers.tryReceive()
        return answers.receive()
    }

    private suspend fun connected(side: Side): ShoeSession? {
        repeat(60) {
            session(side)?.let { return it }
            show(LightTestUi(LightTestStep.WAIT, side))
            delay(500)
        }
        return null
    }

    /** Vero solo se la scarpa ha confermato i comandi: altrimenti la domanda non avrebbe senso. */
    private suspend fun turnOn(side: Side, method: LightMethod, attempt: Int): Boolean {
        repeat(3) {
            val s = connected(side) ?: return false
            show(LightTestUi(LightTestStep.WATCH, side, attempt))
            if (s.light(Rgb.OFF, method)) {
                delay(2000)
                if (s.light(TEST_COLOR, method, logged = true)) { s.logLightInfo(short = true); delay(1000); return true }
            }
            delay(1000)
        }
        return false
    }

    suspend fun run(sides: Set<Side>) {
        // i dati di entrambe servono a confrontarle nel log
        for (side in Side.entries) session(side)?.let { show(LightTestUi(LightTestStep.READ, side)); it.logLightInfo() }
        for (side in sides) test(side)
    }

    private suspend fun test(side: Side) {
        val inUse = session(side)?.lightMethod ?: LightMethod.BASE
        (listOf(inUse) + LightMethod.TEST_ORDER).distinct().forEachIndexed { i, method ->
            while (true) {
                if (!turnOn(side, method, i + 1)) {
                    if (ask(LightTestStep.LOST, side) == LightAnswer.YES) continue else return
                }
                when (ask(LightTestStep.ASK, side, i + 1)) {
                    LightAnswer.YES -> {
                        if (method.slot) {
                            show(LightTestUi(LightTestStep.HOLD, side))
                            delay(10_000)
                            val stays = ask(LightTestStep.ASK_HOLD, side) == LightAnswer.YES
                            session(side)?.lightHold = stays
                        }
                        session(side)?.let { it.lightMethod = method; it.light(Rgb.OFF, method) }
                        ask(LightTestStep.WORKS, side)
                        return
                    }
                    LightAnswer.NO -> break
                    LightAnswer.REPEAT -> {}
                }
            }
        }
        ask(LightTestStep.FAILS, side)
    }

    private companion object { val TEST_COLOR = Rgb(0, 0, 255) }
}
