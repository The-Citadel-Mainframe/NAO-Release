package org.adaptopen.nike.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.adaptopen.nike.core.*

private val BOTH = setOf(Side.LEFT, Side.RIGHT)

private fun status(s: LinkState?) = S.t(
    when (s) {
        null -> "st_none"
        LinkState.DISCONNECTED -> "st_disconnected"
        LinkState.CONNECTING -> "st_connecting"
        LinkState.READY -> "st_preparing"
        LinkState.AUTHENTICATING -> "st_pairing"
        LinkState.AUTHENTICATED -> "st_ready"
        LinkState.FAILED -> "st_error"
    }
)

@Composable
internal fun Header(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Btn("<", Modifier.width(56.dp), onClick = onBack)
        T(title.uppercase(), Modifier.padding(start = 10.dp), size = 26)
    }
}

@Composable
fun Dashboard(c: Controller, ui: UiState, go: (Screen) -> Unit) = Page {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        T("> NAO $APP_VERSION", size = 26)
        Btn(S.t("settings")) { go(Screen.Settings) }
    }
    (ui.update as? UpdateState.Available)?.let {
        Btn(S.t("up_found", it.release.tag) + "\n" + S.t("up_install"), Modifier.fillMaxWidth(), selected = true) {
            c.installUpdate(it.release)
            go(Screen.Settings)
        }
    }
    if (Side.entries.any { ui.shoe(it).state != LinkState.AUTHENTICATED })
        Btn(S.t("guide_btn"), Modifier.fillMaxWidth(), selected = true) { c.startGuide() }
    Row(Modifier.fillMaxWidth()) {
        Side.entries.forEach { side ->
            val shoe = ui.shoe(side)
            Column(Modifier.weight(1f).padding(3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                T(side.short, size = 22)
                T("> " + status(shoe.state), size = 16, color = C.Text2)
                LaceShoe(shoe.fill, side == Side.LEFT, Modifier.fillMaxWidth().height(170.dp).padding(8.dp))
                BatteryBar(shoe.battery?.percent)
                Btn(S.t("controls"), Modifier.fillMaxWidth()) { go(Screen.Controls(setOf(side))) }
                if (shoe.state != null) Btn(S.t("disconnect"), Modifier.fillMaxWidth()) { c.disconnect(side) }
            }
        }
    }
    Side.entries.filter { ui.shoe(it).refused }.forEach { side ->
        Panel(side.short + " - " + S.t("refused_title")) {
            T(S.t("refused_help"), size = 16, color = C.Text2)
            Btn(S.t("refused_fix"), Modifier.fillMaxWidth(), selected = true) { c.startGuide(side) }
        }
    }
    Panel(S.t("both")) {
        Row(Modifier.fillMaxWidth()) {
            for (slot in 0..2) Btn("P${slot + 1}", Modifier.weight(1f)) { c.applyPreset(BOTH, slot) }
        }
        Btn(S.t("controls") + " " + S.t("both"), Modifier.fillMaxWidth()) { go(Screen.Controls(BOTH)) }
    }
    Btn(S.t("share_log"), Modifier.fillMaxWidth()) { c.shareLog() }
    Btn(S.t("adv_title"), Modifier.fillMaxWidth()) { go(Screen.Console) }
}

