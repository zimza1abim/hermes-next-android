package com.hermeswebui.android.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermeswebui.android.R

/** Downloads one file of the Hermes machine to the phone; [said] gets how that goes, in words for the user. */
internal typealias FileSaver = (path: String, said: (String) -> Unit) -> Unit

/** The screen's file download; null where nothing can be downloaded (previews). */
internal val LocalFileSaver = staticCompositionLocalOf<FileSaver?> { null }

/** The files a bot handed over in an answer, of whatever kind, each to be downloaded with a tap. */
@Composable
internal fun FileCards(files: List<String>, modifier: Modifier = Modifier) {
    Column(modifier.widthIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { files.forEach { FileCard(it) } }
}

@Composable
private fun FileCard(path: String) {
    val saver = LocalFileSaver.current
    val links = LocalUriHandler.current
    val name = remember(path) { AssistantMedia.fileName(path) }
    var said by remember(path) { mutableStateOf<String?>(null) }
    val asking = stringResource(R.string.file_card_asking)
    Row(
        Modifier.fillMaxWidth().clip(BlockShape).background(Ink.Fill)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.file_card_get_cd, name)) {
                if (AssistantMarkdown.isSafeWebUrl(path)) runCatching { links.openUri(path) }
                // A second tap while the first is still looked into would download it twice.
                else if (said != asking) saver?.let { save -> said = asking; save(path) { said = it } }
            }
            .heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(Ink.FillStrong), contentAlignment = Alignment.Center) {
            Icon(icon(name), null, tint = Ink.Text, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
            Text(name, style = InkType.Row, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(said ?: stringResource(R.string.file_card_get), style = InkType.Meta, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.Download, null, tint = Ink.Muted, modifier = Modifier.size(20.dp))
    }
}

private fun icon(name: String): ImageVector = when (name.substringAfterLast('.', "").lowercase()) {
    "pdf" -> Icons.Rounded.PictureAsPdf
    "txt", "md", "doc", "docx", "odt", "rtf", "hwp", "hwpx", "epub" -> Icons.Rounded.Description
    "csv", "tsv", "xls", "xlsx", "ods" -> Icons.Rounded.TableChart
    "zip", "tar", "gz", "tgz", "bz2", "xz", "7z", "rar" -> Icons.Rounded.FolderZip
    "mp3", "wav", "m4a", "ogg", "opus", "flac", "aac" -> Icons.Rounded.AudioFile
    "mp4", "mov", "webm", "mkv", "avi", "m4v" -> Icons.Rounded.VideoFile
    "apk" -> Icons.Rounded.Android
    "css", "js", "ts", "tsx", "jsx", "json", "xml", "html", "htm", "yaml", "yml", "toml", "py", "kt", "java", "sh", "c", "cpp", "h", "rs", "go", "swift", "sql" -> Icons.Rounded.Code
    else -> Icons.AutoMirrored.Rounded.InsertDriveFile
}
