package com.hermeswebui.android.core.network

import java.net.URI

/** Keep the configured mount path, including existing percent escapes. */
fun webUiEndpoint(baseUrl: String, endpoint: String): URI {
    val base = URI(baseUrl.trim())
    require(base.scheme?.lowercase() in setOf("http", "https"))
    require(base.rawAuthority != null)
    val mount = base.rawPath.orEmpty().trimEnd('/')
    return URI("${base.scheme}://${base.rawAuthority}$mount/${endpoint.removePrefix("/")}")
}