@Composable
fun Controls(c: Controller, ui: UiState, sides: Set<Side>, back: () -> Unit, console: () -> Unit) {
    val single = sides.singleOrNull()
    // batteria aggiornata ogni minuto; movimento fermato quando si esce
    LaunchedEffect(sides) { while (true) { delay(60_000); c.each(sides) { it.readBattery() } } }
    androidx.compose.runtime.DisposableEffect(sides) { onDispose { c.stopMove(sides) } }
    var renaming by remember { mutableStateOf<Int?>(null) }
    var name by remember { mutableStateOf("") }
    Page {
        Header(single?.title ?: S.t("both"), back)
        sides.forEach { side ->
            val shoe = ui.shoe(side)
            Panel(side.short + " - " + status(shoe.state)) {
                T(S.t("position").uppercase() + ": " + (shoe.position?.toString() ?: "-"), size = 28)
                LaceShoe(shoe.fill, side == Side.LEFT, Modifier.fillMaxWidth().height(150.dp))
                BatteryBar(shoe.battery?.percent)
                shoe.battery?.let { T(S.t("battery_detail", it.millivolts, it.tempC), size = 15, color = C.Text2) }
            }
        }
        Panel(S.t("laces_title")) {
            Row(Modifier.fillMaxWidth()) {
                HoldBtn(S.t("loosen"), Modifier.weight(1f), { c.startMove(sides, DIR_LOOSEN) }, { c.stopMove(sides) })
                HoldBtn(S.t("tighten"), Modifier.weight(1f), { c.startMove(sides, DIR_TIGHTEN) }, { c.stopMove(sides) })
            }
            T(S.t("hold_hint"), size = 15, color = C.Text2)
        }
        val revision = ui.revision
        Panel(S.t("presets_title")) {
            androidx.compose.runtime.key(revision) { for (slot in 0..2) {
                val presets = sides.map { it to c.preset(it, slot) }
                val label = presets.first().second.name + "\n" + presets.joinToString("  ") { (side, p) ->
                    (if (single == null) side.tag + " " else "") + (p.position?.let { S.t("preset_pos", it) } ?: S.t("preset_empty"))
                }
                Btn(label, Modifier.fillMaxWidth()) { c.applyPreset(sides, slot) }
                Row(Modifier.fillMaxWidth()) {
                    Btn(S.t("save_here"), Modifier.weight(2f)) { c.savePreset(sides, slot) }
                    Btn("...", Modifier.weight(1f)) { renaming = slot; name = presets.first().second.name }
                    Btn("X", Modifier.weight(1f)) { c.clearPreset(sides, slot) }
                }
                if (renaming == slot) {
                    Field(name, S.t("rename_title"), { name = it })
                    Btn(S.t("ok")) { c.renamePreset(sides, slot, name); renaming = null }
                }
            } }
        }
        Panel(S.t("lights_title")) {
            val colors = listOf(
                "red" to Triple(255, 0, 0), "green" to Triple(0, 255, 0), "blue" to Triple(0, 0, 255),
                "white" to Triple(255, 255, 255), "off" to Triple(0, 0, 0)
            )
            colors.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { (key, rgb) ->
                        Btn(S.t(key), Modifier.weight(1f)) { c.each(sides) { it.setLed(rgb.first, rgb.second, rgb.third) } }
                    }
                }
            }
        }
        Panel(S.t("other_title")) {
            Btn(S.t("identify"), Modifier.fillMaxWidth()) { c.each(sides) { it.identify() } }
            Btn(S.t("battery_refresh"), Modifier.fillMaxWidth()) { c.each(sides) { it.readBattery() } }
            Row(Modifier.fillMaxWidth()) {
                Btn(S.t("foot_on"), Modifier.weight(1f)) { c.each(sides) { it.footSensor(true) } }
                Btn(S.t("foot_off"), Modifier.weight(1f)) { c.each(sides) { it.footSensor(false) } }
            }
        }
        Btn(S.t("adv_toggle"), Modifier.fillMaxWidth(), onClick = console)
    }
}

@Composable
fun SettingsScreen(c: Controller, ui: UiState, back: () -> Unit, terms: () -> Unit) = Page {
    Header(S.t("settings"), back)
    Panel(S.t("updates")) {
        when (val u = ui.update) {
            UpdateState.Idle -> {}
            UpdateState.Checking -> T(S.t("up_checking"))
            UpdateState.UpToDate -> T(S.t("up_none", APP_VERSION))
            is UpdateState.Available -> {
                T(S.t("up_found", u.release.tag))
                T(u.release.notes.take(600), size = 15, color = C.Text2)
                Btn(S.t("up_install"), Modifier.fillMaxWidth()) { c.installUpdate(u.release) }
            }
            is UpdateState.Downloading -> T(S.t("up_downloading", u.percent))
            UpdateState.Confirm -> T(S.t("up_confirm"))
            UpdateState.NeedPermission -> T(S.t("up_permission"))
            is UpdateState.Error -> T(S.t("up_error", u.message))
        }
        Btn(S.t("check_update"), Modifier.fillMaxWidth()) { c.checkUpdate() }
    }
    Panel(S.t("settings")) {
        Btn(S.t("vibration") + ": " + if (ui.vibration) S.t("on") else "NO", Modifier.fillMaxWidth()) { c.setVibration(!ui.vibration) }
        T(S.t("low_bat") + ": " + ui.lowBattery + "%")
        Row(Modifier.fillMaxWidth()) {
            listOf(10, 20, 30, 40).forEach { v -> Btn("$v", Modifier.weight(1f), selected = ui.lowBattery == v) { c.setLowBattery(v) } }
        }
        Btn(S.t("lang_btn"), Modifier.fillMaxWidth()) { c.setLang(if (ui.lang == "it") "en" else "it") }
    }
    Panel(S.t("info_title")) {
        Btn(S.t("github_btn"), Modifier.fillMaxWidth()) { c.open(REPO_URL) }
        Btn(S.t("discord_btn"), Modifier.fillMaxWidth()) { c.open(DISCORD_URL) }
        Btn(S.t("terms_btn"), Modifier.fillMaxWidth(), onClick = terms)
    }
}

