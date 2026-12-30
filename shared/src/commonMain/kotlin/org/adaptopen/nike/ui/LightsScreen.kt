package org.adaptopen.nike.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
}
