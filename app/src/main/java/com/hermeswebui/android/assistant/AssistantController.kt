package com.hermeswebui.android.assistant

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import android.net.Network
import android.os.Handler
import android.os.Looper
import com.hermeswebui.android.assistant.voice.VoiceTurn
import com.hermeswebui.android.data.SettingsRepository
import com.hermeswebui.android.webapp.MonitorEndpoint
import com.hermeswebui.android.webapp.SignInGate
import com.hermeswebui.android.webapp.WebappGatewayCoordinator
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The process's one assistant chat. It outlives the panel, so closing and reopening it keeps the
 * conversation and a running answer. Main thread only; every decision is [AssistantMachine]'s.
 */
/** The full model list as far as it has been read. */
data class Catalog(val providers: List<CatalogProvider> = emptyList(), val loading: Boolean = false, val failed: Boolean = false)

class AssistantController private constructor(private val context: Context, private val name: String) {
    private val handler = Handler(Looper.getMainLooper())
    private val repository = SettingsRepository(context)
    private val socket = AssistantSocket(handler, { repository.getSettings("", "").serverUrl }, ::dispatch)
    private val _state = MutableStateFlow(AssistantState())
    val state: StateFlow<AssistantState> = _state
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    /** The unsent text, kept while the panel is closed and across an app restart. */
    val draft = MutableStateFlow(prefs.getString(KEY_DRAFT, "").orEmpty())

    /** Voice calls waiting for a turn's answer, keyed by the turn's id (= the call's submission id). */
    private val voiceTurns = com.hermeswebui.android.assistant.voice.VoiceTurnRegistry()
    val mode = MutableStateFlow(AssistantMode.ASK)
    /** The models starred in Hermes, refreshed on every open; kept so the chip shows at once. */
    val favourites = MutableStateFlow(prefs.getString(KEY_FAVOURITES, "").orEmpty().split('\n').mapNotNull(AssistantModel::parse))
    /** What new chats are created with. */
    val setup = MutableStateFlow(ChatSetup(prefs.getString(KEY_MODEL, null)?.let(AssistantModel::parse), prefs.getString(KEY_EFFORT, null)))
    /** Every signed-in provider's models, read when the user browses beyond the favourites. */
    val catalog = MutableStateFlow(Catalog())
    private var favouritesRead: SignInGate.Handle? = null
    /** Favourites are read once the socket is up, so the read never queues ahead of the ticket. */
    private var favouritesDue = false
    private var catalogRead: SignInGate.Handle? = null

    fun chooseModel(choice: AssistantModel?) {
        setup.value = setup.value.copy(model = choice)
        prefs.edit().putString(KEY_MODEL, choice?.key).apply()
    }

    fun chooseEffort(effort: String?) {
        setup.value = setup.value.copy(effort = effort)
        prefs.edit().putString(KEY_EFFORT, effort).apply()
    }

    private fun refreshFavourites() {
        favouritesRead?.cancel()
        favouritesRead = readApi("/api/ui-preferences") { reply ->
            val list = reply?.let(AssistantProtocol::favourites) ?: return@readApi
            favourites.value = list
            prefs.edit().putString(KEY_FAVOURITES, list.joinToString("\n") { it.key }).apply()
        }
    }

    /** Reads the full model list; a list already read is shown while it refreshes. */
    fun loadCatalog() {
        if (catalog.value.loading) return
        catalog.value = catalog.value.copy(loading = true, failed = false)
        catalogRead?.cancel()
        catalogRead = readApi("/api/model/options") { reply ->
            val providers = reply?.let(AssistantProtocol::catalog)
            catalog.value = if (providers == null) catalog.value.copy(loading = false, failed = catalog.value.providers.isEmpty())
                else Catalog(providers)
        } ?: run { catalog.value = catalog.value.copy(loading = false, failed = true); null }
    }

    /** [done] runs on the main thread with the reply, or null when it failed. Null when no server is set. */
    private fun readApi(
        path: String,
        maxBodyBytes: Int = SignInGate.DEFAULT_MAX_BODY_BYTES,
        done: (org.json.JSONObject?) -> Unit,
    ): SignInGate.Handle? {
        val server = repository.getSettings("", "").serverUrl.takeIf { it.isNotBlank() } ?: return null
        val endpoint = MonitorEndpoint.from(server) ?: return null
        return SignInGate.getJson(endpoint, path, server, maxBodyBytes = maxBodyBytes) { reply -> handler.post { done(reply) } }
    }

