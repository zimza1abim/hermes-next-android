package com.hermeswebui.android.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermeswebui.android.R

/*
 * Which model answers and how hard it thinks.
 */

/** The model and reasoning new chats run with: the models starred in Hermes first, every model a tap away. */
@Composable
internal fun ModelChip(models: ModelChoice, actions: AssistantActions) {
    var open by remember { mutableStateOf(false) }
    var browsing by remember { mutableStateOf(false) }
    val setup = models.setup
    val modelChipCd = stringResource(R.string.assistant_model_chip_cd)
    Box {
        Row(
            Modifier.clip(CircleShape).background(Ink.Fill)
                .clickable(role = Role.Button) { browsing = false; open = true }
                .semantics { contentDescription = modelChipCd }
                .heightIn(min = 40.dp)
                .padding(start = 14.dp, end = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val effort = EFFORTS.firstOrNull { it.first == setup.effort && it.first != null }?.second?.let { stringResource(it) }
            Text(
                listOfNotNull(setup.model?.let { modelName(it.model) } ?: stringResource(R.string.assistant_model_default), effort).joinToString(" · "),
                style = InkType.Label.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = Ink.Text),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 168.dp),
            )
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Ink.Muted, modifier = Modifier.size(18.dp))
        }
        InkMenu(expanded = open, onDismiss = { open = false }, modifier = Modifier.heightIn(max = 440.dp).width(MODELS_WIDTH)) {
            val pick: (AssistantModel?) -> Unit = { open = false; actions.onModel(it) }
            if (browsing) AllModels(models, onBack = { browsing = false }, onRetry = actions.onBrowseModels, onPick = pick)
            else {
                MenuLabel(stringResource(R.string.assistant_menu_thinking))
                EffortChips(setup.effort, actions.onEffort)
                MenuLabel(stringResource(R.string.assistant_menu_model))
                ModelRow(stringResource(R.string.assistant_model_default), stringResource(R.string.assistant_model_default_provider), setup.model == null) { pick(null) }
                models.favourites.forEach { entry ->
                    ModelRow(modelName(entry.model), entry.provider, entry == setup.model) { pick(entry) }
                }
                setup.model?.takeIf { it !in models.favourites }?.let { entry ->
                    ModelRow(modelName(entry.model), entry.provider, true) { pick(entry) }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp).clip(RoundedCornerShape(14.dp))
                        .clickable(role = Role.Button) { browsing = true; actions.onBrowseModels() }
                        .heightIn(min = 44.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.assistant_model_all), style = InkType.Row.copy(fontSize = 15.sp), modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Ink.Muted, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/** Reasoning levels offered, as Hermes's composer offers them; null leaves Hermes's setting. */
private val EFFORTS = listOf(
    null to R.string.assistant_effort_default,
    "none" to R.string.assistant_effort_none,
    "low" to R.string.assistant_effort_low,
    "medium" to R.string.assistant_effort_medium,
    "high" to R.string.assistant_effort_high,
    "xhigh" to R.string.assistant_effort_xhigh,
)

@Composable
internal fun EffortChips(effort: String?, onEffort: (String?) -> Unit, standard: Boolean = true) {
    Row(
        Modifier.padding(horizontal = 12.dp).padding(bottom = 6.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // Hermes's own setting is only a choice where another one can be made over it.
        EFFORTS.filter { standard || it.first != null }.forEach { (value, labelRes) ->
            val selected = value == effort
            Choice(stringResource(labelRes), selected) { onEffort(value) }
        }
    }
}

@Composable
private fun MenuLabel(text: String) {
    Text(text, style = InkType.Meta.copy(fontWeight = FontWeight.Medium), modifier = Modifier.padding(start = 18.dp, top = 8.dp, bottom = 6.dp))
}

/** Every signed-in provider's models, searchable. */
@Composable
private fun AllModels(models: ModelChoice, onBack: () -> Unit, onRetry: () -> Unit, onPick: (AssistantModel) -> Unit) {
    var query by remember { mutableStateOf("") }
    val hint = stringResource(R.string.assistant_model_search_hint)
    val catalog = models.catalog
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onBack).heightIn(min = 40.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.menu_back_cd), tint = Ink.Muted, modifier = Modifier.size(20.dp))
        Text(stringResource(R.string.assistant_model_all), style = InkType.Row.copy(fontSize = 15.sp), modifier = Modifier.weight(1f).padding(start = 4.dp))
        if (catalog.loading) TypingDots(Modifier.padding(end = 6.dp), dot = 5.dp)
    }
    BasicTextField(
        value = query,
        onValueChange = { query = it },
        singleLine = true,
        textStyle = InkType.Body.copy(fontSize = 14.sp),
        cursorBrush = SolidColor(Ink.Accent),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint }.padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(CircleShape).background(if (Ink.dark) Ink.FillStrong else Ink.Fill)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        decorationBox = { field ->
            Box {
                if (query.isEmpty()) Text(hint, fontSize = 14.sp, color = Ink.Muted)
                field()
            }
        },
    )
    val needle = query.trim().lowercase()
    val shown = remember(catalog.providers, needle) {
        catalog.providers.mapNotNull { provider ->
            val hits = provider.models.mapNotNull { entry ->
                val label = modelName(entry.model)
                if (needle.isEmpty() || entry.model.lowercase().contains(needle) || label.lowercase().contains(needle) ||
                    provider.name.lowercase().contains(needle)
                ) entry to label else null
            }
            if (hits.isEmpty()) null else provider to hits
        }
    }
    when {
        catalog.failed -> Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.assistant_model_load_failed), fontSize = 13.sp, color = Ink.Muted, modifier = Modifier.weight(1f))
            PillButton(stringResource(R.string.assistant_action_retry_short), filled = false, onClick = onRetry)
        }
        shown.isEmpty() && !catalog.loading -> Text(
            stringResource(if (needle.isEmpty()) R.string.assistant_model_no_providers else R.string.assistant_model_no_match),
            fontSize = 13.sp, color = Ink.Muted, modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
        )
    }
    // Hundreds of them: only those in sight are made. The menu asks its content for a size of its own, so the list has one.
    if (shown.isNotEmpty()) LazyColumn(Modifier.width(MODELS_WIDTH).height((shown.sumOf { it.second.size } * 50 + shown.size * 34).coerceAtMost(320).dp)) {
        shown.forEach { (provider, hits) ->
            item(contentType = "provider") { MenuLabel(provider.name) }
            items(hits, contentType = { "model" }) { (entry, label) -> ModelRow(label, entry.model, entry == models.setup.model) { onPick(entry) } }
        }
    }
}

