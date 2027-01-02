package com.hermeswebui.android.assistant

import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.getValue
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.core.content.FileProvider
import com.hermeswebui.android.MainActivity
import com.hermeswebui.android.background.HermesKeepAliveService
import java.io.File

/**
 * Shared helpers extracted from [ChatActivity]/[AssistantActivity] and [ChatScreen]/[AssistantScreen]/[RoomScreen]
 * so photo capture, Webapp handoff, calm-motion lookup, and link-status checks stay in one place (E2/F3/F4).
 */
internal object AssistantCommon {
    private const val CAPTURE_DIR = "upload-captures"
    private const val CAPTURE_TTL_MS = 60 * 60 * 1_000L

    /** True only while a gateway link is actively establishing a connection (used for blinking status dots). */
    fun isLinkConnecting(link: AssistantLink): Boolean =
        link is AssistantLink.Minting || link is AssistantLink.Connecting || link is AssistantLink.Attaching

    /** Creates a temporary FileProvider URI for camera capture and cleans stale captures in the background. */
    fun prepareCaptureUri(context: Context, prefix: String): Uri {
        val dir = File(context.cacheDir, CAPTURE_DIR).apply { mkdirs() }
        val stale = System.currentTimeMillis() - CAPTURE_TTL_MS
        Thread({
            dir.listFiles { file -> file.name.startsWith(prefix) && file.lastModified() < stale }?.forEach { it.delete() }
        }, "hermes-capture-cleanup").apply { isDaemon = true; start() }
        val file = File(dir, "$prefix${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    /** Hands the files that were picked or shared to [controller], and says how many did not fit. */
    fun attach(context: Context, controller: AssistantController, files: List<Uri>) {
        if (files.isEmpty()) return
        controller.addShared(files) { skipped ->
            android.widget.Toast.makeText(context.applicationContext, context.getString(com.hermeswebui.android.R.string.share_skipped, skipped), android.widget.Toast.LENGTH_LONG).show()
        }
    }

    /** Sends the current draft or pending photos through [controller] and clears the draft. */
    fun sendDraft(controller: AssistantController, now: Boolean = false) {
        val text = controller.draft.value
        if (text.isBlank() && controller.pendingImages.value.isEmpty()) return
        controller.ask(controller.mode.value, text, now)
        controller.setDraft("")
    }

    /** Builds the Intent that opens the Webapp page for sign-in or the current stored chat. */
    fun openWebappIntent(context: Context, state: AssistantState, forceWebapp: Boolean): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(HermesKeepAliveService.ACTION_OPEN_APP)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .apply {
                if (forceWebapp) putExtra(HermesKeepAliveService.EXTRA_WEBAPP, true)
                state.storedId?.let { putExtra(HermesKeepAliveService.EXTRA_OPEN_STORED_ID, it) }
            }
            .putExtra(HermesKeepAliveService.EXTRA_SIGN_IN, state.link == AssistantLink.SignedOut)
}

/** Runs [block] while the screen is in sight, and again when it comes back; nothing of it goes on behind another app or a dark screen. */
@Composable
internal fun WhileShown(vararg keys: Any?, block: suspend () -> Unit) {
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val latest by androidx.compose.runtime.rememberUpdatedState(block)
    androidx.compose.runtime.LaunchedEffect(owner, *keys) { owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { latest() } }
}

/** Whether animations are off on the phone, so reduced-motion users get calm visuals; it follows the setting while a screen is open. */
@Composable
internal fun rememberCalmMotion(): Boolean {
    val context = LocalContext.current
    fun read() = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    val calm = remember(context) { androidx.compose.runtime.mutableStateOf(read()) }
    androidx.compose.runtime.DisposableEffect(context) {
        val watcher = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { calm.value = read() }
        }
        context.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, watcher)
        // It may have changed between the first look and now.
        calm.value = read()
        onDispose { context.contentResolver.unregisterContentObserver(watcher) }
    }
    return calm.value
}

/** String resource resolver so pure helpers can format Android string resources without holding Context directly. */
internal fun interface StringResolver {
    fun get(@androidx.annotation.StringRes id: Int, vararg args: Any): String
}

@Composable
internal fun rememberStringResolver(): StringResolver {
    // Read anew when the phone's language changes, which the context alone does not tell.
    val resources = LocalResources.current
    return remember(resources) {
        StringResolver { id, args -> if (args.isEmpty()) resources.getString(id) else resources.getString(id, *args) }
    }
}
