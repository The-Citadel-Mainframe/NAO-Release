package org.adaptopen.nike.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.adaptopen.nike.core.*

/** Collegamento guidato: una sola istruzione per volta. */
@Composable
fun GuideScreen(c: Controller, g: GuideUi) = Page {
    val shoe = g.side.short
    Header(S.t("guide_title")) { c.stopGuide() }
    if (g.again) Panel(S.t("refused_title")) { T(S.t("g_again"), size = 20) }
    T(S.t("g_" + g.step.name.lowercase(), shoe), Modifier.padding(vertical = 20.dp), size = 28)
    when (g.step) {
        GuideStep.PERMISSION, GuideStep.BLUETOOTH -> Tap(c, "g_continue")
        GuideStep.RESET_1 -> Tap(c, "g_red")
        GuideStep.RESET_2 -> { Tap(c, "g_green"); Tap(c, "g_redo", GuideTap.RESET) }
        GuideStep.NOT_FOUND -> { Tap(c, "g_retry"); Tap(c, "g_skip", GuideTap.SKIP) }
        GuideStep.FAILED -> { Tap(c, "g_retry"); Tap(c, "g_reset", GuideTap.RESET); Tap(c, "g_skip", GuideTap.SKIP) }
        GuideStep.DONE -> Tap(c, "g_close")
        GuideStep.SEARCH, GuideStep.CONNECT, GuideStep.PRESS, GuideStep.SHOE_READY -> {}
    }
    if (g.step == GuideStep.NOT_FOUND || g.step == GuideStep.FAILED || g.again)
        Btn(S.t("share_log"), Modifier.fillMaxWidth()) { c.shareLog() }
}

@Composable
private fun Tap(c: Controller, key: String, t: GuideTap = GuideTap.NEXT) =
    Btn(S.t(key), Modifier.fillMaxWidth(), selected = t == GuideTap.NEXT) { c.guideTap(t) }
