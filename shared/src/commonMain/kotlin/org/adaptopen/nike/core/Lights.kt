package org.adaptopen.nike.core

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
 * Dati di SET_LED_BASE: rosso, verde, blu e luminosita', da 0 (spenta) a 4 (massima), come nell'app Nike.
 * Con 0 le scarpe con firmware 1 salvano il colore ma restano spente.
 */
fun ledPayload(c: Rgb): ByteArray = Pb.concat(
    Pb.uint32(1, c.r.toLong()), Pb.uint32(2, c.g.toLong()), Pb.uint32(3, c.b.toLong()), Pb.int32(4, if (c.off) 0 else 4))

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
