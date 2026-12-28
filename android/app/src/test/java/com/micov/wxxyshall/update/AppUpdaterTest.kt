package com.micov.wxxyshall.update

import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppUpdaterTest {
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
    fun compareStableVersionsHandlesPrefixesAndRejectsPrereleases() {
        assertEquals(0, compareStableVersions("v0.5.5", "0.5.5"))
        assertEquals(0, compareStableVersions("0.5", "0.5.0+build8"))
        assertTrue((compareStableVersions("v0.5.6", "0.5.5") ?: 0) > 0)
        assertTrue((compareStableVersions("0.5.4", "v0.5.5") ?: 0) < 0)
        assertNull(compareStableVersions("v0.5.6-rc1", "0.5.5"))
        assertNull(compareStableVersions("0.5.6-beta.2", "0.5.5"))
        assertNull(compareStableVersions("nightly", "0.5.5"))
    }

    @Test
    fun historicalVersionCodesDoNotTriggerFalseUpdateAgainstMonorepoTag() {
        val v054Legacy =
            ReleaseUpdateInfo(
                tagName = "v0.5.4",
                htmlUrl = "https://github.com/mico-v/wxxyshall_monitoring/releases/tag/v0.5.4",
                apkUrl = "https://github.com/mico-v/wxxyshall_monitoring/releases/download/v0.5.4/elec-android-v0.5.4.apk",
                apkName = "elec-android-v0.5.4.apk",
            )
        assertFalse(isReleaseNewer(v054Legacy, installedVersionName = "0.5.0", installedVersionCode = 7L))
        assertTrue(isReleaseNewer(v054Legacy, installedVersionName = "0.4.1", installedVersionCode = 6L))

        val v055WithMetadata =
            v054Legacy.copy(
                tagName = "v0.5.5",
                versionName = "0.5.5",
                versionCode = 8L,
            )
        assertTrue(isReleaseNewer(v055WithMetadata, installedVersionName = "0.5.0", installedVersionCode = 7L))
        assertFalse(isReleaseNewer(v055WithMetadata, installedVersionName = "0.5.5", installedVersionCode = 8L))
    }

    @Test
    fun allowedGitHubReleaseUrlRejectsUntrustedSchemesHostsAndPaths() {
        assertTrue(
            isAllowedGitHubReleaseUrl(
                "https://github.com/mico-v/wxxyshall_monitoring/releases/tag/v0.5.5",
                asset = false,
            )
        )
        assertTrue(
            isAllowedGitHubReleaseUrl(
                "https://github.com/mico-v/wxxyshall_monitoring/releases/download/v0.5.5/elec-android-v0.5.5.apk",
                asset = true,
            )
        )
        assertFalse(
            isAllowedGitHubReleaseUrl(
                "http://github.com/mico-v/wxxyshall_monitoring/releases/download/v0.5.5/app.apk",
                asset = true,
            )
        )
        assertFalse(
            isAllowedGitHubReleaseUrl(
                "https://github.com/other-owner/wxxyshall_monitoring/releases/download/v0.5.5/app.apk",
                asset = true,
            )
        )
        assertFalse(
            isAllowedGitHubReleaseUrl(
                "https://github.com/mico-v/wxxyshall_monitoring/releases/download/../tag/v0.5.5",
                asset = true,
            )
        )
        assertFalse(
            isAllowedGitHubReleaseUrl(
                "https://github.com/mico-v/wxxyshall_monitoring/releases/download/v0.5.5/%2e%2e/app.apk",
                asset = true,
            )
        )
        assertFalse(
            isAllowedGitHubReleaseUrl(
                "https://evil.example.com/mico-v/wxxyshall_monitoring/releases/download/v0.5.5/app.apk",
                asset = true,
            )
        )

        assertTrue(
            isAllowedOfficialUpdateUrl(
                "https://wxxyshall.mioc.cc/downloads/releases/android/v0.7.1/elec-android-v0.7.1.apk",
                asset = true,
            )
        )
        assertFalse(
            isAllowedOfficialUpdateUrl(
                "http://wxxyshall.mioc.cc/downloads/releases/android/v0.7.1/elec-android-v0.7.1.apk",
                asset = true,
            )
        )
        assertFalse(
            isAllowedOfficialUpdateUrl(
                "https://wxxyshall.mioc.cc/downloads/releases/android/v0.7.1/elec-android-v0.7.1.apk?mirror=evil",
                asset = true,
            )
        )
        assertFalse(
            isAllowedOfficialUpdateUrl(
                "https://wxxyshall.mioc.cc.evil.example/downloads/releases/android/v0.7.1/elec-android-v0.7.1.apk",
                asset = true,
            )
        )
        assertFalse(
            isAllowedOfficialUpdateUrl(
                "https://wxxyshall.mioc.cc/other/elec-android-v0.7.1.apk",
                asset = true,
            )
        )
    }

    @Test
    fun parseSha256FromSumsSupportsStandardAndBinaryPrefixes() {
        val expected = "a".repeat(64)
        val other = "b".repeat(64)
        val sums =
            """
            # Checksums generated in CI
            $other  other-artifact.tar.gz
            ${expected.uppercase()} *./release/elec-android-v0.5.5.apk
            """.trimIndent()
        assertEquals(expected, parseSha256FromSums(sums, "elec-android-v0.5.5.apk"))
        assertNull(parseSha256FromSums(sums, "missing.apk"))
    }

    @Test
    fun updaterReadsMetadataAndDownloadsVerifiedApk() = runTest {
        val apkBytes = "fake-signed-apk-binary-payload-v0.5.6".encodeToByteArray()
        val sha256 = sha256Hex(apkBytes)
        val baseUrl = server.url("/").toString().trimEnd('/')

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "tag_name": "v0.5.6",
                      "draft": false,
                      "prerelease": false,
                      "html_url": "$baseUrl/mico-v/wxxyshall_monitoring/releases/tag/v0.5.6",
                      "body": "## What's Changed\n- 新增原生桌面小组件\n- 新增应用内安全更新",
                      "assets": [
                        {
                          "name": "elec-android-v0.5.6.apk",
                          "browser_download_url": "$baseUrl/download/elec-android-v0.5.6.apk"
                        },
                        {
                          "name": "update-android.json",
                          "browser_download_url": "$baseUrl/download/update-android.json"
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "packageName": "com.micov.wxxyshall",
                      "versionCode": 9,
                      "versionName": "0.5.6",
                      "tagName": "v0.5.6",
                      "apkName": "elec-android-v0.5.6.apk",
                      "sha256": "$sha256"
                    }
                    """.trimIndent()
                )
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", "$baseUrl/objects/elec-android-v0.5.6.apk")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(okio.Buffer().write(apkBytes))
        )

        val updater =
            ReleaseUpdater(
                updateManifestUrl = null,
                latestReleaseApiUrl = "$baseUrl/repos/latest",
                allowLoopbackForTests = true,
            )
        val latest = updater.fetchLatest("0.5.5")
        assertNotNull(latest)
        assertEquals("v0.5.6", latest!!.tagName)
        assertEquals(9L, latest.versionCode)
        assertEquals("0.5.6", latest.versionName)
        assertEquals(sha256, latest.sha256)
        assertTrue(latest.notesSummary.contains("新增原生桌面小组件"))

        val tempDir = Files.createTempDirectory("updater-ok").toFile()
        try {
            val progressValues = mutableListOf<Int>()
            val downloaded =
                updater.downloadVerifiedApk(latest, tempDir, "0.5.5") { pct ->
                    progressValues += pct
                }
            assertTrue(downloaded.isFile)
            assertArrayEquals(apkBytes, downloaded.readBytes())
            assertEquals(100, progressValues.lastOrNull())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun updaterFallsBackToSha256SumsAndRejectsTamperedPayloadOrUntrustedRedirect() = runTest {
        val honestBytes = "expected-apk-content".encodeToByteArray()
        val tamperedBytes = "tampered-apk-content".encodeToByteArray()
        val expectedSha = sha256Hex(honestBytes)
        val baseUrl = server.url("/").toString().trimEnd('/')

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "tag_name": "v0.5.6",
                      "draft": false,
                      "prerelease": false,
                      "html_url": "$baseUrl/mico-v/wxxyshall_monitoring/releases/tag/v0.5.6",
                      "assets": [
                        {
                          "name": "elec-android-v0.5.6.apk",
                          "browser_download_url": "$baseUrl/download/elec-android-v0.5.6.apk"
                        },
                        {
                          "name": "SHA256SUMS-android-v0.5.6.txt",
                          "browser_download_url": "$baseUrl/download/SHA256SUMS-android-v0.5.6.txt"
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("$expectedSha  elec-android-v0.5.6.apk\n")
        )

        val updater =
            ReleaseUpdater(
                updateManifestUrl = null,
                latestReleaseApiUrl = "$baseUrl/repos/latest",
                allowLoopbackForTests = true,
            )
        val latest = updater.fetchLatest("0.5.5")!!
        assertEquals(expectedSha, latest.sha256)

        val tempDir = Files.createTempDirectory("updater-tamper").toFile()
        try {
            // Case 1: Tampered payload fails SHA-256 and deletes .part file
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(okio.Buffer().write(tamperedBytes))
            )
            val hashError =
                runCatching { updater.downloadVerifiedApk(latest, tempDir, "0.5.5") }
                    .exceptionOrNull()
            assertTrue(hashError is IOException)
            assertTrue(hashError!!.message.orEmpty().contains("SHA-256"))
            assertFalse(java.io.File(tempDir, "updates/wxxyshall-update.apk").exists())
            assertFalse(java.io.File(tempDir, "updates/wxxyshall-update.apk.part").exists())

            // Case 2: Redirect to non-GitHub host is blocked before following
            server.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", "https://evil.example.com/malicious.apk")
            )
            val redirectError =
                runCatching { updater.downloadVerifiedApk(latest, tempDir, "0.5.5") }
                    .exceptionOrNull()
            assertTrue(redirectError is IOException)
            assertTrue(redirectError!!.message.orEmpty().contains("非官方更新主机"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun officialDistributionManifestIsPreferredAndDownloadsVerifiedApk() = runTest {
        val apkBytes = "official-cf-endpoint-apk-v0.7.1".encodeToByteArray()
        val sha256 = sha256Hex(apkBytes)
        val baseUrl = server.url("/").toString().trimEnd('/')
        val apkName = "elec-android-v0.7.1.apk"

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "schemaVersion": 1,
                      "component": "android",
                      "tagName": "v0.7.1",
                      "versionName": "0.7.1",
                      "versionCode": 11,
                      "publishedAt": "2026-12-28T04:00:00.000Z",
                      "releaseUrl": "$baseUrl/releases/tag/v0.7.1",
                      "notes": "Official endpoint release",
                      "artifacts": [
                        {
                          "name": "$apkName",
                          "url": "$baseUrl/downloads/releases/android/v0.7.1/$apkName",
                          "sha256": "$sha256",
                          "size": ${apkBytes.size},
                          "contentType": "application/vnd.android.package-archive"
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(okio.Buffer().write(apkBytes))
        )

        val updater =
            ReleaseUpdater(
                updateManifestUrl = "$baseUrl/v1/updates/android",
                latestReleaseApiUrl = "$baseUrl/should-not-be-called",
                allowLoopbackForTests = true,
            )
        val latest = updater.fetchLatest("0.7.0")
        assertNotNull(latest)
        assertEquals("v0.7.1", latest!!.tagName)
        assertEquals(11L, latest.versionCode)
        assertEquals(sha256, latest.sha256)
        assertEquals(apkName, latest.apkName)

        val tempDir = Files.createTempDirectory("updater-official").toFile()
        try {
            val downloaded = updater.downloadVerifiedApk(latest, tempDir, "0.7.0")
            assertArrayEquals(apkBytes, downloaded.readBytes())
        } finally {
            tempDir.deleteRecursively()
        }

        assertEquals("/v1/updates/android", server.takeRequest().path)
        assertEquals("/downloads/releases/android/v0.7.1/$apkName", server.takeRequest().path)
    }

    @Test
    fun officialEndpointFailureFallsBackToGitHubRelease() = runTest {
        val sha256 = "a".repeat(64)
        val baseUrl = server.url("/").toString().trimEnd('/')
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "tag_name": "v0.7.2",
                      "draft": false,
                      "prerelease": false,
                      "html_url": "$baseUrl/mico-v/wxxyshall_monitoring/releases/tag/v0.7.2",
                      "body": "- Fallback release",
                      "assets": [
                        {
                          "name": "update-android.json",
                          "browser_download_url": "$baseUrl/download/update-android.json"
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "packageName": "com.micov.wxxyshall",
                      "versionCode": 12,
                      "versionName": "0.7.2",
                      "tagName": "v0.7.2",
                      "sha256": "$sha256"
                    }
                    """.trimIndent()
                )
        )

        val updater =
            ReleaseUpdater(
                updateManifestUrl = "$baseUrl/v1/updates/android",
                latestReleaseApiUrl = "$baseUrl/repos/latest",
                allowLoopbackForTests = true,
            )
        val latest = updater.fetchLatest("0.7.1")
        assertEquals("v0.7.2", latest?.tagName)
        assertEquals(12L, latest?.versionCode)
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
