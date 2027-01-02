package com.hermeswebui.android.assistant

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import java.io.File
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import com.hermeswebui.android.MainActivity
import com.hermeswebui.android.assistant.voice.VoiceActivity
import com.hermeswebui.android.background.HermesKeepAliveService
import com.hermeswebui.android.launcher.AppShortcuts
import com.hermeswebui.android.launcher.LauncherIconManager

/**
 * The assistant panel over whatever app was open. It runs in its own task, so closing it returns to
 * that app. Started by `hermes://assistant`, an explicit intent (Tasker, Modes and Routines) or the
 * text-selection menu.
 */
class AssistantActivity : com.hermeswebui.android.SecureNativeActivity() {
    private val controller by lazy { AssistantController.obtain(this) }
    private val filesOf = lazy { HermesAdmin(this) }
    private val files by filesOf
    /** The text-selection caller can take a translation back in place of its selection. */
    private val replaceable = mutableStateOf(false)
    private var captureUri: Uri? = null
    private val pickPhotos = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { uris ->
        uris.forEach(controller::addImage)
    }
    private val pickFiles = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { AssistantCommon.attach(this, controller, it) }
    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val uri = captureUri
        if (taken && uri != null) controller.addImage(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        edgeToEdge()
        super.onCreate(savedInstanceState)
        HermesFonts.preload(applicationContext)
        captureUri = savedInstanceState?.getString(STATE_CAPTURE)?.let(Uri::parse)
        // The assistant shortcuts live on the launcher icon; publish them once a process even if the main
        // app never opened. Package-manager and shortcut-service calls stay off the panel's first frame.
        if (!shortcutsPublished) {
            shortcutsPublished = true
            val app = applicationContext
            Thread { runCatching { AppShortcuts.publish(app, LauncherIconManager(app).selectedIcon()) } }.start()
        }
        if (savedInstanceState == null) handle(intent)
        setContent {
            val state by controller.state.collectAsState()
            val draft by controller.draft.collectAsState()
            val mode by controller.mode.collectAsState()
            val photos by controller.pendingImages.collectAsState()
            val preparing by controller.preparing.collectAsState()
            val favourites by controller.favourites.collectAsState()
            val setup by controller.setup.collectAsState()
            val catalog by controller.catalog.collectAsState()
            AssistantScreen(
                state = state,
                draft = draft,
                mode = mode,
                photos = photos,
                preparing = preparing,
                replaceable = replaceable.value,
                models = ModelChoice(favourites, setup, catalog),
                actions = actions,
            )
        }
    }

    /** One instance for the activity, so a new state does not hand every part of the panel new callbacks. */
    private val actions by lazy {
        AssistantActions(
                    onDraft = controller::setDraft,
                    onMode = { controller.mode.value = it },
                    onModel = controller::chooseModel,
                    onEffort = controller::chooseEffort,
                    onBrowseModels = controller::loadCatalog,
                    onSend = { send() },
                    onSendNow = { send(now = true) },
                    onSteer = controller::steer,
                    onStop = controller::stop,
                    onAgain = controller::again,
                    onClose = ::close,
                    onNewChat = controller::newChat,
                    onRetry = controller::retry,
                    onApprove = controller::approve,
                    onAllow = controller::allow,
                    onAnswerClarify = controller::answerClarify,
                    onOpenApp = ::openApp,
                    onReplace = ::replace,
                    onPickPhotos = ::pickPhotos,
                    onPickFiles = ::pickFiles,
                    fileName = controller::fileName,
                    onTakePhoto = ::takePhoto,
                    onRemovePhoto = controller::removeImage,
                    thumbnail = controller::thumbnail,
                    loadImage = controller::loadImage,
                    saveImage = controller::saveImage,
                    saveFile = { path, said -> controller.state.value.let { files.download(applicationContext, path, AssistantMedia.fileName(path), it.profile, it.storedId, said) } },
            onSlash = controller::loadSlash,
            onVoice = ::call,
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        captureUri?.let { outState.putString(STATE_CAPTURE, it.toString()) }
    }

    override fun onStart() {
        super.onStart()
        com.hermeswebui.android.webapp.WebappGatewayCoordinator.obtain(this).startBesideChats()
        controller.show(true)
    }

    override fun onStop() {
        controller.show(false)
        super.onStop()
    }

    override fun onDestroy() {
        if (filesOf.isInitialized()) files.close()
        super.onDestroy()
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        controller.openFresh()
        if (intent.action == Intent.ACTION_PROCESS_TEXT) {
            val text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.trim()?.take(MAX_TEXT)
            replaceable.value = !intent.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false)
            if (!text.isNullOrEmpty()) {
                controller.mode.value = AssistantMode.TRANSLATE
                // As with a link: whether a person picked it or an app sent it cannot be told, so sending stays the user's tap.
                controller.setDraft(text)
            }
            return
        }
        replaceable.value = false
        val uri: Uri? = intent.data?.takeIf { it.scheme == "hermes" && it.host == "assistant" }
        val mode = (uri?.getQueryParameter("mode") ?: intent.getStringExtra(EXTRA_MODE))?.let(::parseMode)
        val text = (uri?.getQueryParameter("text") ?: intent.getStringExtra(EXTRA_TEXT))?.trim()?.take(MAX_TEXT)
        if (mode != null) controller.mode.value = mode
        // Another app or a link can only fill the field: sending stays the user's tap.
        if (!text.isNullOrEmpty()) controller.setDraft(text)
        // Opening the camera is not sending: the photo still waits for the user's tap.
        if ((uri?.getQueryParameter("attach") ?: intent.getStringExtra(EXTRA_ATTACH)) == "camera") {
            window.decorView.post { takePhoto() }
        }
    }

