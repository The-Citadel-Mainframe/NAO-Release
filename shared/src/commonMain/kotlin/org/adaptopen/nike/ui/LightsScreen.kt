package org.adaptopen.nike.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.adaptopen.nike.core.*

@Composable
fun LightsPanel(c: Controller, ui: UiState, sides: Set<Side>) = Panel(S.t("lights_title")) {
    val active = ui.light
    var mode by remember { mutableStateOf(active?.mode ?: LightMode.FIXED) }
    var speed by remember { mutableStateOf(active?.speed ?: 3) }
    fun start(color: Rgb) = c.startLight(LightUi(mode, color, speed, sides))
    fun setSpeed(v: Int) {
        speed = v.coerceIn(1, 5)
        if (active != null && active.mode != LightMode.FIXED) c.startLight(active.copy(speed = speed))
    }
    Row(Modifier.fillMaxWidth()) {
        LightMode.entries.forEach { m ->
            Btn(S.t("light_" + m.name.lowercase()), Modifier.weight(1f), selected = mode == m) { mode = m }
        }
    }
    if (mode != LightMode.FIXED) Row(Modifier.fillMaxWidth()) {
        Btn("-", Modifier.weight(1f)) { setSpeed(speed - 1) }
        Btn(S.t("light_speed", speed), Modifier.weight(3f)) {}
        Btn("+", Modifier.weight(1f)) { setSpeed(speed + 1) }
    }
    if (mode == LightMode.CYCLE)
        Btn(S.t("light_start"), Modifier.fillMaxWidth(), selected = active?.mode == LightMode.CYCLE) { start(Rgb.OFF) }
    else LIGHT_COLORS.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth()) {
            row.forEach { (key, rgb) ->
                Btn(S.t(key), Modifier.weight(1f), selected = active != null && active.mode == mode && active.color == rgb) { start(rgb) }
            }
        }
    }
    Btn(S.t("light_off"), Modifier.fillMaxWidth()) { c.lightsOff(sides) }
    T(S.t("light_hint", ui.lowBattery), size = 15, color = C.Text2)
    Btn(S.t("light_test"), Modifier.fillMaxWidth()) { c.startLightTest(sides) }
}

/** Prova luci: una domanda per volta. */
@Composable
fun LightTestScreen(c: Controller, t: LightTestUi) = Page {
    Header(S.t("light_test_title")) { c.stopLightTest() }
    T(S.t("lt_" + t.step.name.lowercase(), t.side.short), Modifier.padding(vertical = 16.dp),
        size = if (t.step == LightTestStep.BUTTONS || t.step == LightTestStep.NO_LED) 22 else 28)
    if (t.attempt > 0) T(S.t("lt_attempt", t.attempt, LightMethod.entries.size), color = C.Text2)
    when (t.step) {
        LightTestStep.READ, LightTestStep.WAIT, LightTestStep.WATCH -> {}
        LightTestStep.BUTTONS -> {
            Answer(c, "yes", LightAnswer.YES)
            Answer(c, "no", LightAnswer.NO)
        }
        LightTestStep.ASK -> {
            Answer(c, "yes", LightAnswer.YES)
            Answer(c, "no", LightAnswer.NO)
            Answer(c, "lt_repeat", LightAnswer.REPEAT)
        }
        LightTestStep.WORKS -> Answer(c, "g_continue", LightAnswer.YES)
        LightTestStep.FAILS -> {
            Btn(S.t("share_log"), Modifier.fillMaxWidth()) { c.shareLog() }
            Answer(c, "g_continue", LightAnswer.YES)
        }
        LightTestStep.NO_LED -> {
            Answer(c, "g_close", LightAnswer.YES)
            Answer(c, "lt_anyway", LightAnswer.NO)
            Btn(S.t("share_log"), Modifier.fillMaxWidth()) { c.shareLog() }
        }
        LightTestStep.LOST -> {
            Answer(c, "g_retry", LightAnswer.YES)
            Answer(c, "g_close", LightAnswer.NO)
        }
    }
}

@Composable
private fun Answer(c: Controller, key: String, a: LightAnswer) =
    Btn(S.t(key), Modifier.fillMaxWidth(), selected = a == LightAnswer.YES) { c.lightAnswer(a) }
