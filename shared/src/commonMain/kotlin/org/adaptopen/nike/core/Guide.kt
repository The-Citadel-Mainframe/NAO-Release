package org.adaptopen.nike.core

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay

/** Passi del collegamento guidato. */
enum class GuideStep { PERMISSION, BLUETOOTH, SEARCH, CONNECT, PRESS, RESET_1, RESET_2, SHOE_READY, NOT_FOUND, FAILED, DONE }

enum class GuideTap { NEXT, RESET, SKIP }

/** `again`: il reset e' gia' stato fatto ma la scarpa rifiuta ancora. */
data class GuideUi(val step: GuideStep, val side: Side, val again: Boolean = false)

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
class Guide(private val host: GuideHost) {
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
        var resetDone = false
        var fails = 0
        while (true) {
            if (reset) {
                host.forgetNow(side)
                do { ask(GuideStep.RESET_1, side, resetDone) } while (ask(GuideStep.RESET_2, side) == GuideTap.RESET)
                reset = false
                resetDone = true
                fails = 0
            }
            show(GuideStep.SEARCH, side)
            val address = host.find(side)
            if (address == null) {
                if (ask(GuideStep.NOT_FOUND, side) == GuideTap.SKIP) return
                continue
            }
            show(GuideStep.CONNECT, side)
            val s = host.openSession(address, side)
            var pressShown = false
            while (s.active && s.state != LinkState.AUTHENTICATED) {
                if (s.pressNow && !pressShown) { pressShown = true; show(GuideStep.PRESS, side); host.buzz(400) }
                delay(100)
            }
            when {
                s.state == LinkState.AUTHENTICATED -> { show(GuideStep.SHOE_READY, side); delay(1500); return }
                s.refused -> reset = true
                ++fails < 3 -> delay(2000)
                else -> when (ask(GuideStep.FAILED, side)) {
                    GuideTap.NEXT -> fails = 0
                    GuideTap.RESET -> { reset = true; resetDone = false }
                    GuideTap.SKIP -> return
                }
            }
        }
    }
}