    private fun pickPhotos() {
        runCatching { pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            .onFailure { android.widget.Toast.makeText(this, "사진 선택기를 열지 못했어요", android.widget.Toast.LENGTH_SHORT).show() }
    }

    private fun pickFiles() {
        runCatching { pickFiles.launch("*/*") }.onFailure { android.widget.Toast.makeText(this, com.hermeswebui.android.R.string.assistant_file_pick_failed, android.widget.Toast.LENGTH_SHORT).show() }
    }

    /** The camera app writes into the app cache through the file provider; no camera permission is needed. */
    private fun takePhoto() {
        runCatching {
            val uri = AssistantCommon.prepareCaptureUri(this, CAPTURE_PREFIX)
            captureUri = uri
            takePhoto.launch(uri)
        }.onFailure {
            android.widget.Toast.makeText(this, "카메라를 열지 못했어요", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun send(now: Boolean = false) = AssistantCommon.sendDraft(controller, now)

    private fun close() {
        finish()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    private fun replace(text: String) {
        setResult(RESULT_OK, Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, text))
        close()
    }

    /** Opens this chat in the full app; the Webapp page is asked to show it. */
    /** A call lives in the app's chats. It goes on with this panel's chat or starts a new one, whatever was open there. */
    private fun call() {
        val here = controller.state.value
        val chats = AssistantController.obtainChats(this)
        val id = here.storedId
        if (id != null) chats.openChat(ChatRow(id, here.title, null, null, profile = here.profile), leave = true) else chats.selectProfile(here.profile, leave = true)
        VoiceActivity.start(this, chats.state.value.profile)
    }

    private fun openApp() {
        startActivity(AssistantCommon.openWebappIntent(this, controller.state.value, forceWebapp = false))
        close()
    }

    companion object {
        @Volatile private var shortcutsPublished = false
        const val EXTRA_TEXT = "text"
        const val EXTRA_MODE = "mode"
        /** `camera` opens the camera as the panel appears. */
        const val EXTRA_ATTACH = "attach"
        private const val STATE_CAPTURE = "capture"
        private const val CAPTURE_DIR = "upload-captures"
        private const val CAPTURE_PREFIX = "assistant-"
        private const val CAPTURE_TTL_MS = 60 * 60 * 1_000L
        private const val MAX_TEXT = 20_000

        fun parseMode(value: String): AssistantMode? = when (value.trim().lowercase()) {
            "ask" -> AssistantMode.ASK
            "search" -> AssistantMode.SEARCH
            "translate" -> AssistantMode.TRANSLATE
            "summary", "summarize" -> AssistantMode.SUMMARY
            else -> null
        }
    }
}
