package com.hermeswebui.android.assistant.voice

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermeswebui.android.R
import com.hermeswebui.android.assistant.AssistantController
import com.hermeswebui.android.assistant.BlockShape
import com.hermeswebui.android.assistant.ChatTheme
import com.hermeswebui.android.assistant.Ink
import com.hermeswebui.android.assistant.InkType
import com.hermeswebui.android.assistant.RoundIcon
import com.hermeswebui.android.assistant.TypingDots
import com.hermeswebui.android.assistant.pressScale

/**
 * 음성 대화 settings: key, model, voice, speed, tone, per-bot overrides, hand-off.
 *
 * Picking a voice or a speed plays it immediately. There is no way to choose a voice without hearing it,
 * so every choice on this screen is also a preview.
 */
class VoiceSettingsActivity : com.hermeswebui.android.SecureNativeActivity() {

    private val key by lazy { GeminiKey(this) }
    private val store by lazy { VoiceSettingsStore(this) }
    private val preview by lazy { VoicePreview(applicationContext, key) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ChatTheme {
            var settings by remember { mutableStateOf(store.load()) }
            var masked by remember { mutableStateOf(key.masked()) }
            var draftKey by remember { mutableStateOf("") }
            var editingKey by remember { mutableStateOf(key.get() == null) }
            var notice by remember { mutableStateOf<String?>(null) }
            val assistant = remember { AssistantController.obtainChats(applicationContext) }
            val chatState by assistant.state.collectAsState()
            // Each by the name it goes by; its settings are kept under its profile.
            val bots = remember(chatState.profiles) { chatState.profiles.filter { it.name.isNotBlank() } }
            fun nameOf(bot: String) = bots.firstOrNull { it.name == bot }?.title?.takeIf { it.isNotBlank() } ?: bot
            var editingBot by remember { mutableStateOf<String?>(null) }
            var playing by remember { mutableStateOf(false) }

            LaunchedEffect(Unit) {
                assistant.refreshProfiles()
            }

            fun save(next: VoiceSettings) {
                settings = next
                store.save(next)
            }

            fun previewCurrent(next: VoiceSettings) {
                playing = true
                preview.play(next, editingBot) { error ->
                    playing = false
                    notice = error
                }
            }

            fun pickVoice(voice: Voice) {
                val bot = editingBot
                val next = if (bot == null) settings.copy(voice = voice) else {
                    val current = settings.perBot[bot]
                    settings.copy(perBot = settings.perBot + (bot to BotVoice(voice, current?.persona ?: settings.persona)))
                }
                save(next)
                previewCurrent(next)
            }

            fun pickSpeed(speed: Float) {
                val next = settings.copy(speed = speed)
                save(next)
                previewCurrent(next)
            }

            fun pickPreset(preset: PersonaPreset) {
                val bot = editingBot
                val next = if (bot == null) settings.copy(persona = settings.persona.copy(preset = preset)) else {
                    val voice = settings.pickedFor(bot)
                    settings.copy(perBot = settings.perBot + (bot to
                        BotVoice(voice, settings.personaFor(bot).copy(preset = preset))))
                }
                save(next)
                previewCurrent(next)
            }

            Column(Modifier.fillMaxSize().background(Ink.Canvas).safeDrawingPadding()) {
                TopBar(playing = playing) {
                    preview.stop()
                    playing = false
                    finish()
                }
                // Under the title, where it is seen wherever the long page stands.
                notice?.let { message ->
                    LaunchedEffect(message) { kotlinx.coroutines.delay(6_000); notice = null }
                    Text(message, style = InkType.Label.copy(color = Ink.Text), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp)
                        .clip(BlockShape).background(Ink.FillStrong).padding(horizontal = 16.dp, vertical = 11.dp).semantics { liveRegion = LiveRegionMode.Polite })
                }
                LazyColumn(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item { Spacer(Modifier.height(2.dp)) }

                    item {
                        Card {
                            SectionTitle(
                                stringResource(R.string.voice_settings_key_title),
                                if (masked == null) stringResource(R.string.voice_settings_key_missing) else stringResource(R.string.voice_settings_key_saved_masked, masked!!),
                            )
                            if (!editingKey) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(stringResource(R.string.voice_settings_key_saved_label), style = InkType.Body, modifier = Modifier.weight(1f))
                                    Chip(stringResource(R.string.voice_settings_key_change)) { editingKey = true }
                                }
                            } else {
                                OutlinedTextField(
                                    value = draftKey,
                                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                                    onValueChange = { draftKey = it },
                                    label = { Text(stringResource(R.string.voice_settings_key_input_hint)) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                                    Chip(stringResource(R.string.voice_settings_key_save), primary = true) {
                                        if (draftKey.isBlank()) {
                                            notice = getString(R.string.voice_settings_key_empty_notice)
                                        } else {
                                            key.save(draftKey)
                                            draftKey = ""
                                            masked = key.masked()
                                            editingKey = false
                                            notice = getString(R.string.voice_settings_key_saved_notice)
                                        }
                                    }
                                    if (masked != null) Chip(stringResource(R.string.chat_delete_confirm)) {
                                        key.clear()
                                        masked = null
                                        editingKey = true
                                    }
                                    if (masked != null) Chip(stringResource(R.string.voice_settings_key_keep)) {
                                        draftKey = ""
                                        editingKey = false
                                    }
                                }
                            }
                            Text(stringResource(R.string.voice_settings_key_free_tier_note),
                                style = InkType.Meta, modifier = Modifier.padding(top = 6.dp))
                        }
                    }

                    item {
                        Card {
                            SectionTitle(stringResource(R.string.voice_settings_model_title), stringResource(R.string.voice_settings_model_subtitle))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                LiveModel.entries.forEach { model ->
                                    Chip(model.label, primary = settings.model == model) {
                                        save(settings.copy(model = model))
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Card {
                            SectionTitle(stringResource(R.string.voice_settings_speed_title), stringResource(R.string.voice_settings_speed_subtitle, formatSpeed(settings.speed)))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                VoiceSettings.SPEEDS.forEach { speed ->
                                    Chip(formatSpeed(speed), primary = settings.speed == speed) { pickSpeed(speed) }
                                }
                            }
                            Text(stringResource(R.string.voice_settings_preview_note),
                                style = InkType.Meta, modifier = Modifier.padding(top = 6.dp))
                        }
                    }

                    item {
                        Card {
                            SectionTitle(stringResource(R.string.voice_settings_soul_title), stringResource(R.string.voice_settings_soul_subtitle))
                            Text(
                                stringResource(R.string.voice_settings_soul_note),
                                style = InkType.Meta,
                            )
                        }
                    }

                    item {
                        Card {
                            SectionTitle(stringResource(R.string.voice_settings_name_title), stringResource(R.string.voice_settings_name_subtitle))
                            OutlinedTextField(
                                value = settings.assistantName,
                                onValueChange = { text -> save(settings.copy(assistantName = text.take(20))) },
                                label = { Text(stringResource(R.string.voice_settings_name_hint)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    item {
                        Card {
                            SectionTitle(stringResource(R.string.voice_settings_lang_title), stringResource(R.string.voice_settings_lang_subtitle))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                VoiceLanguage.entries.forEach { language ->
                                    Chip(
                                        if (language == VoiceLanguage.CUSTOM) stringResource(R.string.voice_settings_lang_custom_chip)
                                        else language.label,
                                        primary = settings.language == language,
                                    ) { save(settings.copy(language = language)) }
                                }
                            }
                            if (settings.language == VoiceLanguage.CUSTOM) {
                                OutlinedTextField(
                                    value = settings.customLanguage,
                                    onValueChange = { text -> save(settings.copy(customLanguage = text.take(12))) },
                                    label = { Text(stringResource(R.string.voice_settings_lang_code_hint)) },
                                    singleLine = true,
                                    isError = VoiceLanguage.normalize(settings.customLanguage) == null && settings.customLanguage.isNotBlank(),
                                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                )
                            }
                            Text(
                                stringResource(R.string.voice_settings_lang_note),
                                style = InkType.Meta,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }

                    item {
                        Card {
                            SectionTitle(stringResource(R.string.voice_settings_tone_title), stringResource(R.string.voice_settings_tone_subtitle))
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PersonaPreset.entries.forEach { preset ->
                                    Chip(preset.label, primary = settings.personaFor(editingBot).preset == preset) {
                                        pickPreset(preset)
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(stringResource(R.string.voice_settings_tone_warmth, settings.personaFor(editingBot).warmth), style = InkType.Label)
                            Slider(
                                value = settings.personaFor(editingBot).warmth.toFloat(),
                                onValueChange = { value ->
                                    val warmth = value.toInt().coerceIn(0, 3)
                                    val bot = editingBot
                                    if (bot == null) {
                                        save(settings.copy(persona = settings.persona.copy(warmth = warmth)))
                                    } else {
                                        val voice = settings.pickedFor(bot)
                                        val persona = (settings.perBot[bot]?.persona ?: settings.persona).copy(warmth = warmth)
                                        save(settings.copy(perBot = settings.perBot + (bot to BotVoice(voice, persona))))
                                    }
                                },
                                valueRange = 0f..3f,
                                steps = 2,
                            )
                            if (settings.personaFor(editingBot).preset == PersonaPreset.CUSTOM) {
                                OutlinedTextField(
                                    value = settings.personaFor(editingBot).custom,
                                    onValueChange = { text ->
                                        val bot = editingBot
                                        val persona = settings.personaFor(bot).copy(custom = text)
                                        save(if (bot == null) settings.copy(persona = persona) else settings.copy(perBot = settings.perBot + (bot to BotVoice(settings.pickedFor(bot), persona))))
                                    },
                                    label = { Text(stringResource(R.string.voice_settings_tone_custom_hint)) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    if (bots.isNotEmpty()) {
                        item {
                            Card {
                                SectionTitle(
                                    stringResource(R.string.voice_settings_per_bot_title),
                                    if (editingBot == null) stringResource(R.string.voice_settings_per_bot_all) else stringResource(R.string.voice_settings_per_bot_only, nameOf(editingBot!!)),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                                    Chip(stringResource(R.string.assistant_effort_default), primary = editingBot == null) { editingBot = null }
                                    bots.forEach { bot ->
                                        Chip(nameOf(bot.name), primary = editingBot == bot.name) { editingBot = bot.name }
                                    }
                                }
                                if (editingBot != null) {
                                    Text(stringResource(R.string.voice_settings_per_bot_note),
                                        style = InkType.Meta, modifier = Modifier.padding(top = 6.dp))
                                    Chip(stringResource(R.string.voice_settings_per_bot_follow_default)) {
                                        save(settings.copy(perBot = settings.perBot - editingBot!!))
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Card {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(R.string.voice_settings_handoff_title), style = InkType.Body)
                                    Text(stringResource(R.string.voice_settings_handoff_desc), style = InkType.Meta)
                                }
                                Switch(checked = settings.handOff, onCheckedChange = { save(settings.copy(handOff = it)) })
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(R.string.voice_settings_subtitles_title), style = InkType.Body)
                                    Text(stringResource(R.string.voice_settings_subtitles_desc), style = InkType.Meta)
                                }
                                Switch(checked = settings.subtitles, onCheckedChange = { save(settings.copy(subtitles = it)) })
                            }
                        }
                    }

                    // Last, since it is long: everything else stays within reach.
                    item {
                        Card {
                            SectionTitle(stringResource(R.string.voice_settings_voice_title), stringResource(R.string.voice_settings_voice_subtitle))
                            Text(stringResource(R.string.voice_settings_voice_count, if (settings.model.koreanVoices) Voice.entries.size else Voice.COMMON.size, settings.voiceFor(editingBot).label),
                                style = InkType.Meta)
                            if (!settings.model.koreanVoices) Text(stringResource(R.string.voice_settings_korean_hint, Voice.KOREAN.size), style = InkType.Meta)
                        }
                    }
                    val chosen = settings.voiceFor(editingBot)
                    if (settings.model.koreanVoices) {
                        item(key = "korean") { VoiceGroup(R.string.voice_settings_korean_voices, Voice.KOREAN.size) }
                        voices(Voice.KOREAN, chosen, ::pickVoice)
                        item(key = "common") { VoiceGroup(R.string.voice_settings_common_voices, Voice.COMMON.size) }
                    }
                    voices(Voice.COMMON, chosen, ::pickVoice)

                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        } }
    }

    override fun onDestroy() {
        preview.stop()
        super.onDestroy()
    }
}

private fun formatSpeed(speed: Float): String {
    val text = if (speed == speed.toInt().toFloat()) "%.1f".format(speed) else "%.2f".format(speed)
    return "${text}x"
}

@Composable
private fun TopBar(playing: Boolean, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 20.dp, top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIcon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.menu_back_cd), filled = true, onClick = onBack)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(stringResource(R.string.menu_voice_title), style = InkType.Title)
            Text(stringResource(if (playing) R.string.voice_settings_previewing else R.string.voice_settings_subtitle), style = InkType.Meta)
        }
        if (playing) TypingDots(color = Ink.Accent)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(BlockShape).background(Ink.Fill).padding(18.dp),
        content = content,
    )
}

@Composable
private fun SectionTitle(title: String, detail: String? = null) {
    Column(Modifier.padding(bottom = 10.dp)) {
        Text(title, style = InkType.Title.copy(fontSize = 17.sp))
        if (detail != null) Text(detail, style = InkType.Meta)
    }
}

@Composable
private fun VoiceGroup(title: Int, count: Int) =
    Text(stringResource(title, count), style = InkType.Label, modifier = Modifier.padding(start = 6.dp, top = 8.dp))

/** [voices] two to a row. */
private fun LazyListScope.voices(voices: List<Voice>, chosen: Voice, onPick: (Voice) -> Unit) = items(voices.chunked(2), key = { it.first().id }) { pair ->
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        pair.forEach { voice -> VoiceCard(voice, selected = chosen == voice, modifier = Modifier.weight(1f)) { onPick(voice) } }
        if (pair.size == 1) Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun VoiceCard(voice: Voice, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Press(onClick, voice.label, modifier = modifier) {
        Row(
            modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                .background(if (selected) Ink.Primary else Ink.Fill)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    voice.label,
                    style = InkType.Body.copy(
                        color = if (selected) Ink.OnPrimary else Ink.Text,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        fontSize = 15.sp,
                    ),
                    maxLines = 1,
                )
                Text(
                    voice.detail,
                    style = InkType.Meta.copy(color = if (selected) Ink.OnPrimary.copy(alpha = 0.75f) else Ink.Muted),
                )
            }
            if (selected) Icon(Icons.Rounded.Check, null, tint = Ink.OnPrimary, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun Chip(label: String, primary: Boolean = false, onClick: () -> Unit) {
    Press(onClick, label) {
        Box(
            Modifier.clip(CircleShape)
                .background(if (primary) Ink.Primary else Ink.FillStrong)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                style = InkType.Label.copy(
                    color = if (primary) Ink.OnPrimary else Ink.Text,
                    fontWeight = FontWeight.Medium,
                ),
            )
        }
    }
}

@Composable
private fun Press(onClick: () -> Unit, label: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val scale = pressScale(interaction)
    Box(
        modifier.graphicsLayer { scaleX = scale; scaleY = scale }
            .semantics { contentDescription = label }
            .clickable(role = androidx.compose.ui.semantics.Role.Button,
                interactionSource = interaction, indication = null, onClick = onClick),
    ) { content() }
}