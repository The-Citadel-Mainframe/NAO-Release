package org.adaptopen.nike.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.adaptopen.nike.core.*

sealed class Screen {
    data object Dashboard : Screen()
    data class Controls(val sides: Set<Side>) : Screen()
    data object Settings : Screen()
    data object Terms : Screen()
    data object Console : Screen()
}

@Composable
fun App(
    c: Controller,
    font: FontFamily,
    logo: Painter,
    skipBoot: Boolean,
    backHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit
) {
    val ui by c.ui.collectAsState()
    var booted by remember { mutableStateOf(skipBoot) }
    var screen by remember { mutableStateOf<Screen>(Screen.Dashboard) }
    NaoTheme(font) {
        Crt {
            key(ui.lang) {
                @Suppress("UNUSED_VARIABLE") val refresh = ui.revision // ricompone i flag salvati
                when {
                    !booted -> Boot(logo) { booted = true }
                    !c.langChosen -> Page {
                        T("THE CITADEL TERMLINK", size = 26)
                        T("> SELECT LANGUAGE / SELEZIONA LA LINGUA", color = C.Text2)
                        Btn("English", Modifier.fillMaxWidth()) { c.setLang("en") }
                        Btn("Italiano", Modifier.fillMaxWidth()) { c.setLang("it") }
                    }
                    !c.termsAccepted -> TermsScreen(c, accept = true) {}
                    !c.starAsked -> Page {
                        Panel(S.t("star_title")) {
                            T(S.t("star_body"), color = C.Text2)
                            Btn(S.t("star_open"), Modifier.fillMaxWidth()) { c.open(REPO_URL); c.starDone() }
                            Btn(S.t("skip"), Modifier.fillMaxWidth()) { c.starDone() }
                        }
                    }
                    ui.lightTest != null -> {
                        backHandler(true) { c.stopLightTest() }
                        ui.lightTest?.let { LightTestScreen(c, it) }
                    }
                    ui.guide != null -> {
                        backHandler(true) { c.stopGuide() }
                        ui.guide?.let { GuideScreen(c, it) }
                    }
                    else -> {
                        LaunchedEffect(Unit) { c.checkUpdate() }
                        backHandler(screen != Screen.Dashboard) { screen = Screen.Dashboard }
                        AnimatedContent(screen, transitionSpec = {
                            (fadeIn() + slideInVertically { it / 12 }) togetherWith fadeOut()
                        }) { s ->
                            val home = { screen = Screen.Dashboard }
                            when (s) {
                                Screen.Dashboard -> Dashboard(c, ui) { screen = it }
                                is Screen.Controls -> Controls(c, ui, s.sides, home) { screen = Screen.Console }
                                Screen.Settings -> SettingsScreen(c, ui, home) { screen = Screen.Terms }
                                Screen.Terms -> TermsScreen(c, accept = false, home)
                                Screen.Console -> Console(c, ui, home)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Page(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) { content() }
}

@Composable
private fun Boot(logo: Painter, done: () -> Unit) {
    LaunchedEffect(Unit) { delay(2000); done() }
    Column(Modifier.fillMaxSize().padding(16.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Image(logo, "The Citadel", Modifier.fillMaxWidth().height(320.dp))
        Typewriter("> THE CITADEL TERMLINK PROTOCOL\n> NAO $APP_VERSION")
    }
}