@Composable
fun TermsScreen(c: Controller, accept: Boolean, back: () -> Unit) = Page {
    var checked by remember { mutableStateOf(false) }
    if (!accept) Header(S.t("terms_title"), back) else T(S.t("terms_title"), size = 26)
    T(S.t("terms_version", TERMS_VERSION), size = 15, color = C.Text2)
    T(S.t("terms_intro"), size = 16)
    Terms.sections().forEach { (title, body) ->
        T(title, Modifier.padding(top = 10.dp))
        T(body, size = 16, color = C.Text2)
    }
    Btn(S.t("discord_btn"), Modifier.fillMaxWidth()) { c.open(DISCORD_URL) }
    if (accept) {
        Btn((if (checked) "[X] " else "[ ] ") + S.t("terms_check"), Modifier.fillMaxWidth()) { checked = !checked }
        Btn(S.t("terms_accept"), Modifier.fillMaxWidth(), enabled = checked) { c.acceptTerms() }
    }
}

@Composable
fun Console(c: Controller, ui: UiState, back: () -> Unit) = Page {
    var side by remember { mutableStateOf(Side.LEFT) }
    var cmd by remember { mutableStateOf("") }
    var payload by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val target = setOf(side)
    Header(S.t("adv_title"), back)
    Row(Modifier.fillMaxWidth()) {
        Side.entries.forEach { s -> Btn(s.short, Modifier.weight(1f), selected = s == side) { side = s } }
    }
    Row(Modifier.fillMaxWidth()) {
        Btn(S.t("serial"), Modifier.weight(1f)) { c.each(target) { it.serial() } }
        Btn(S.t("read_led"), Modifier.weight(1f)) { c.each(target) { it.getLed() } }
        Btn(S.t("read_pos_preset"), Modifier.weight(1f)) { c.each(target) { it.readPosition(); it.getPreset() } }
    }
    Btn(S.t("forget_pairing"), Modifier.fillMaxWidth()) { c.forget(side) }
    Panel(S.t("manual_title")) {
        var nikeOnly by remember { mutableStateOf(true) }
        Btn(S.t("filter_nike") + ": " + if (nikeOnly) S.t("on") else "NO", Modifier.fillMaxWidth()) { nikeOnly = !nikeOnly }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Btn(if (ui.scanning) S.t("stop") else S.t("scan"), Modifier.weight(1f), selected = ui.scanning) {
                if (ui.scanning) c.stopScan() else c.scan(nikeOnly)
            }
            NaoIcon(Icon.SCAN, 30.dp)
        }
        T(S.t("scan_help"), size = 15, color = C.Text2)
        ui.found.forEach { f ->
            T("${f.name ?: S.t("no_name")}  ${f.address}\n" + S.t("signal_line", f.rssi, f.side?.short ?: "?"), Modifier.padding(top = 8.dp), size = 16)
            Row(Modifier.fillMaxWidth()) {
                Side.entries.forEach { side ->
                    Btn(side.short + if (f.side == side) " *" else "", Modifier.weight(1f)) { c.connect(f.address, side) }
                }
            }
        }
    }
    Panel(S.t("console_title")) {
        Field(cmd, S.t("console_cmd_hint"), { cmd = it })
        Field(payload, S.t("console_payload_hint"), { payload = it })
        Btn(S.t("send"), Modifier.fillMaxWidth()) {
            val code = Op.table[cmd.trim().uppercase()] ?: cmd.trim().removePrefix("0x").toIntOrNull(16)
            val bytes = try { unhex(payload) } catch (e: Exception) { null }
            error = when {
                code == null || code !in 0..255 -> S.t("cmd_unknown")
                bytes == null -> S.t("bad_hex")
                else -> { c.each(target) { it.raw(code, bytes) }; "" }
            }
        }
        if (error.isNotEmpty()) T(error)
    }
    Panel(S.t("log_title")) {
        Btn(S.t("share_log"), Modifier.fillMaxWidth()) { c.shareLog() }
        Btn(S.t("copy_log"), Modifier.fillMaxWidth()) { c.copyLog() }
        SelectionContainer { T(ui.log.takeLast(8000).ifEmpty { S.t("ready_log") }, size = 14, color = C.Text2) }
    }
}
