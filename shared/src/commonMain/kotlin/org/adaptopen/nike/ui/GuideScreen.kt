package org.adaptopen.nike.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.adaptopen.nike.core.*

/** Collegamento guidato: una sola istruzione per volta. */
@Composable
fun GuideScreen(c: Controller, g: GuideUi) = Page {
    val shoe = g.side.short
    Header(S.t("guide_title")) { c.stopGuide() }
    if (g.again) Panel(S.t("refused_title")) { T(S.t("g_again"), size = 20) }
    T(S.t("g_" + g.step.name.lowercase(), shoe), Modifier.padding(vertical = 16.dp), size = if (g.step in LONG) 22 else 28)
    if (g.step == GuideStep.RESET_2) Lights()
    if (g.step == GuideStep.RESET_WAIT) T(S.t("g_seconds", g.seconds), size = 40)
    when (g.step) {
        GuideStep.PERMISSION, GuideStep.BLUETOOTH -> Tap(c, "g_continue")
        GuideStep.RESET_HARD -> Tap(c, "g_on")
        GuideStep.RESET_1 -> { Tap(c, "g_red"); if (g.again) Tap(c, "g_skip", GuideTap.SKIP) }
        GuideStep.RESET_2 -> { Tap(c, "g_green"); Tap(c, "g_redo", GuideTap.RESET) }
        GuideStep.NOT_FOUND -> { Tap(c, "g_retry"); Tap(c, "g_skip", GuideTap.SKIP) }
        GuideStep.FAILED -> { Tap(c, "g_retry"); Tap(c, "g_reset", GuideTap.RESET); Tap(c, "g_skip", GuideTap.SKIP) }
        GuideStep.DONE -> Tap(c, "g_close")
        GuideStep.SEARCH, GuideStep.CONNECT, GuideStep.ACCEPT, GuideStep.PRESS, GuideStep.RESET_WAIT, GuideStep.SHOE_READY -> {}
    }
    if (g.step == GuideStep.NOT_FOUND || g.step == GuideStep.FAILED || g.again)
        Btn(S.t("share_log"), Modifier.fillMaxWidth()) { c.shareLog() }
}

private val LONG = setOf(GuideStep.RESET_HARD, GuideStep.RESET_2, GuideStep.NOT_FOUND)

/** Colori che la luce della scarpa deve mostrare, in ordine. */
@Composable
private fun Lights() = Row(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
    listOf("c_white" to 0xFFFFFFFF, "c_red" to 0xFFFF0000, "c_yellow" to 0xFFFFD000, "c_green" to 0xFF00D040).forEach { (key, rgb) ->
        Column(Modifier.weight(1f).padding(3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().height(44.dp).background(Color(rgb)))
            T(S.t(key), size = 16, align = TextAlign.Center)
        }
    }
}

@Composable
private fun Tap(c: Controller, key: String, t: GuideTap = GuideTap.NEXT) =
    Btn(S.t(key), Modifier.fillMaxWidth(), selected = t == GuideTap.NEXT) { c.guideTap(t) }
