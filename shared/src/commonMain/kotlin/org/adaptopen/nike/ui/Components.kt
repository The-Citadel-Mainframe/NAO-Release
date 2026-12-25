package org.adaptopen.nike.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Palette del sito The Citadel. */
object C {
    val Bg = Color(0xFF0A0203)
    val Red = Color(0xFFFF2B2B)
    val Line = Color(0xFF8F1418)
    val Grid = Color(0xFF2A0709)
    val Text2 = Color(0xFFE0403F)
}

val LocalMono = staticCompositionLocalOf<FontFamily> { FontFamily.Monospace }

@Composable
fun NaoTheme(font: FontFamily, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalMono provides font, content = content)
}

@Composable
fun T(text: String, modifier: Modifier = Modifier, size: Int = 18, color: Color = C.Red, align: TextAlign = TextAlign.Start) {
    BasicText(text, modifier, style = TextStyle(color = color, fontSize = size.sp, fontFamily = LocalMono.current, textAlign = align))
}

@Composable
fun Typewriter(text: String, size: Int = 18) {
    var n by remember(text) { mutableStateOf(0) }
    LaunchedEffect(text) { while (n < text.length) { delay(14); n++ } }
    T(text.take(n) + if (n < text.length) "_" else "", size = size, color = C.Text2)
}

/** Scanline e leggero sfarfallio, come sul sito. Non intercetta i tocchi. */
@Composable
fun Crt(content: @Composable () -> Unit) {
    val flick by rememberInfiniteTransition().animateFloat(
        1f, 1f, infiniteRepeatable(keyframes {
            durationMillis = 13_000
            1f at 12_400; 0.82f at 12_500; 1f at 12_600; 0.9f at 12_700; 1f at 12_800
        }, RepeatMode.Restart)
    )
    Box(Modifier.fillMaxSize().background(C.Bg)) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = flick }) { content() }
        Canvas(Modifier.fillMaxSize()) {
            val step = 3.dp.toPx()
            var y = 0f
            while (y < size.height) {
                drawRect(Color.Black.copy(alpha = 0.18f), Offset(0f, y), Size(size.width, 1.dp.toPx()))
                y += step
            }
        }
    }
}

@Composable
fun Btn(text: String, modifier: Modifier = Modifier, selected: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val inverted = pressed || selected
    Box(
        modifier.padding(3.dp).graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .background(if (inverted) C.Red else C.Bg).border(1.dp, C.Red)
            .clickable(source, null, enabled = enabled, onClick = onClick)
            .heightIn(min = 46.dp).padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) { T(text.uppercase(), color = if (inverted) C.Bg else C.Red, align = TextAlign.Center) }
}

/** Tieni premuto. Consuma il gesto: la pagina non scorre sotto il dito. */
@Composable
fun HoldBtn(text: String, modifier: Modifier = Modifier, onDown: () -> Unit, onUp: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val down by rememberUpdatedState(onDown)
    val up by rememberUpdatedState(onUp)
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, tween(80))
    Box(
        modifier.padding(3.dp).graphicsLayer { scaleX = scale; scaleY = scale }
            .background(if (pressed) C.Red else C.Grid).border(2.dp, C.Red)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    pressed = true
                    down()
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val held = event.changes.any { it.pressed }
                            event.changes.forEach { it.consume() }
                            if (!held) break
                        }
                    } finally {
                        pressed = false
                        up()
                    }
                }
            }
            .heightIn(min = 96.dp),
        contentAlignment = Alignment.Center
    ) { T(text.uppercase(), size = 24, color = if (pressed) C.Bg else C.Red, align = TextAlign.Center) }
}

@Composable
fun Panel(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().padding(vertical = 6.dp).border(1.dp, C.Line).padding(10.dp)) {
        T("> " + title.uppercase(), Modifier.padding(bottom = 6.dp), size = 20)
        content()
    }
}

@Composable
fun Field(value: String, hint: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.padding(3.dp).border(1.dp, C.Line).padding(10.dp)) {
        if (value.isEmpty()) T(hint, color = C.Line)
        BasicTextField(
            value, onChange, Modifier.fillMaxWidth(), singleLine = true,
            textStyle = TextStyle(color = C.Red, fontSize = 18.sp, fontFamily = LocalMono.current),
            cursorBrush = SolidColor(C.Red)
        )
    }
}