    fun setDraft(text: String) {
        if (text == draft.value) return
        draft.value = text
        prefs.edit().putString(KEY_DRAFT, text).apply()
    }
    private val pending = ArrayDeque<AssistantInput>()
    private var dispatching = false
    private var seenProfiles: List<ProfileRow>? = null
    private var shownIds: Set<String> = emptySet()
    /** Photos picked for the next question, by id, in order. */
    val pendingImages = MutableStateFlow<List<String>>(emptyList())
    /** Counts the chats photos were picked in: one that is ready after its chat was left is not put into the next. */
    private var photoRound = 0
    /** Photos still being read and shrunk. */
    val preparing = MutableStateFlow(0)
    private val images = linkedMapOf<String, PreparedImage>()
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "hermes-assistant-images").apply { isDaemon = true } }

    init {
        shedWhenHidden(context)
        context.getSystemService(ConnectivityManager::class.java)?.let { connectivity ->
            runCatching {
                connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                    private var current: Network? = null

                    override fun onAvailable(network: Network) {
                        val previous = current
                        current = network
                        if (previous != null && previous != network) handler.post { dispatch(AssistantInput.NetworkChanged) }
                    }
                })
            }
        }
    }

    /** The server everything here is from; null until one was used. */
    private var server: String? = prefs.getString(KEY_SERVER, null)

    fun show(shown: Boolean) {
        if (shown) noticeServer()
        dispatch(AssistantInput.Shown(shown))
    }

    /**
     * Another server was chosen since the last time: what is open, listed or kept here is of the one before. Its
     * socket is closed at once, so nothing asked from now on goes there. What the user typed stays.
     */
    fun noticeServer() {
        val now = ServerMark.of(repository.getSettings("", "").serverUrl) ?: return
        val before = server
        if (now == before) return
        server = now
        prefs.edit().putString(KEY_SERVER, now).apply()
        if (before == null) return
        if (voiceOwnsChat()) com.hermeswebui.android.assistant.voice.LiveController.running()?.hangUp()
        dispatch(AssistantInput.ServerChanged)
        photoRound++
        pendingImages.value = emptyList()
        trimImages()
        chatsRead?.cancel()
        chatsReads++
        chatsLoading.value = false
        chatsWaiters.clear()
        chats.value = emptyList()
        lastLines.clear()
        avatars.value.keys.toList().forEach(::dropAvatar)
        favourites.value = emptyList()
        catalog.value = Catalog()
        setup.value = ChatSetup()
        prefs.edit().remove(KEY_LAST_LINES).remove(KEY_FAVOURITES).remove(KEY_MODEL).remove(KEY_EFFORT).apply()
        pictures.evictAll()
        BotDirectory.forget(context)
    }

    /**
     * The panel was opened anew (a trigger, a shortcut, the text-selection menu): it starts a new chat.
     * The assistant is for the next quick question; earlier chats are in the Hermes app. An answer still
     * being written when the panel was closed stays, so it can be read.
     */
    fun openFresh() {
        noticeServer()
        dispatch(AssistantInput.NewChat)
        mode.value = AssistantMode.ASK
        // Photos picked for a chat that was left are not carried into the new one, nor those still being read.
        photoRound++
        pendingImages.value = emptyList()
        trimImages()
        favouritesDue = true
        refreshFavouritesWhenReady()
    }

    private fun refreshFavouritesWhenReady() {
        if (!favouritesDue || _state.value.link != AssistantLink.Ready) return
        favouritesDue = false
        refreshFavourites()
    }

    /** Sends [question] with the picked photos; photos alone get a default question. */
    /** Puts a question that waits for the running answer into that answer. */
    fun steer(turnId: String) = dispatch(AssistantInput.Steer(turnId))

    /** Asks [question]; with [now], while an answer is being written, as an instruction for that answer. */
    fun ask(mode: AssistantMode, question: String, now: Boolean = false) {
        val text = question.trim()
        val photos = pendingImages.value
        if (text.isEmpty() && photos.isEmpty()) return
        // A slash command goes as typed; the server decides what it becomes.
        val prompt = if (text.isEmpty()) (if (photos.all { images[it]?.mime != null }) FILE_ONLY_PROMPT else PHOTO_ONLY_PROMPT) else if (mode == AssistantMode.ASK && photos.isEmpty() && SlashCommand.parse(text) != null) text else promptFor(mode, text)
        pendingImages.value = emptyList()
        dispatch(AssistantInput.Ask(UUID.randomUUID().toString(), mode, text, prompt, photos, setup.value, now = now && mode == AssistantMode.ASK))
    }

    /** Reads, shrinks and re-encodes a photo off the main thread, then adds it to the next question. */
    fun addImage(uri: Uri) {
        if (pendingImages.value.size + preparing.value >= MAX_PHOTOS) return
        preparing.value++
        val round = photoRound
        worker.execute {
            val prepared = runCatching { AssistantImages.prepare(context, uri) }.getOrNull()
            handler.post {
                preparing.value--
                if (prepared == null || round != photoRound) return@post
                val id = UUID.randomUUID().toString()
                images[id] = prepared
                pendingImages.value = pendingImages.value + id
                trimImages()
            }
        }
    }

    /** Adds what another app shared or what was picked as a file: photos are shrunk, anything else goes as it is. [onSkipped] hears how many did not make it. */
    fun addShared(uris: List<Uri>, onSkipped: (Int) -> Unit) {
        val room = (MAX_PHOTOS - pendingImages.value.size - preparing.value).coerceAtLeast(0)
        val taken = uris.take(room)
        if (taken.isEmpty()) return onSkipped(uris.size)
        preparing.value += taken.size
        val round = photoRound
        worker.execute {
            val ready = taken.map { uri -> runCatching { if (SharedToBot.isPhoto(context, uri)) AssistantImages.prepare(context, uri) else AssistantImages.file(context, uri) }.getOrNull() }
            handler.post {
                preparing.value -= taken.size
                if (round != photoRound) return@post
                var skipped = uris.size - taken.size
                ready.forEach { item ->
                    if (item == null || !AssistantImages.fits(pendingImages.value.mapNotNull { images[it]?.base64?.length }, item.base64.length)) skipped++
                    else {
                        val id = UUID.randomUUID().toString()
                        images[id] = item
                        pendingImages.value = pendingImages.value + id
                    }
                }
                trimImages()
                if (skipped > 0) onSkipped(skipped)
            }
        }
    }

    fun removeImage(id: String) {
        pendingImages.value = pendingImages.value - id
    }

    fun thumbnail(id: String): ImageBitmap? = images[id]?.thumbnail

    /** What the attached file is called; null when it is a photo. */
    fun fileName(id: String): String? = images[id]?.takeIf { it.mime != null }?.filename

    /** Keeps only photos still to be sent or shown in this chat; each holds its upload bytes. */
    private fun trimImages() {
        val used = pendingImages.value.toSet() + _state.value.turns.flatMap { it.images }
        images.keys.retainAll(used)
    }

    /**
     * Asks a question on behalf of a voice call and hands the answer back through [onDone].
     *
     * The turn is an ordinary chat turn with `surface: "voice-live"`, so the question and answer stay in
     * the conversation and the server can answer for speaking. [submissionId] is the caller's identity
     * for the turn (the voice call's function-call id), which is what pairs an answer with its question.
     */
    fun askVoice(question: String, submissionId: String, onDone: (VoiceTurn) -> Unit) {
        voiceTurns.expect(submissionId, onDone)
        dispatch(AssistantInput.Ask(
            id = submissionId,
            mode = AssistantMode.ASK,
            question = question,
            prompt = question,
            surface = com.hermeswebui.android.assistant.voice.HermesHandOff.SURFACE,
        ))
        settleVoiceWaiters()
    }

    fun cancelVoiceWaiters() = voiceTurns.clear()

    /** Called on every state change: answers the voice call for a turn that finished. */
    private fun settleVoiceWaiters() {
        if (voiceTurns.size == 0) return
        val finished = _state.value.turns.filter {
            it.status == TurnStatus.DONE || it.status == TurnStatus.FAILED || it.status == TurnStatus.STOPPED
        }
        // take() removes only the id it is given: one turn's answer can never be delivered to another's call.
        val due = finished.mapNotNull { turn -> voiceTurns.take(turn.id)?.let { turn to it } }
        due.forEach { (turn, done) ->
            when (turn.status) {
                TurnStatus.DONE -> done(VoiceTurn(turn.answer, null))
                TurnStatus.STOPPED -> done(VoiceTurn(null, "사용자가 멈췄어요"))
                else -> done(VoiceTurn(null, turn.error ?: "Hermes가 답하지 못했어요"))
            }
        }
    }

    /** SOUL.md를 서버에서 다시 읽는다(읽기 전용). 통화를 걸 때마다 부른다. */
    fun refreshSoul() = dispatch(AssistantInput.RefreshSoul(state.value.profile))

    /** 서버의 SOUL.md 본문. 없으면 빈 문자열. 화면에는 절대 그리지 않는다. */
    fun soulText(): String = state.value.souls[state.value.profile ?: ""] ?: ""

    /** What the open chat's bot is for, as its page says; empty when it says nothing. */
    fun roleText(): String = state.value.roles[state.value.profile ?: ""] ?: ""

    /** The call's live lines, in the conversation, as they are spoken. Display only. */
    private val voiceEcho = mutableListOf<String>()

    /** One spoken line, shown at once: the same transcript the call screen is already drawing. */
    fun appendVoiceLine(me: Boolean, text: String) {
        if (text.isBlank()) return
        val id = "voice-echo-" + UUID.randomUUID()
        voiceEcho += id
        dispatch(AssistantInput.VoiceEcho(id, me, text))
    }

    /**
     * Leaves the call in a session.
     *
     * A local note is not a session: it lives only in the app's memory, so a refresh showed nothing and
     * the call was nowhere. The transcript is submitted as an ordinary turn, so the server stores it, the
     * sidebar lists it, and it is still there after a restart. Its answer is a summary to read, so unlike a
     * question asked in the call it is not marked `voice-live`.
     */
    fun recordVoiceCall(text: String) {
        // The live lines were a preview of this record: they go, so the call appears once.
        if (voiceEcho.isNotEmpty()) {
            dispatch(AssistantInput.ClearVoiceEcho(voiceEcho.toList()))
            voiceEcho.clear()
        }
        if (text.isBlank()) return
        dispatch(AssistantInput.Ask(
            id = UUID.randomUUID().toString(),
            mode = AssistantMode.ASK,
            question = text,
            prompt = text,
        ))
    }

    fun stop() = dispatch(AssistantInput.Stop)

    fun again(turnId: String) = dispatch(AssistantInput.Again(turnId, UUID.randomUUID().toString()))

    fun newChat() {
        photoRound++
        dispatch(AssistantInput.NewChat)
        trimImages()
    }

    fun retry() = dispatch(AssistantInput.Retry)

    /** The slash menu opened; its rows are read once per bot and kept. */
    fun loadSlash() = dispatch(AssistantInput.LoadSlash)

    fun refreshProfiles() = dispatch(AssistantInput.RefreshProfiles)

    /**
     * A new chat with [name]'s bot. Another chat can always be opened; [leave] only says the question or
     * answer on screen may go on without it. False only while a live call owns this chat.
     */
    fun selectProfile(name: String?, leave: Boolean = false): Boolean {
        noticeServer()
        if (!canLeave(leave)) return false
        val unsent = unsentTurns()
        dispatch(AssistantInput.SelectProfile(name, leave))
        photoRound++
        if (!keepUnsent(unsent)) pendingImages.value = emptyList()
        trimImages()
        return true
    }

    private fun voiceOwnsChat() = this === Companion.chats &&
        com.hermeswebui.android.assistant.voice.LiveController.running() != null

    /** A live call owns this chat until it ends; every other chat can be opened, whatever is being sent. */
    private fun canLeave(leave: Boolean) = !voiceOwnsChat() && (!_state.value.busy || leave)

    private fun unsentTurns() = _state.value.turns.filter { it.status == TurnStatus.QUEUED }

    /**
     * What this chat never sent goes back to the field: nothing else holds it once the chat is left. A
     * question the socket already had is not touched: the server's transcript is its record. Text or
     * photos the user is preparing now stay, and nothing is restored over them.
     */
    private fun keepUnsent(unsent: List<AssistantTurn>): Boolean {
        if (unsent.isEmpty() || _state.value.unsentQuestions.isNotEmpty()) return false
        if (draft.value.isNotBlank() || pendingImages.value.isNotEmpty()) return false
        setDraft(unsent.mapNotNull { turn -> turn.question.takeIf { it.isNotBlank() } }.joinToString("\n"))
        val photos = unsent.flatMap { turn -> turn.images }
        if (photos.isNotEmpty()) pendingImages.value = photos
        return true
    }

    /** Each bot's picture by profile name. The files are kept, so the pictures show before the socket is up. */
    val avatars = MutableStateFlow<Map<String, ImageBitmap>>(emptyMap())
    private val avatarDir = java.io.File(context.filesDir, "bot-avatars")

    private fun avatarFile(profile: String) = BotDirectory.avatarFile(context, profile)

    /** Reads the kept pictures off the main thread; called once when the chats screen is created. */
    fun loadAvatars() {
        if (avatars.value.isNotEmpty()) return
        worker.execute {
            val read = avatarDir.listFiles().orEmpty().mapNotNull { file ->
                decodeAvatar(runCatching { file.readBytes() }.getOrNull() ?: return@mapNotNull null)?.let { file.name.removeSuffix(".img") to it }
            }.toMap()
            handler.post { if (read.isNotEmpty()) avatars.value = read + avatars.value }
        }
    }

    /** Takes [profile]'s picture away, here and from what is kept. */
    fun dropAvatar(profile: String) {
        val key = avatarKey(profile)
        avatars.value = avatars.value - key
        worker.execute { runCatching { avatarFile(profile).delete() } }
    }

    /** Shows and keeps [profile]'s picture. */
    fun keepAvatar(profile: String, dataUrl: String) {
        worker.execute {
            val bytes = runCatching { android.util.Base64.decode(dataUrl.substringAfter("base64,", ""), android.util.Base64.DEFAULT) }.getOrNull()
                ?.takeIf { it.isNotEmpty() && it.size <= MAX_AVATAR_BYTES } ?: return@execute
            val image = decodeAvatar(bytes) ?: return@execute
            val file = avatarFile(profile)
            // The server sends every picture with each connection; a file that did not change keeps its date.
            runCatching { if (!file.isFile || file.length() != bytes.size.toLong() || !file.readBytes().contentEquals(bytes)) { avatarDir.mkdirs(); file.writeBytes(bytes) } }
            handler.post { avatars.value = avatars.value + (file.name.removeSuffix(".img") to image) }
        }
    }

    /** A bot's kept picture; [avatars] is keyed by the file-safe form of the profile name. */
    fun avatarKey(profile: String): String = avatarFile(profile).name.removeSuffix(".img")

    private fun decodeAvatar(bytes: ByteArray): ImageBitmap? = runCatching {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 512) sample *= 2
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
            ?.asImageBitmap()
    }.getOrNull()

    /** Callers waiting for a source that is being fetched, so one image is fetched once. */
    private val waiting = mutableMapOf<String, MutableList<(ImageBitmap?) -> Unit>>()
    private val imageCancels = mutableMapOf<String, () -> Unit>()
    private val fetcher = Executors.newFixedThreadPool(2) { Thread(it, "hermes-chat-images").apply { isDaemon = true } }

    /**
     * The image a message names: a `data:` URL, a web address, or a file on the Hermes machine, read with
     * the sign-in. [done] runs on the main thread, with null when it cannot be read. Returns a cancel handle.
     */
    fun loadImage(source: String, done: (ImageBitmap?) -> Unit): () -> Unit = loadPicture(source, _state.value.profile, AssistantMedia.SCREEN, done)

    /** As [loadImage], for the bot [profile] whose file it is, at most [side] pixels long. */
    fun loadPicture(source: String, profile: String?, side: Int, done: (ImageBitmap?) -> Unit): () -> Unit {
        // Two bots can each have a file of the same name in a place of their own.
        val key = "$side/${profile.orEmpty()}/$source"
        pictures.get(key)?.let {
            done(it)
            return {}
        }
        val cancel: () -> Unit = {
            handler.post {
                val waiters = waiting[key]
                if (waiters != null) {
                    waiters.remove(done)
                    if (waiters.isEmpty()) {
                        waiting.remove(key)
                        imageCancels.remove(key)?.invoke()
                    }
                }
            }
        }
        waiting[key]?.let {
            it += done
            return cancel
        }
        waiting[key] = mutableListOf(done)
        imageCancels[key] = fetchBytes(source, profile) { bytes ->
            if (!waiting.containsKey(key)) return@fetchBytes
            fetcher.execute {
                val image = bytes?.let { AssistantMedia.picture(it, side) }
                handler.post {
                    imageCancels.remove(key)
                    image?.let { pictures.put(key, it) }
                    waiting.remove(key)?.forEach { it(image) }
                }
            }
        }
        return cancel
    }

    /**
     * Saves the image to the phone's gallery (Pictures/Hermes) at the size the server keeps it, in its own
     * format. [done] runs on the main thread with whether it was saved.
     */
    fun saveImage(source: String, done: (Boolean) -> Unit) = saveImage(source, _state.value.profile, done)

    fun saveImage(source: String, profile: String?, done: (Boolean) -> Unit) {
        fetchBytes(source, profile) { bytes ->
            if (bytes == null) return@fetchBytes done(false)
            fetcher.execute {
                val saved = runCatching { writeToGallery(bytes) }.getOrDefault(false)
                handler.post { done(saved) }
            }
        }
    }

    private fun writeToGallery(bytes: ByteArray): Boolean {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val mime = bounds.outMimeType ?: return false
        val extension = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "jpg"
        val name = "hermes-${java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())}.$extension"
        val resolver = context.contentResolver
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
                put(android.provider.MediaStore.Images.Media.MIME_TYPE, mime)
                put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES + "/Hermes")
                put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            return runCatching {
                resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("no stream")
                resolver.update(uri, android.content.ContentValues().apply { put(android.provider.MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
                true
            }.getOrElse {
                resolver.delete(uri, null, null)
                false
            }
        }
        // Android 9 and older would need broad storage access, which this app does not ask for.
        return false
    }

    /** The bytes an image source names, read on the main thread's behalf; [done] runs on the main thread. Returns a cancel function. */
    private fun fetchBytes(source: String, profile: String?, done: (ByteArray?) -> Unit): () -> Unit {
        val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        var handle: SignInGate.Handle? = null
        val finish: (ByteArray?) -> Unit = { bytes ->
            if (!cancelled.get()) {
                handler.post {
                    if (!cancelled.get()) done(bytes?.takeIf { it.size <= MAX_MEDIA_BYTES })
                }
            }
        }
        when {
            source.startsWith("data:") -> fetcher.execute {
                if (!cancelled.get()) finish(AssistantMedia.decodeDataUrl(source))
            }
            source.startsWith("http://") || source.startsWith("https://") -> {
                // Route remote HTTP(S) image URLs through the Hermes server proxy instead of opening
                // direct phone-to-third-party connections (prevents IP leaks, LAN SSRF, and unbounded reads).
                val proxyPath = mediaProxyPath(source)
                if (proxyPath == null) {
                    finish(null)
                } else {
                    handle = readApi(proxyPath, maxBodyBytes = MAX_MEDIA_PROXY_JSON_BYTES) { reply ->
                        if (cancelled.get()) return@readApi
                        val dataUrl = (reply?.opt("dataUrl") ?: reply?.opt("data_url")) as? String
                        if (dataUrl == null) {
                            finish(null)
                        } else {
                            fetcher.execute { if (!cancelled.get()) finish(AssistantMedia.decodeDataUrl(dataUrl)) }
                        }
                    }
                    if (handle == null) finish(null)
                }
            }
            else -> {
                val path = if (source.startsWith("file://")) runCatching { java.net.URI(source).path }.getOrNull() ?: source.removePrefix("file://") else source
                val encoded = java.net.URLEncoder.encode(path, "UTF-8")
                val scope = profile?.let { "&profile=" + java.net.URLEncoder.encode(it, "UTF-8") }.orEmpty()
                handle = readApi("/api/fs/read-data-url?path=$encoded$scope") { reply ->
                    if (cancelled.get()) return@readApi
                    val dataUrl = reply?.opt("dataUrl") as? String
                    if (dataUrl != null) {
                        fetcher.execute { if (!cancelled.get()) finish(AssistantMedia.decodeDataUrl(dataUrl)) }
                    } else {
                        // Older servers serve their media folders only through /api/media.
                        handle = readApi("/api/media?path=$encoded") { media ->
                            if (cancelled.get()) return@readApi
                            val fallbackUrl = media?.opt("data_url") as? String
                            if (fallbackUrl == null) finish(null)
                            else fetcher.execute { if (!cancelled.get()) finish(AssistantMedia.decodeDataUrl(fallbackUrl)) }
                        }
                        if (handle == null) finish(null)
                    }
                }
                if (handle == null) finish(null)
            }
        }
        return {
            cancelled.set(true)
            handle?.cancel()
        }
    }

    /** The recent chats of every profile, kept so the list shows at once on the next open. */
    val chats = MutableStateFlow(emptyList<ChatRow>())
    val chatsLoading = MutableStateFlow(false)
    private var chatsRead: SignInGate.Handle? = null

    private val chatsWaiters = mutableListOf<() -> Unit>()
    private var chatsReads = 0

    /** Reads the list again. [done] runs when a read ends, also when a newer read replaced this one. */
    fun refreshChats(done: (() -> Unit)? = null) {
        done?.let(chatsWaiters::add)
        fun finished() {
            chatsLoading.value = false
            val waiting = chatsWaiters.toList()
            chatsWaiters.clear()
            waiting.forEach { it() }
        }
        chatsRead?.cancel()
        chatsLoading.value = true
        // A reply already queued when a newer read replaced it is dropped; only the newest one lands.
        val read = ++chatsReads
        chatsRead = readApi(AssistantProtocol.SIDEBAR_PATH) { reply ->
            if (read != chatsReads) return@readApi
            reply?.let(AssistantProtocol::sidebar)?.let {
                chats.value = decorate(it)
                BotDirectory.noteChats(it)
            }
            finished()
        } ?: run { finished(); null }
    }

    /** The chats an answer is being written in: this screen's own, and those the background monitor follows. */
    private fun runningIds(): Set<String> {
        val current = _state.value
        val own = if (current.activeTurn != null) setOfNotNull(current.storedId, current.openedId) else emptySet()
        return own + WebappGatewayCoordinator.obtain(context).runningStoredIds()
    }

    /** The list as the app shows it: each row's newest line, and whether an answer is being written in it. */
    private fun decorate(rows: List<ChatRow>): List<ChatRow> {
        val running = runningIds()
        return rows.map { row ->
            val line = lastLines[row.id]
            val busy = row.id in running
            if ((line == null || line == row.preview) && busy == row.running) row else row.copy(preview = line ?: row.preview, running = busy)
        }
    }

    /** A turn began or ended: the rows' running marks follow at once. */
    private fun syncRunning() {
        val rows = chats.value
        if (rows.isEmpty()) return
        // Every word of an answer comes by here; the list only changes when a chat begins or ends being written in.
        val running = runningIds()
        if (rows === syncedRows && running == syncedRunning) return
        syncedRunning = running
        val next = decorate(rows)
        if (next != rows) chats.value = next
        syncedRows = chats.value
    }

    private var syncedRows: List<ChatRow>? = null
    private var syncedRunning: Set<String> = emptySet()

    /*
     * The server's preview of a chat is the head of its first question and never changes. The list shows
     * the newest line instead for every chat this phone has shown: the line is kept here by chat id.
     */
    private val lastLines: MutableMap<String, String> = runCatching {
        org.json.JSONObject(prefs.getString(KEY_LAST_LINES, "{}").orEmpty()).let { saved -> saved.keys().asSequence().associateWith { saved.optString(it) }.toMutableMap() }
    }.getOrDefault(mutableMapOf())

    /** Keeps the newest line of the chat on screen once nothing is being written in it. */
    private fun rememberLastLine() {
        val current = _state.value
        if (current.busy) return
        val turn = current.turns.lastOrNull()
        val text = (turn?.answer?.takeIf { it.isNotBlank() } ?: turn?.question?.takeIf { it.isNotBlank() } ?: current.history.lastOrNull { it.role != HistoryRole.NOTICE }?.text)
            // Of a file that was handed over, its name.
            ?.let(AssistantMedia::named)
            ?.let(AssistantMarkdown::plain)?.take(160)?.takeIf { it.isNotBlank() } ?: return
        val ids = setOfNotNull(current.storedId, current.openedId)
        if (ids.isEmpty() || ids.all { lastLines[it] == text }) return
        ids.forEach { lastLines[it] = text }
        while (lastLines.size > MAX_LAST_LINES) lastLines.remove(lastLines.keys.first())
        val snapshot = HashMap(lastLines)
        worker.execute {
            prefs.edit().putString(KEY_LAST_LINES, org.json.JSONObject(snapshot as Map<*, *>).toString()).apply()
        }
        chats.value = decorate(chats.value)
    }

    /** Opens [row]; a chat of the server's own profile is reached without naming the profile. */
    fun openChat(row: ChatRow, leave: Boolean = false): Boolean {
        if (!canLeave(leave)) return false
        val own = _state.value.profiles.firstOrNull { it.own }?.name
        val profile = row.profile?.takeUnless { it == own || (own == null && row.defaultProfile) }
        val unsent = unsentTurns()
        dispatch(AssistantInput.OpenChat(row.id, row.title, profile, leave))
        photoRound++
        if (!keepUnsent(unsent)) pendingImages.value = emptyList()
        trimImages()
        return true
    }

    fun approve(request: com.hermeswebui.android.webapp.RpcId, allow: Boolean) = dispatch(AssistantInput.Approve(request, allow))
    /** Allows it for as long as [choice] says. */
    fun allow(request: com.hermeswebui.android.webapp.RpcId, choice: com.hermeswebui.android.webapp.ApprovalChoice) = dispatch(AssistantInput.Approve(request, allow = true, choice))

    fun answerClarify(request: com.hermeswebui.android.webapp.RpcId, answers: Map<String, String>) =
        dispatch(AssistantInput.AnswerClarify(request, answers))

    private fun dispatch(input: AssistantInput) {
        if (voiceOwnsChat() && (input is AssistantInput.SelectProfile ||
            input is AssistantInput.OpenChat || input is AssistantInput.NewChat)) return
        pending.addLast(input)
        if (dispatching) return
        dispatching = true
        try {
            while (pending.isNotEmpty()) {
                val input = pending.removeFirst()
                val previous = _state.value
                val (next, effects) = AssistantMachine.reduce(previous, input)
                _state.value = next
                effects.forEach(::execute)
            }
            syncShown()
            noteRunning()
            _state.value.profiles.let { rows ->
                if (rows !== seenProfiles) {
                    seenProfiles = rows
                    BotDirectory.keep(context, rows)
                    // A picture taken away on another device goes from here too.
                    rows.filter { !it.hasAvatar && avatarKey(it.name) in avatars.value }.forEach { dropAvatar(it.name) }
                }
            }
            rememberLastLine()
            syncRunning()
            refreshFavouritesWhenReady()
            settleVoiceWaiters()
        } finally {
            dispatching = false
        }
    }

    // Temporary diagnostics: never record payloads, identifiers, URLs, or server-provided text.
    private fun execute(effect: AssistantEffect) {
        when (effect) {
            is AssistantEffect.Mint -> socket.mint(effect.gen)
            is AssistantEffect.Dial -> socket.dial(effect.gen, effect.ticket)
            is AssistantEffect.Send -> {
                val sent = socket.send(effect.gen, effect.frame)
                if (!sent) dispatch(AssistantInput.Closed(effect.gen))
            }
            is AssistantEffect.Attach -> {
                val image = images[effect.imageId]
                if (image == null) dispatch(AssistantInput.Received(effect.gen,
                    AssistantFrame.Reply(effect.id, errorCode = -1, errorMessage = "사진을 다시 골라 주세요")))
                else if (!socket.send(effect.gen,
                        if (image.mime == null) AssistantProtocol.attachImage(effect.id, effect.sessionId, image.base64, image.filename, _state.value.profile)
                        else AssistantProtocol.attachFile(effect.id, effect.sessionId, image.base64, image.mime, image.filename, _state.value.profile))) {
                    dispatch(AssistantInput.Closed(effect.gen))
                }
            }
            is AssistantEffect.Close -> socket.close(effect.gen)
            is AssistantEffect.RetryAfter -> socket.retryAfter(effect.gen, effect.delayMs)
            is AssistantEffect.Avatar -> keepAvatar(effect.profile, effect.data)
            is AssistantEffect.Prefill -> setDraft(effect.text)
            is AssistantEffect.LingerAfter -> handler.postDelayed({ dispatch(AssistantInput.LingerDue(effect.token)) }, effect.delayMs)
        }
    }

    /** The background monitor stays quiet about the chat the panel is showing. */
    private fun syncShown() {
        val current = _state.value
        val ids = if (current.shown) setOfNotNull(current.runtimeId, current.storedId) else emptySet()
        if (ids == shownIds) return
        shownIds = ids
        shownOnScreen(context, name, ids)
    }

    /** What the background monitor was last told of this chat. */
    private var noted: Triple<String, String, Boolean>? = null

    /** Tells the monitor that an answer began or ended here, so leaving right after asking loses no notification. */
    private fun noteRunning() {
        val current = _state.value
        val runtime = current.runtimeId ?: return
        val stored = current.storedId ?: return
        val now = Triple(runtime, stored, current.activeTurn != null)
        if (now == noted) return
        noted = now
        WebappGatewayCoordinator.obtain(context).noteRunning(runtime, stored, now.third, current.bot?.name ?: current.profile)
    }

    companion object {
        @Volatile private var shared: AssistantController? = null
        @Volatile private var chats: AssistantController? = null
        /** The chats each screen shows; the background monitor stays quiet about all of them. Main thread only. */
        private val shownByScreen = mutableMapOf<String, Set<String>>()

        internal fun shownOnScreen(context: Context, screen: String, ids: Set<String>) {
            shownByScreen[screen] = ids
            WebappGatewayCoordinator.obtain(context).setShownElsewhere(shownByScreen.values.flatten().toSet())
        }

        /** The quick panel's chat. */
        fun obtain(context: Context): AssistantController = shared ?: synchronized(this) {
            shared ?: AssistantController(context.applicationContext, "hermes_assistant").also { shared = it }
        }

        /** The full chat screen's own chat and socket, so the panel and the screen never share a conversation. */
        fun obtainChats(context: Context): AssistantController = chats ?: synchronized(this) {
            chats ?: AssistantController(context.applicationContext, "hermes_chats").also { chats = it }
        }

        /** The chosen server may have changed: whoever keeps something of it looks. */
        fun noticeServers() {
            shared?.noticeServer()
            chats?.noticeServer()
        }

        private const val KEY_SERVER = "server"
        private const val MAX_PHOTOS = 4
        private const val MAX_AVATAR_BYTES = 8 * 1024 * 1024
        private const val MIN_PICTURE_CACHE_BYTES = 16 * 1024 * 1024
        private const val MAX_PICTURE_CACHE_BYTES = 48 * 1024 * 1024
        internal const val MAX_MEDIA_BYTES = 16 * 1024 * 1024
        internal const val MAX_MEDIA_PROXY_JSON_BYTES = 24 * 1024 * 1024

        /** Computes the single app-wide bitmap cache budget (1/8 of JVM heap, clamped to 16..48 MB). */
        internal fun pictureCacheBytes(maxHeapBytes: Long): Int =
            (maxHeapBytes / 8L).coerceIn(MIN_PICTURE_CACHE_BYTES.toLong(), MAX_PICTURE_CACHE_BYTES.toLong()).toInt()

        /** One shared image cache across all AssistantController instances (panel + full chat screen). */
        private val pictures = object : android.util.LruCache<String, ImageBitmap>(pictureCacheBytes(Runtime.getRuntime().maxMemory())) {
            override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
        }

        private var shedding = false

        /**
         * The app stays in memory while it watches for news in the background. Out of sight it keeps only the last
         * few pictures, so Android has less reason to end it.
         */
        private fun shedWhenHidden(context: Context) {
            if (shedding) return
            shedding = true
            context.registerComponentCallbacks(object : android.content.ComponentCallbacks2 {
                override fun onTrimMemory(level: Int) {
                    pictureBytesKept(level)?.let { bytes ->
                        pictures.trimToSize(bytes)
                        Diagrams.shed(bytes / 2)
                    }
                }
                override fun onConfigurationChanged(newConfig: android.content.res.Configuration) = Unit
                @Deprecated("Deprecated in Java")
                override fun onLowMemory() {
                    pictures.evictAll()
                    Diagrams.shed(0)
                }
            })
        }

        /** What the picture cache may keep at a trim [level]; null leaves it as it is. */
        internal fun pictureBytesKept(level: Int): Int? = when {
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> 0
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> 8 * 1024 * 1024
            else -> null
        }

        /** Returns the Hermes media proxy path for http/https URLs, or null for unsupported schemes. */
        internal fun mediaProxyPath(source: String): String? {
            val trimmed = source.trim()
            val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme != "http" && scheme != "https") return null
            if (uri.host.isNullOrBlank()) return null
            return "/api/media/proxy?url=" + java.net.URLEncoder.encode(trimmed, "UTF-8")
        }

        /** Reads up to [maxBytes] from [input], returning null if the stream exceeds the cap. */
        internal fun readBytesBounded(input: java.io.InputStream, maxBytes: Int = MAX_MEDIA_BYTES): ByteArray? =
            SignInGate.readBytesBounded(input, maxBytes)

        /**
         * Parses a media proxy JSON stream using the exact bounded reader used by [SignInGate.getJson]
         * and enforces [maxDecodedBytes] on the decoded data URL payload.
         */
        internal fun decodeMediaProxyStream(
            input: java.io.InputStream,
            maxBodyBytes: Int = MAX_MEDIA_PROXY_JSON_BYTES,
            maxDecodedBytes: Int = MAX_MEDIA_BYTES,
            decode: (String) -> ByteArray? = AssistantMedia::decodeDataUrl,
        ): ByteArray? {
            val body = SignInGate.readBodyStringBounded(input, maxBodyBytes) ?: return null
            val json = runCatching { org.json.JSONTokener(body).nextValue() as? org.json.JSONObject }.getOrNull() ?: return null
            val dataUrl = (json.opt("dataUrl") ?: json.opt("data_url")) as? String ?: return null
            return decode(dataUrl)?.takeIf { it.size <= maxDecodedBytes }
        }
        private const val KEY_DRAFT = "draft"
        private const val KEY_LAST_LINES = "last_lines"
        private const val MAX_LAST_LINES = 300
        private const val KEY_MODEL = "model"
        private const val KEY_EFFORT = "effort"
        private const val KEY_FAVOURITES = "favourites"
        const val PHOTO_ONLY_PROMPT = "이 사진을 보고 무엇인지 설명해 줘."
        const val FILE_ONLY_PROMPT = "이 파일을 보고 무엇인지 알려 줘"

        fun promptFor(mode: AssistantMode, text: String): String = when (mode) {
            AssistantMode.ASK -> text
            AssistantMode.SEARCH -> "웹에서 최신 정보를 검색해서 답해 줘. 참고한 출처 링크도 같이 알려 줘.\n\n$text"
            AssistantMode.TRANSLATE -> "다음 글을 번역해 줘. 한국어가 아니면 자연스러운 한국어로, 한국어면 자연스러운 영어로 옮겨 줘. " +
                "설명 없이 번역문만 답해 줘.\n\n$text"
            AssistantMode.SUMMARY -> "다음 내용을 핵심만 세 줄로 요약해 줘.\n\n$text"
        }
    }
}
