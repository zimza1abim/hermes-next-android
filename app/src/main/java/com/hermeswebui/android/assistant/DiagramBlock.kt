package com.hermeswebui.android.assistant

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hermeswebui.android.R

/** The kind of picture a code block in [language] describes, or null when it is code. */
internal fun diagramKind(language: String): String? = when (language.lowercase()) {
    "mermaid", "mmd" -> "mermaid"
    "svg" -> "svg"
    else -> null
}

/** How large a diagram is shown where there is [room] for it: whole if it stays readable, else it is moved sideways. */
internal fun diagramScale(width: Float, room: Float): Float = if (width <= room) 1f else maxOf(room / width, SMALLEST)

private const val SMALLEST = 0.62f

/**
 * A diagram a bot wrote as text, drawn; a tap opens it over the whole screen, and its text is a tap away. [source] shows
 * that text, also when it cannot be drawn.
 */
@Composable
internal fun DiagramBlock(kind: String, text: String, shape: Shape, source: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val ground = Ink.Fill.compositeOver(Ink.Canvas)
    val room = maxWidth.value
    val palette = Ink.palette
    val look = remember(palette, ground, room, density) { Diagrams.Look(Diagrams.colors(ground), room.toInt() - 28, density) }
    var drawing by remember(kind, text) { mutableStateOf(Diagrams.drawn(kind, text, look)) }
    var failed by remember(kind, text) { mutableStateOf(false) }
    var asText by rememberSaveable(text) { mutableStateOf(false) }
    var viewing by remember { mutableStateOf(false) }
    // In other colours the old picture stays until the new one is there.
    DisposableEffect(kind, text, look) {
        val cancel = Diagrams.draw(context, kind, text, look) { drawn -> if (drawn != null) drawing = drawn else if (drawing == null) failed = true }
        onDispose { cancel() }
    }
    if (failed) return@BoxWithConstraints source()
    val name = stringResource(R.string.diagram)
    Column(Modifier.fillMaxWidth()) {
        if (asText) source()
        else Column(Modifier.fillMaxWidth().clip(shape).background(ground), horizontalAlignment = Alignment.CenterHorizontally) {
            val drawn = drawing
            if (drawn == null) Box(Modifier.fillMaxWidth().heightIn(min = 120.dp), contentAlignment = Alignment.Center) { Text(stringResource(R.string.diagram_drawing), style = InkType.Label) }
            else {
                val scale = diagramScale(drawn.width, room)
                Box(Modifier.horizontalScroll(rememberScrollState())) {
                    Image(drawn.image, name, Modifier.size((drawn.width * scale).dp, (drawn.height * scale).dp).clickable(role = Role.Image) { viewing = true })
                }
            }
        }
        // An answer's text can be selected; two quick taps on a button in it are still two taps.
        if (drawing != null) DisableSelection {
            Text(
                stringResource(if (asText) R.string.diagram_show else R.string.diagram_show_text), style = InkType.Meta.copy(fontWeight = FontWeight.Medium),
                modifier = Modifier.padding(start = 4.dp, top = 2.dp).clip(CircleShape).clickable(role = Role.Button) { asText = !asText }.padding(horizontal = 10.dp, vertical = 9.dp),
            )
        }
    }
    drawing?.takeIf { viewing }?.let { MediaViewer(it.source, it.image) { viewing = false } }
}