@Composable
fun BatteryBar(percent: Int?) {
    val p = (percent ?: 0).coerceIn(0, 100)
    val filled = (p + 5) / 10
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        NaoIcon(Icon.BATTERY, 20.dp)
        T("[" + "#".repeat(filled) + "-".repeat(10 - filled) + "] " + (percent?.let { "$it%" } ?: "--%"))
    }
}

enum class Icon { BACK, SETTINGS, BATTERY, LIGHT, SCAN }

@Composable
fun NaoIcon(icon: Icon, size: Dp = 24.dp, color: Color = C.Red) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val s = Stroke(w * 0.09f, cap = StrokeCap.Square)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, Offset(x1 * w, y1 * w), Offset(x2 * w, y2 * w), s.width)
        when (icon) {
            Icon.BACK -> { line(.65f, .15f, .3f, .5f); line(.3f, .5f, .65f, .85f) }
            Icon.SETTINGS -> for ((y, x) in listOf(.25f to .65f, .5f to .35f, .75f to .55f)) {
                line(.1f, y, .9f, y)
                drawRect(color, Offset((x - .08f) * w, (y - .1f) * w), Size(.16f * w, .2f * w))
            }
            Icon.BATTERY -> {
                drawRect(color, Offset(.05f * w, .28f * w), Size(.8f * w, .44f * w), style = s)
                drawRect(color, Offset(.85f * w, .4f * w), Size(.1f * w, .2f * w))
            }
            Icon.LIGHT -> {
                drawCircle(color, .2f * w, Offset(.5f * w, .5f * w), style = s)
                line(.5f, .04f, .5f, .18f); line(.5f, .82f, .5f, .96f)
                line(.04f, .5f, .18f, .5f); line(.82f, .5f, .96f, .5f)
            }
            Icon.SCAN -> for (r in listOf(.15f, .3f, .45f)) drawCircle(color, r * w, Offset(.5f * w, .5f * w), style = s)
        }
    }
}

/** Scarpa vista dall'alto: i lembi si avvicinano quando `fill` (0 = larga, 1 = stretta) cresce. */
@Composable
fun LaceShoe(fill: Float, mirrored: Boolean, modifier: Modifier = Modifier) {
    val f by animateFloatAsState(fill, tween(350))
    Canvas(modifier.graphicsLayer { scaleX = if (mirrored) -1f else 1f }) {
        // area quadrata centrata: la scarpa mantiene le proporzioni a qualsiasi larghezza
        val w = size.minDimension
        val h = w
        translate((size.width - w) / 2, (size.height - h) / 2) {
            val stroke = Stroke(2.dp.toPx())
            val outline = Path().apply {
                moveTo(w * .5f, h * .02f)
                cubicTo(w * .82f, h * .02f, w * .88f, h * .25f, w * .80f, h * .48f)
                cubicTo(w * .74f, h * .66f, w * .82f, h * .98f, w * .5f, h * .98f)
                cubicTo(w * .24f, h * .98f, w * .22f, h * .72f, w * .26f, h * .55f)
                cubicTo(w * .30f, h * .36f, w * .14f, h * .02f, w * .5f, h * .02f)
                close()
            }
            drawPath(outline, C.Red, style = stroke)
            val gap = w * (0.20f - 0.12f * f)
            val left = w * .5f - gap
            val right = w * .5f + gap
            drawLine(C.Text2, Offset(left, h * .25f), Offset(left, h * .68f), stroke.width)
            drawLine(C.Text2, Offset(right, h * .25f), Offset(right, h * .68f), stroke.width)
            for (i in 0..3) {
                val y = h * (.29f + i * .1f)
                drawLine(C.Red, Offset(left, y), Offset(right, y + h * .07f), stroke.width)
                drawLine(C.Red, Offset(right, y), Offset(left, y + h * .07f), stroke.width)
                drawCircle(C.Red, 3.dp.toPx(), Offset(left, y))
                drawCircle(C.Red, 3.dp.toPx(), Offset(right, y))
            }
        }
    }
}