private val MODELS_WIDTH = 288.dp

@Composable
internal fun ModelRow(name: String, provider: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (!selected) Color.Transparent else if (Ink.dark) Ink.FillStrong else Ink.Fill)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(name, style = InkType.Row.copy(fontSize = 15.sp, lineHeight = 20.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(provider, style = InkType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selected) Icon(Icons.Rounded.Check, null, tint = Ink.Primary, modifier = Modifier.padding(start = 8.dp).size(18.dp))
    }
}

private val MODEL_CONTEXT = Regex("\\[([^\\]]+)]$")

/** "claude-opus-5-5[1m]" reads "Opus 5.5 · 1M", "gpt-6.1-sol" reads "GPT 6.1 Sol". */
internal fun modelName(id: String): String {
    val context = MODEL_CONTEXT.find(id)?.groupValues?.get(1)
    val words = mutableListOf<String>()
    id.substringBefore('[').removePrefix("claude-").split('-', '_', '/').filter { it.isNotEmpty() }.forEach { part ->
        val number = part.all { it.isDigit() || it == '.' }
        if (number && words.lastOrNull()?.last()?.isDigit() == true) words[words.lastIndex] = words.last() + "." + part
        else words += when {
            part in UPPER -> part.uppercase()
            part.first().isLetter() -> part.replaceFirstChar { it.uppercase() }
            else -> part
        }
    }
    val name = words.joinToString(" ").ifEmpty { id }
    return if (context != null) "$name · ${context.uppercase()}" else name
}

private val UPPER = setOf("gpt", "glm", "oss")
