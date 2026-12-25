package org.adaptopen.nike.core

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay

/** Passi del collegamento guidato. */
enum class GuideStep {
    PERMISSION, BLUETOOTH, SEARCH, CONNECT, ACCEPT, PRESS,
    RESET_HARD, RESET_1, RESET_2, RESET_WAIT, SHOE_READY, NOT_FOUND, FAILED, DONE
}

enum class GuideTap { NEXT, RESET, SKIP }

/** `again`: il reset e' gia' stato fatto ma la scarpa rifiuta ancora. `seconds`: conto alla rovescia. */
data class GuideUi(val step: GuideStep, val side: Side, val again: Boolean = false, val seconds: Int = 0)

/** Cio' che la guida usa del Controller. */
interface GuideHost {
    val ble: BlePort
    fun showGuide(ui: GuideUi?)
    fun ready(side: Side): Boolean
    /** Cerca la scarpa di un lato; null se non la trova. */
    suspend fun find(side: Side): String?
    fun openSession(address: String, side: Side): ShoeSession
    fun forgetNow(side: Side)
    fun openAppSettings()
    fun buzz(ms: Long)
}

/** Porta le due scarpe a PRONTA un passo alla volta, reset compreso. */
class Guide(private val host: GuideHost, private val resetWait: Int = 15) {
    private val taps = Channel<GuideTap>(Channel.CONFLATED)

    fun tap(t: GuideTap) { taps.trySend(t) }

    private suspend fun ask(step: GuideStep, side: Side, again: Boolean = false): GuideTap {
        host.showGuide(GuideUi(step, side, again))
        delay(600) // un doppio tocco sul passo precedente non deve saltare questo
        taps.tryReceive()
        return taps.receive()
    }

    /** Resta sul passo finche' `ok` diventa vero; a ogni tocco esegue `act` con il numero del tentativo. */
    private suspend fun require(step: GuideStep, side: Side, ok: () -> Boolean, act: (Int) -> Unit) {
        var n = 0
        while (!ok()) {
            show(step, side)
            if (taps.tryReceive().isSuccess) act(n++)
            delay(250)
        }
    }

    private fun show(step: GuideStep, side: Side) = host.showGuide(GuideUi(step, side))

    /** `resetFirst`: lato gia' rifiutato, da resettare subito. */
    suspend fun run(resetFirst: Side?) {
        val first = resetFirst ?: Side.LEFT
        // dopo due rifiuti Android non mostra piu' la richiesta: si passa dalle impostazioni
        require(GuideStep.PERMISSION, first, { host.ble.hasPermissions() }) {
            if (it < 2) host.ble.requestPermissions() else host.openAppSettings()
        }
        require(GuideStep.BLUETOOTH, first, { host.ble.isEnabled() }) { host.ble.requestEnable() }
        for (side in listOf(first, Side.entries.first { it != first })) {
            if (!host.ready(side)) pair(side, side == resetFirst)
        }
        if (Side.entries.all { host.ready(it) }) ask(GuideStep.DONE, first)
    }

    private suspend fun pair(side: Side, resetFirst: Boolean) {
        var reset = resetFirst
        var resets = 0 // reset fatti senza successo
        var fails = 0
        while (true) {
            if (reset) {
                host.forgetNow(side)
                if (resets >= 2) ask(GuideStep.RESET_HARD, side)
                do {
                    if (ask(GuideStep.RESET_1, side, resets > 0) == GuideTap.SKIP) return
                } while (ask(GuideStep.RESET_2, side) == GuideTap.RESET)
                for (s in resetWait downTo 1) { host.showGuide(GuideUi(GuideStep.RESET_WAIT, side, seconds = s)); delay(1000) }
                reset = false
                resets++
                fails = 0
            }
            show(GuideStep.SEARCH, side)
            val address = host.find(side) ?: host.find(side)
            if (address == null) {
                if (ask(GuideStep.NOT_FOUND, side) == GuideTap.SKIP) return
                continue
            }
            var shown = GuideStep.CONNECT
            show(shown, side)
            val s = host.openSession(address, side)
            while (s.active && s.state != LinkState.AUTHENTICATED) {
                val step = if (s.pressNow) GuideStep.PRESS else if (s.bonding) GuideStep.ACCEPT else GuideStep.CONNECT
                if (step != shown) {
                    shown = step
                    show(step, side)
                    if (step != GuideStep.CONNECT) host.buzz(400)
                }
                delay(100)
            }
            when {
                s.state == LinkState.AUTHENTICATED -> { show(GuideStep.SHOE_READY, side); delay(1500); return }
                s.refused -> reset = true
                ++fails < 3 -> delay(2000)
                else -> when (ask(GuideStep.FAILED, side)) {
                    GuideTap.NEXT -> fails = 0
                    GuideTap.RESET -> { reset = true; resets = 0 }
                    GuideTap.SKIP -> return
                }
            }
        }
    }
}
