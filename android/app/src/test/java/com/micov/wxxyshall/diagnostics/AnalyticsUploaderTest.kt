package com.micov.wxxyshall.diagnostics

import java.io.IOException
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AnalyticsUploaderTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun uploadsExplicitAnonymousZipWithBoundedHeadersAndReturnsRequestId() = runTest {
        val bundle = byteArrayOf(0x50, 0x4b, 0x03, 0x04, 1, 2, 3, 4)
        server.enqueue(
            MockResponse()
                .setResponseCode(201)
                .setBody("""{"ok":true,"requestId":"12345678-1234-1234-1234-123456789abc"}""")
        )
        val uploader =
            AnalyticsUploader(
                endpoint = server.url("/v1/analytics/forecast").toString(),
                allowLoopbackForTests = true,
            )

        val id = uploader.upload(bundle, "0.7.0", "com.micov.wxxyshall")

        assertEquals("12345678-1234-1234-1234-123456789abc", id)
        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/v1/analytics/forecast", recorded.path)
        assertEquals("application/zip", recorded.getHeader("Content-Type"))
        assertEquals(AnalyticsBundle.FORMAT, recorded.getHeader("X-Wxxyshall-Format"))
        assertEquals("com.micov.wxxyshall", recorded.getHeader("X-Wxxyshall-Package"))
        assertEquals("0.7.0", recorded.getHeader("X-Wxxyshall-App-Version"))
        assertArrayEquals(bundle, recorded.body.readByteArray())
    }

    @Test
    fun officialEndpointMustMatchExactHttpsHostAndPath() {
        assertTrue(
            isAllowedAnalyticsUploadUrl(
                "https://wxxyshall.mioc.cc/v1/analytics/forecast"
            )
        )
        assertFalse(
            isAllowedAnalyticsUploadUrl(
                "http://wxxyshall.mioc.cc/v1/analytics/forecast"
            )
        )
        assertFalse(
            isAllowedAnalyticsUploadUrl(
                "https://wxxyshall.mioc.cc.evil.example/v1/analytics/forecast"
            )
        )
        assertFalse(
            isAllowedAnalyticsUploadUrl(
                "https://wxxyshall.mioc.cc/v1/analytics/forecast?redirect=evil"
            )
        )
        assertFalse(
            isAllowedAnalyticsUploadUrl(
                "https://wxxyshall.mioc.cc/v1/admin/releases/android"
            )
        )
    }

    @Test
    fun uploaderRejectsUntrustedEndpointOversizedBundleAndHttpFailure() = runTest {
        val untrusted =
            AnalyticsUploader(endpoint = "https://evil.example.com/v1/analytics/forecast")
        assertTrue(
            runCatching { untrusted.upload(byteArrayOf(1), "0.7.0", "com.micov.wxxyshall") }
                .exceptionOrNull() is IOException
        )

        val uploader =
            AnalyticsUploader(
                endpoint = server.url("/v1/analytics/forecast").toString(),
                allowLoopbackForTests = true,
            )
        val oversized = ByteArray(AnalyticsBundle.MAX_UPLOAD_BYTES + 1)
        assertTrue(
            runCatching { uploader.upload(oversized, "0.7.0", "com.micov.wxxyshall") }
                .exceptionOrNull() is IOException
        )

        server.enqueue(MockResponse().setResponseCode(503))
        val failure =
            runCatching {
                    uploader.upload(byteArrayOf(1, 2, 3), "0.7.0", "com.micov.wxxyshall")
                }
                .exceptionOrNull()
        assertTrue(failure is IOException)
        assertTrue(failure!!.message.orEmpty().contains("HTTP 503"))
    }
}
