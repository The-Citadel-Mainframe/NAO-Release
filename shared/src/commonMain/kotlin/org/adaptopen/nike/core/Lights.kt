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
 * Modi di accendere la luce. Non tutte le scarpe rispondono a BASE: la prova luci trova quello giusto.
 * COLOR e' la sequenza dell'app originale osservata sulle Auto Max (progetto openAdapt).
 */
enum class LightMethod {
    BASE, STOP_BASE, COLOR;

    /** Messaggi da inviare: comando, azione, dati. Ognuno sta in una sola scrittura BLE. */
    fun frames(c: Rgb): List<Frame> {
        val base = Frame(Op.SET_LED_BASE, Action.REQUEST, Pb.concat(
            Pb.uint32(1, c.r.toLong()), Pb.uint32(2, c.g.toLong()), Pb.uint32(3, c.b.toLong()), Pb.int32(4, 0)))
        val stop = Frame(Op.ANIMATION_STOP, Action.REQUEST, ByteArray(0))
        return when (this) {
            BASE -> listOf(base)
            STOP_BASE -> listOf(stop, base)
            COLOR -> {
                // colore 4, componenti a 16 bit; quelle a zero si omettono
                val parts = listOf(c.r, c.g, c.b).mapIndexed { i, v -> if (v == 0) ByteArray(0) else Pb.uint32(i + 2, v * 256L) }
                val set = Frame(Op.SET_COLOR, Action.REQUEST, Pb.concat(Pb.uint32(1, 4), *parts.toTypedArray()))
                if (c.off) listOf(stop, set) else listOf(stop, set, Frame(Op.IDENTIFY, Action.EVENT, ByteArray(0)))
            }
        }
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

enum class LightTestStep { WATCH, ASK, WORKS, FAILS }

/** `attempt` parte da 1. */
data class LightTestUi(val step: LightTestStep, val side: Side, val attempt: Int)

enum class LightAnswer { YES, NO, REPEAT }

/** Trova il comando che accende la luce di una scarpa chiedendo all'utente cosa vede. */
class LightTest(private val show: (LightTestUi) -> Unit) {
    private val answers = Channel<LightAnswer>(Channel.CONFLATED)

    fun answer(a: LightAnswer) { answers.trySend(a) }

    private suspend fun ask(ui: LightTestUi): LightAnswer {
        show(ui)
        delay(600) // un doppio tocco non deve rispondere anche alla domanda dopo
        answers.tryReceive()
        return answers.receive()
    }

    suspend fun run(side: Side, shoe: ShoeSession) {
        shoe.logLightInfo()
        LightMethod.entries.forEachIndexed { i, method ->
            do {
                show(LightTestUi(LightTestStep.WATCH, side, i + 1))
                shoe.light(Rgb.OFF, method)
                delay(2000)
                shoe.light(TEST_COLOR, method, logged = true)
                delay(1500)
                val a = ask(LightTestUi(LightTestStep.ASK, side, i + 1))
                if (a == LightAnswer.YES) {
                    shoe.lightMethod = method
                    ask(LightTestUi(LightTestStep.WORKS, side, i + 1))
                    return
                }
            } while (a == LightAnswer.REPEAT)
        }
        ask(LightTestUi(LightTestStep.FAILS, side, LightMethod.entries.size))
    }

    private companion object { val TEST_COLOR = Rgb(0, 0, 255) }
}
