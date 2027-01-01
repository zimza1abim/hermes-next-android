package com.hermeswebui.android.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermeswebui.android.R
import kotlinx.coroutines.delay

/*
 * What the chats say about the way to the server while it is not there.
 */

internal data class BannerSpec(
    val message: String,
    val steps: List<String>,
    val button: String,
    val filled: Boolean,
)

internal fun bannerSpec(link: AssistantLink, strings: StringResolver): BannerSpec? = when (link) {
    AssistantLink.SignedOut -> BannerSpec(
        message = strings.get(R.string.assistant_banner_signed_out),
        steps = listOf(
            strings.get(R.string.assistant_banner_signed_out_step1),
            strings.get(R.string.assistant_banner_signed_out_step2),
        ),
        button = strings.get(R.string.assistant_banner_open_app),
        filled = true,
    )
    AssistantLink.Unsupported -> BannerSpec(
        message = strings.get(R.string.assistant_banner_unsupported),
        steps = listOf(
            strings.get(R.string.assistant_banner_unsupported_step1),
            strings.get(R.string.assistant_banner_unsupported_step2),
        ),
        button = strings.get(R.string.assistant_banner_recheck),
        filled = false,
    )
    is AssistantLink.Backoff -> BannerSpec(
        message = strings.get(R.string.assistant_banner_backoff),
        steps = listOf(
            strings.get(R.string.assistant_banner_backoff_step1),
            strings.get(R.string.assistant_banner_backoff_step2),
            strings.get(R.string.assistant_banner_backoff_step3),
        ),
        button = strings.get(R.string.assistant_banner_reconnect),
        filled = false,
    )
    else -> null
}

/**
 * Builds clipboard diagnostics text for [Banner] by reusing already-sanitized diagnostics
 * (G8 `HermesApiClient.lastDiagnostics` and/or `DiagnosticsLogger` recent lines) without collecting
 * any new server address or credentials.
 */
internal fun connectionDiagnosticsText(
    link: AssistantLink,
    lastApiDiagnostics: String?,
    recentLog: String?,
): String {
    val stateName = when (link) {
        AssistantLink.SignedOut -> "SignedOut"
        AssistantLink.Unsupported -> "Unsupported"
        is AssistantLink.Backoff -> "Backoff(attempt=${link.attempt})"
        else -> link::class.java.simpleName
    }
    val apiDiag = lastApiDiagnostics?.trim().orEmpty()
    val logTail = recentLog?.trim()?.lines()?.takeLast(20)?.joinToString("\n").orEmpty()
    return buildString {
        appendLine("State: $stateName")
        if (apiDiag.isNotEmpty()) {
            appendLine(apiDiag)
        } else if (logTail.isNotEmpty()) {
            appendLine(logTail)
        }
    }.trim()
}

@Composable
internal fun Banner(link: AssistantLink, actions: AssistantActions, modifier: Modifier = Modifier, ground: Color = Ink.Fill) {
    Banner(link = link, onOpenApp = actions.onOpenApp, onRetry = actions.onRetry, modifier = modifier, ground = ground)
}

@Composable
internal fun Banner(link: AssistantLink, onOpenApp: () -> Unit, onRetry: () -> Unit, modifier: Modifier = Modifier, ground: Color = Ink.Fill) {
    val strings = rememberStringResolver()
    val spec = bannerSpec(link, strings) ?: return
    val action = if (link == AssistantLink.SignedOut) onOpenApp else onRetry
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var copied by remember(link) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2_000)
            copied = false
        }
    }
    Column(
        modifier.fillMaxWidth().padding(bottom = 10.dp).clip(BlockShape).background(ground).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(spec.message, style = InkType.Row.copy(fontSize = 15.sp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            spec.steps.forEach { step ->
                Text(step, style = InkType.Label.copy(fontSize = 13.sp, lineHeight = 19.sp))
            }
        }
        Row(
            Modifier.padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PillButton(spec.button, filled = spec.filled, onClick = action)
            PillButton(
                label = stringResource(if (copied) R.string.assistant_copied else R.string.assistant_banner_copy_diagnostics),
                filled = false,
                icon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
            ) {
                val recent = runCatching { com.hermeswebui.android.data.DiagnosticsLogger.recentText(context) }.getOrNull()
                val text = connectionDiagnosticsText(link, com.hermeswebui.android.data.HermesApiClient.lastDiagnostics, recent)
                clipboard.setText(AnnotatedString(text))
                copied = true
            }
        }
    }
}
