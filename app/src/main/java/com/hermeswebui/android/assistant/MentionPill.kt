package com.hermeswebui.android.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermeswebui.android.assistant.voice.VoiceTokens

/** Whose names and pictures an `@` in this conversation can mean. */
internal class MentionBook(val roster: RoomRoster, val avatar: (String) -> ImageBitmap?)

internal val LocalMentions = compositionLocalOf<MentionBook?> { null }

/** Text whose mentions are pills, and the pills it names. */
internal class PilledText(val text: AnnotatedString, val pills: Map<String, InlineTextContent>)

/** The colour a bot stands out in: its picture's own, or that of its drawn face. */
@Composable
internal fun faceTint(face: RoomFace?, avatar: (String) -> ImageBitmap?): Color {
    val image = face?.profile?.let(avatar)
    val plain = Ink.Muted
    return remember(face, image, plain) {
        when {
            face == null -> plain
            image != null -> VoiceTokens.accentFrom(image)
            else -> markLook(face.seed).color ?: plain
        }
    }
}

/**
 * [text] with each mention drawn as a pill: the bot's picture and name on its colour. Copying or reading it
 * aloud still gives `@name`. [mine] is for the user's own bubble, which has a ground of its own.
 */
@Composable
internal fun pilled(text: AnnotatedString, style: TextStyle, mine: Boolean = false): PilledText {
    val book = LocalMentions.current
    val spots = remember(text, book) {
        book?.roster?.spots(text.text).orEmpty().filter { spot ->
            // Inline code and a link's own words stay what they are.
            text.getStringAnnotations(AssistantMarkdown.CODE_TAG, spot.range.first, spot.range.last + 1).isEmpty() &&
                text.getLinkAnnotations(spot.range.first, spot.range.last + 1).none { it.item is LinkAnnotation }
        }
    }
    if (book == null || spots.isEmpty()) return PilledText(text, emptyMap())
    val label = style.copy(fontWeight = FontWeight.SemiBold, fontSize = style.fontSize * 0.94f, color = if (mine) Ink.OnMine else Ink.Strong)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val faces = remember(spots) { spots.map { it.face }.distinct() }
    val tints = faces.map { faceTint(it, book.avatar) }
    val pills = remember(faces, tints, book, style, label, density, mine) {
        faces.indices.associate { i ->
            val face = faces[i]
            val name = book.roster.nameOf(face)
            val placeholder = with(density) {
                // As tall as its line, so a line with a pill is no higher than one without.
                val height = style.lineHeight.toPx()
                val room = measurer.measure(name, label, maxLines = 1, softWrap = false).size.width + height * 0.82f + 16.dp.toPx()
                Placeholder(room.coerceAtMost(220.dp.toPx()).toSp(), style.lineHeight, PlaceholderVerticalAlign.TextCenter)
            }
            pillId(face) to InlineTextContent(placeholder) { MentionPill(name, face, book.avatar, tints[i], label, mine) }
        }
    }
    val drawn = remember(text, spots, book) {
        buildAnnotatedString {
            var cursor = 0
            spots.forEach { spot ->
                append(text.subSequence(cursor, spot.range.first))
                appendInlineContent(pillId(spot.face), "@" + book.roster.nameOf(spot.face))
                cursor = spot.range.last + 1
            }
            append(text.subSequence(cursor, text.length))
        }
    }
    return PilledText(drawn, pills)
}

private fun pillId(face: RoomFace?): String = "mention:" + (face?.id ?: "*")

@Composable
private fun MentionPill(name: String, face: RoomFace?, avatar: (String) -> ImageBitmap?, tint: Color, label: TextStyle, mine: Boolean) {
    val dark = if (mine) Ink.Mine.isDark() else Ink.dark
    Row(
        Modifier.fillMaxSize().padding(horizontal = 1.dp, vertical = 1.dp).clip(CircleShape)
            .background(tint.copy(alpha = if (dark) 0.42f else 0.2f)).border(1.dp, tint.copy(alpha = if (dark) 0.75f else 0.4f), CircleShape)
            .padding(start = 3.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val size = with(LocalDensity.current) { (label.lineHeight.toPx() * 0.72f).toDp() }
        // The main bot's plain face takes the pill's own colours: its black would vanish on the user's bubble.
        if (face != null && face.own && face.profile?.let(avatar) == null) HermesMark(null, size, ink = label.color, onInk = if (dark) Color.Black else Color.White)
        else if (face != null) FaceAvatar(face, avatar, size)
        else Box(Modifier.size(size), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Group, null, tint = label.color, modifier = Modifier.size(size * 0.8f)) }
        Text(name, style = label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp))
    }
}

private fun Color.isDark(): Boolean = VoiceTokens.luminance(this) < 0.5f
