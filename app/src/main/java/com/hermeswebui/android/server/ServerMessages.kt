package com.hermeswebui.android.server

import android.content.Context
import androidx.annotation.StringRes
import com.hermeswebui.android.R
import com.hermeswebui.android.data.HermesApiClient

/** What a server check found, in the phone's language. [HermesApiClient] has no resources, so it says it in English. */
internal object ServerMessages {
    private val known: Map<String, Int> = mapOf(
        "This URL points to your Android device itself. Use your Hermes server's LAN hostname or IP instead of localhost/127.0.0.1." to R.string.srv_localhost,
        "Could not find that host. Check the server name and try again." to R.string.srv_no_host,
        "Could not connect to this server. Check that Hermes is running and reachable from Android." to R.string.srv_refused,
        "The server took too long to respond. Check that Hermes finished starting up and try again." to R.string.srv_timeout,
        "Could not connect securely. Check whether this Hermes server should use http:// instead of https://." to R.string.srv_tls,
        "Could not reach this Hermes server. Check the URL, scheme, and whether the server is online." to R.string.srv_unreachable,
        "Hermes requires sign-in before Android can verify /api/status. Open the server in the app or browser and sign in, then try again." to R.string.srv_sign_in,
        "This server redirected the status check. Sign in before Android can verify Hermes." to R.string.srv_redirected_sign_in,
        "This URL redirected instead of returning Hermes status directly. Use the final server URL instead." to R.string.srv_redirected,
        "Hermes responded, but it is not ready yet. Finish the server's initial setup and try again." to R.string.srv_not_ready,
        "This URL responded, but it does not expose the /api/status endpoint of a Hermes server." to R.string.srv_no_status,
        "Hermes returned an unreadable status response." to R.string.srv_unreadable,
        "This server responded, but it does not look like a ready Hermes server. Check the URL and finish setup first." to R.string.srv_not_hermes_setup,
        "This Hermes server is still in initial setup. Finish setup in the browser before adding it in Android." to R.string.srv_initial_setup,
        "This Hermes server is not ready yet. Finish setup and wait for startup to complete before adding it." to R.string.srv_starting,
        "Hermes server is reachable." to R.string.srv_ok,
        "This server responded, but it does not look like a ready Hermes server." to R.string.srv_not_hermes,
    )
    private val http = Regex("Hermes returned HTTP (\\d+) from /api/status\\..*")
    private val moved = Regex("This server redirects to (\\S+)\\. Use (\\S+) as the server URL instead\\.")

    /** The text for [message] and what goes into it; null when the check says something new. */
    fun find(message: String): Pair<Int, List<String>>? {
        known[message]?.let { return it to emptyList() }
        http.matchEntire(message)?.let { return R.string.srv_http to it.groupValues.drop(1) }
        moved.matchEntire(message)?.let { return R.string.srv_use_other to it.groupValues.drop(1) }
        return null
    }

    fun of(context: Context, result: HermesApiClient.ServerReadinessResult): String {
        val (text: Int, parts: List<String>) = find(result.message) ?: return result.message
        return context.getString(text, *parts.toTypedArray())
    }
}
