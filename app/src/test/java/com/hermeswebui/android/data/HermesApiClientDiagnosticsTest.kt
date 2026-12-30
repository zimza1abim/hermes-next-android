package com.hermeswebui.android.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HermesApiClientDiagnosticsTest {

    @Test
    fun `buildDiagnostics masks credentials, sensitive query params, fragments, and location header`() {
        val diag = HermesApiClient.buildDiagnostics(
            probedUrl = "https://admin:s3cr3t@example.test:8443/api/health?token=tok999&mode=json#section",
            httpStatus = 502,
            contentType = "text/plain",
            serverHeader = "nginx",
            locationHeader = "https://user:pw@example.test/login?ticket=t123&next=/",
            body = "Bad gateway",
        )

        assertTrue(diag.contains("Probed: https://example.test:8443/api/health?token=REDACTED&mode=json"))
        assertTrue(diag.contains("Location: https://example.test/login?ticket=REDACTED&next=/"))
        assertTrue(diag.contains("HTTP: 502"))
        assertFalse(diag.contains("admin") || diag.contains("s3cr3t"))
        assertFalse(diag.contains("tok999"))
        assertFalse(diag.contains("#section"))
        assertFalse(diag.contains("user") || diag.contains("pw") || diag.contains("t123"))
    }

    @Test
    fun `buildDiagnostics records safe redirect origin without leaking query secrets on 3xx`() {
        val diag = HermesApiClient.buildDiagnostics(
            probedUrl = "https://example.test/api/health",
            httpStatus = 302,
            contentType = null,
            serverHeader = null,
            locationHeader = "https://sso.example.test/auth?secret=abc123",
            body = "",
        )

        assertTrue(diag.contains("HTTP: 302"))
        assertTrue(diag.contains("Redirect origin: https://sso.example.test"))
        assertFalse(diag.contains("abc123"))
    }
}
