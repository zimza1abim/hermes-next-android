package com.hermeswebui.android.webapp

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Follows a redirect only where the sign-in belongs: to the same server, or from its plain address to its secure one.
 * OkHttp itself would take the cookie along to whatever host a reply names, a proxy's sign-in page for one.
 */
internal object SameServerRedirects : Interceptor {
    private const val MOST = 5
    private val CODES = setOf(301, 302, 303, 307, 308)

    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        var reply = chain.proceed(request)
        repeat(MOST) {
            if (reply.code !in CODES) return reply
            val to = reply.header("Location")?.let(request.url::resolve)?.takeIf { sameServer(request.url, it) } ?: return reply
            reply.close()
            request = request.newBuilder().url(to).apply { if (reply.code == 303 && request.method != "HEAD") get() }.build()
            reply = chain.proceed(request)
        }
        return reply
    }

    fun sameServer(from: HttpUrl, to: HttpUrl): Boolean = from.host == to.host &&
        ((from.scheme == to.scheme && from.port == to.port) || (!from.isHttps && to.isHttps && (to.port == 443 || to.port == from.port)))
}
