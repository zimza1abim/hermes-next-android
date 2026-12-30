package com.hermeswebui.android.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class HermesApiClientExceptionDiagnosticsTest {

    @Test
    fun `buildExceptionDiagnostics strips credentials from probedUrl and embedded exception URLs on unreachable path`() {
        val rawProbed = "https://alice:topsecret@example.test:8443/api/health?token=tok123&mode=fast#frag"
        val ex = IOException("Failed to connect to https://bob:hunter2@example.test/api/health?key=secretKey&x=1")

        val diag = HermesApiClient.buildExceptionDiagnostics(rawProbed, ex)

        assertTrue("Expected sanitized probed URL", diag.contains("https://example.test:8443/api/health?token=REDACTED&mode=fast"))
        assertTrue("Expected sanitized exception URL", diag.contains("https://example.test/api/health?key=REDACTED&x=1"))
        assertFalse("Must not leak probed userinfo", diag.contains("alice") || diag.contains("topsecret"))
        assertFalse("Must not leak probed token", diag.contains("tok123"))
        assertFalse("Must not leak exception userinfo", diag.contains("bob") || diag.contains("hunter2"))
        assertFalse("Must not leak exception key", diag.contains("secretKey"))
        assertFalse("Must not leak fragment", diag.contains("#frag"))
    }

    @Test
    fun `buildExceptionDiagnostics preserves extra root fallback note while sanitizing URL`() {
        val rawProbed = "https://user:pass@example.test/api/health?ticket=abc"
        val ex = IOException("Timeout")

        val diag = HermesApiClient.buildExceptionDiagnostics(
            rawProbed,
            ex,
            extra = "Root fallback: HTTP 200 (official web UI marker matched)"
        )

        assertTrue(diag.contains("Probed: https://example.test/api/health?ticket=REDACTED"))
        assertTrue(diag.contains("Root fallback: HTTP 200 (official web UI marker matched)"))
        assertFalse(diag.contains("user") || diag.contains("pass") || diag.contains("abc"))
    }
}
