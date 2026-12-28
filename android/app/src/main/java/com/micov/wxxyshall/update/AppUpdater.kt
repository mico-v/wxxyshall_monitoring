package com.micov.wxxyshall.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

internal const val UPDATE_REPOSITORY = "mico-v/wxxyshall_monitoring"
internal const val OFFICIAL_UPDATE_ORIGIN = "https://wxxyshall.mioc.cc"
internal const val OFFICIAL_ANDROID_UPDATE_URL = "$OFFICIAL_UPDATE_ORIGIN/v1/updates/android"
private const val OFFICIAL_UPDATE_HOST = "wxxyshall.mioc.cc"
private const val PRODUCTION_PACKAGE_NAME = "com.micov.wxxyshall"
private const val MAX_METADATA_BYTES = 256 * 1024L
private const val MAX_APK_BYTES = 150L * 1024L * 1024L
private val SHA256_REGEX = Regex("^[a-fA-F0-9]{64}$")
private val SEMVER_CORE_REGEX = Regex("^[0-9]+(?:\\.[0-9]+){1,3}(?:\\+[A-Za-z0-9.-]+)?$")
private val ALLOWED_GITHUB_HOSTS =
    setOf(
        "github.com",
        "api.github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "githubusercontent.com",
    )
private val ALLOWED_DOWNLOAD_HOSTS = ALLOWED_GITHUB_HOSTS + OFFICIAL_UPDATE_HOST
private val OFFICIAL_ANDROID_ARTIFACT_PATH =
    Regex("^/downloads/releases/android/[A-Za-z0-9._-]+/[A-Za-z0-9._-]+\\.apk$")

data class ReleaseUpdateInfo(
    val tagName: String,
    val htmlUrl: String,
    val apkUrl: String?,
    val apkName: String?,
    val versionName: String? = null,
    val versionCode: Long? = null,
    val sha256: String? = null,
    val notesSummary: String = "",
)

data class AppUpdateUiState(
    val checking: Boolean = false,
    val downloading: Boolean = false,
    val progressPercent: Int = 0,
    val statusMessage: String = "",
    val available: ReleaseUpdateInfo? = null,
    val downloadedApkPath: String? = null,
)

/** Compare stable dot-separated version strings only; prereleases (`-rc`, `-beta`) return null. */
internal fun compareStableVersions(candidate: String, baseline: String): Int? {
    fun parseParts(raw: String): List<Int>? {
        val core = raw.trim().removePrefix("v").removePrefix("V")
        if (!SEMVER_CORE_REGEX.matches(core)) return null
        return core.substringBefore('+').split('.').map { it.toIntOrNull() ?: return null }
    }
    val left = parseParts(candidate) ?: return null
    val right = parseParts(baseline) ?: return null
    for (index in 0 until maxOf(left.size, right.size)) {
        val diff = (left.getOrElse(index) { 0 }).compareTo(right.getOrElse(index) { 0 })
        if (diff != 0) return diff
    }
    return 0
}

/**
 * Historical builds `<= 7` used client `versionName` (`0.4.1`, `0.5.0`) below the monorepo release
 * tag (`v0.5.3`, `v0.5.4`). Map known build codes so pre-metadata tags never trigger false prompts.
 */
internal fun effectiveTagBaseline(installedVersionName: String, installedVersionCode: Long): String {
    val mapped =
        when (installedVersionCode) {
            5L -> "0.5.2"
            6L -> "0.5.3"
            7L -> "0.5.4"
            else -> installedVersionName
        }
    val comparison = compareStableVersions(mapped, installedVersionName)
    return if (comparison != null && comparison > 0) mapped else installedVersionName
}

internal fun isReleaseNewer(
    release: ReleaseUpdateInfo,
    installedVersionName: String,
    installedVersionCode: Long,
): Boolean {
    release.versionCode?.let { remoteCode ->
        return remoteCode > installedVersionCode
    }
    val baseline = effectiveTagBaseline(installedVersionName, installedVersionCode)
    return (compareStableVersions(release.tagName, baseline) ?: 0) > 0
}

internal fun isAllowedGitHubReleaseUrl(
    value: String,
    asset: Boolean,
    repository: String = UPDATE_REPOSITORY,
): Boolean =
    runCatching {
            val uri = URI(value)
            val prefix = "/$repository/releases/${if (asset) "download/" else "tag/"}"
            uri.scheme == "https" &&
                uri.host == "github.com" &&
                uri.userInfo == null &&
                uri.port == -1 &&
                uri.rawQuery == null &&
                uri.rawFragment == null &&
                uri.rawPath != null &&
                uri.rawPath.startsWith(prefix) &&
                !uri.rawPath.contains("..") &&
                !uri.rawPath.contains('%')
        }
        .getOrDefault(false)

internal fun isAllowedOfficialUpdateUrl(
    value: String,
    asset: Boolean,
    repository: String = UPDATE_REPOSITORY,
): Boolean {
    if (isAllowedGitHubReleaseUrl(value, asset, repository)) return true
    if (!asset) return false
    return runCatching {
            val uri = URI(value)
            uri.scheme == "https" &&
                uri.host == OFFICIAL_UPDATE_HOST &&
                uri.userInfo == null &&
                uri.port == -1 &&
                uri.rawQuery == null &&
                uri.rawFragment == null &&
                uri.rawPath != null &&
                OFFICIAL_ANDROID_ARTIFACT_PATH.matches(uri.rawPath) &&
                !uri.rawPath.contains("..") &&
                !uri.rawPath.contains('%')
        }
        .getOrDefault(false)
}

/** Extracts the 64-hex SHA-256 for [apkName] from a `sha256sum`-formatted text file. */
internal fun parseSha256FromSums(sumsText: String, apkName: String): String? {
    if (apkName.isBlank()) return null
    for (rawLine in sumsText.lineSequence()) {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("#")) continue
        val parts = line.split(Regex("\\s+"), limit = 2)
        if (parts.size != 2) continue
        val hash = parts[0].trim()
        val fileRef = parts[1].trim().removePrefix("*").removePrefix("./")
        val baseName = fileRef.substringAfterLast('/')
        if (baseName.equals(apkName, ignoreCase = true) && SHA256_REGEX.matches(hash)) {
            return hash.lowercase()
        }
    }
    return null
}

/**
 * Queries the official distribution endpoint first and falls back to GitHub Releases, downloads the
 * signed APK while verifying its SHA-256 digest, and validates package identity, signing certificate
 * fingerprints, and monotonic `versionCode` before handing off to the system package installer.
 */
class ReleaseUpdater(
    private val updateManifestUrl: String? = OFFICIAL_ANDROID_UPDATE_URL,
    private val latestReleaseApiUrl: String =
        "https://api.github.com/repos/$UPDATE_REPOSITORY/releases/latest",
    private val repository: String = UPDATE_REPOSITORY,
    private val allowLoopbackForTests: Boolean = false,
    private val client: OkHttpClient = defaultClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    suspend fun fetchLatest(userAgentVersion: String = "0.7.1"): ReleaseUpdateInfo? =
        withContext(Dispatchers.IO) {
            coroutineContext.ensureActive()
            if (updateManifestUrl != null) {
                try {
                    fetchOfficialManifest(updateManifestUrl, userAgentVersion)?.let {
                        return@withContext it
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Older releases or a temporary endpoint outage fall back to GitHub Releases.
                }
            }
            fetchGitHubLatest(userAgentVersion)
        }

    private fun fetchOfficialManifest(
        manifestUrl: String,
        userAgentVersion: String,
    ): ReleaseUpdateInfo? {
        val request =
            Request.Builder()
                .url(manifestUrl)
                .get()
                .header("Accept", "application/json")
                .header("User-Agent", "WxxyshallAndroid/$userAgentVersion")
                .build()
        val body =
            client.newCall(request).execute().use { response ->
                when (response.code) {
                    404 -> return null
                    403, 429 -> throw IOException("官方更新服务请求过于频繁，请稍后再试")
                    200 -> {
                        val source = response.body?.source() ?: throw IOException("更新服务返回空响应")
                        if (source.request(MAX_METADATA_BYTES + 1)) {
                            throw IOException("更新元数据超出大小限制")
                        }
                        response.body?.string().orEmpty()
                    }
                    else -> throw IOException("暂时无法连接官方更新服务（HTTP ${response.code}）")
                }
            }
        val root =
            runCatching { json.parseToJsonElement(body) as JsonObject }
                .getOrElse { throw IOException("官方更新元数据格式无效") }
        if (root.long("schemaVersion") != 1L || root.str("component") != "android") {
            throw IOException("官方更新元数据版本或组件不匹配")
        }
        val tagName = root.str("tagName")
        if (compareStableVersions(tagName, "0.0.0") == null) {
            throw IOException("远端版本号格式暂不可识别：$tagName")
        }
        val versionName = root.str("versionName")
        if (compareStableVersions(versionName, "0.0.0") == null) {
            throw IOException("官方更新版本名称无效")
        }
        val versionCode = root.long("versionCode")?.takeIf { it > 0L }
            ?: throw IOException("官方更新元数据缺少版本码")
        val htmlUrl =
            root.str("releaseUrl").ifBlank {
                "https://github.com/$repository/releases/tag/$tagName"
            }
        if (
            !allowLoopbackForTests &&
                !isAllowedGitHubReleaseUrl(htmlUrl, asset = false, repository = repository)
        ) {
            throw IOException("发布页地址不受信任")
        }
        val artifacts =
            (root["artifacts"] as? JsonArray)
                .orEmpty()
                .mapNotNull { it as? JsonObject }
        val apkArtifact =
            artifacts.firstOrNull {
                val name = it.str("name")
                name.startsWith("elec-android-", ignoreCase = true) &&
                    name.endsWith(".apk", ignoreCase = true)
            }
                ?: artifacts.firstOrNull { it.str("name").endsWith(".apk", ignoreCase = true) }
                ?: throw IOException("官方版本未提供 Android 安装包")
        val apkName = apkArtifact.str("name").takeIf { it.isNotBlank() }
            ?: throw IOException("官方安装包名称无效")
        val apkUrl = apkArtifact.str("url")
        if (
            !apkUrl.endsWith(".apk", ignoreCase = true) ||
                (!allowLoopbackForTests &&
                    !isAllowedOfficialUpdateUrl(apkUrl, asset = true, repository = repository))
        ) {
            throw IOException("官方安装包地址不受信任")
        }
        val sha256 =
            apkArtifact.str("sha256").takeIf { SHA256_REGEX.matches(it) }?.lowercase()
                ?: throw IOException("官方安装包缺少 SHA-256")
        val notes =
            root
                .str("notes")
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .take(4)
                .joinToString("\n")
                .take(280)

        return ReleaseUpdateInfo(
            tagName = tagName,
            htmlUrl = htmlUrl,
            apkUrl = apkUrl,
            apkName = apkName,
            versionName = versionName,
            versionCode = versionCode,
            sha256 = sha256,
            notesSummary = notes,
        )
    }

    private fun fetchGitHubLatest(userAgentVersion: String): ReleaseUpdateInfo? {
        val request =
            Request.Builder()
                .url(latestReleaseApiUrl)
                .get()
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "WxxyshallAndroid/$userAgentVersion")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .build()
        val body =
            client.newCall(request).execute().use { response ->
                when (response.code) {
                    404 -> return null
                    403, 429 -> throw IOException("GitHub 更新检查过于频繁，请稍后再试")
                    200 -> {
                        val source = response.body?.source() ?: throw IOException("更新服务返回空响应")
                        if (source.request(MAX_METADATA_BYTES + 1)) {
                            throw IOException("更新元数据超出大小限制")
                        }
                        response.body?.string().orEmpty()
                    }
                    else -> throw IOException("暂时无法连接 GitHub 更新服务（HTTP ${response.code}）")
                }
            }
        val root =
            runCatching { json.parseToJsonElement(body) as JsonObject }
                .getOrElse { throw IOException("更新元数据格式无效") }
        if (root.bool("draft") || root.bool("prerelease")) {
            return null
        }
        val tagName = root.str("tag_name")
        if (compareStableVersions(tagName, "0.0.0") == null) {
            throw IOException("远端版本号格式暂不可识别：$tagName")
        }
        val htmlUrl = root.str("html_url")
        if (!allowLoopbackForTests && !isAllowedGitHubReleaseUrl(htmlUrl, asset = false, repository = repository)) {
            throw IOException("发布页地址不受信任")
        }

        val assets =
            (root["assets"] as? JsonArray)
                .orEmpty()
                .mapNotNull { it as? JsonObject }
        val apkAsset =
            assets.firstOrNull {
                val name = it.str("name")
                name.startsWith("elec-android-", ignoreCase = true) &&
                    name.endsWith(".apk", ignoreCase = true)
            }
                ?: assets.firstOrNull { it.str("name").endsWith(".apk", ignoreCase = true) }
        val apkName = apkAsset?.str("name")?.takeIf { it.isNotBlank() }
        val apkUrl =
            apkAsset?.str("browser_download_url")?.takeIf { url ->
                url.endsWith(".apk", ignoreCase = true) &&
                    (allowLoopbackForTests ||
                        isAllowedGitHubReleaseUrl(url, asset = true, repository = repository))
            }

        val metadataAsset =
            assets.firstOrNull {
                it.str("name").equals("update-android.json", ignoreCase = true)
            }
        val sumsAsset =
            assets.firstOrNull {
                val name = it.str("name")
                name.startsWith("SHA256SUMS-android", ignoreCase = true) &&
                    name.endsWith(".txt", ignoreCase = true)
            }

        var versionCode: Long? = null
        var versionName: String? = null
        var sha256: String? = null

        val metadataUrl =
            metadataAsset?.str("browser_download_url")?.takeIf { url ->
                allowLoopbackForTests ||
                    isAllowedGitHubReleaseUrl(url, asset = true, repository = repository)
            }
        if (metadataUrl != null) {
            val metaText = fetchSmallTextFollowingAllowedRedirects(metadataUrl, userAgentVersion)
            val meta =
                runCatching { json.parseToJsonElement(metaText) as JsonObject }
                    .getOrElse { throw IOException("update-android.json 解析失败") }
            val pkg = meta.str("packageName")
            if (pkg.isNotEmpty() && pkg != PRODUCTION_PACKAGE_NAME) {
                throw IOException("更新包名与正式版不匹配")
            }
            versionCode = meta.long("versionCode")?.takeIf { it > 0L }
            versionName = meta.str("versionName").takeIf { it.isNotBlank() }
            sha256 =
                meta.str("sha256").takeIf { SHA256_REGEX.matches(it) }?.lowercase()
            if (versionCode == null || sha256 == null) {
                throw IOException("update-android.json 缺少版本码或 SHA-256")
            }
        } else if (apkName != null) {
            val sumsUrl =
                sumsAsset?.str("browser_download_url")?.takeIf { url ->
                    allowLoopbackForTests ||
                        isAllowedGitHubReleaseUrl(url, asset = true, repository = repository)
                }
            if (sumsUrl != null) {
                val sumsText =
                    fetchSmallTextFollowingAllowedRedirects(sumsUrl, userAgentVersion)
                sha256 = parseSha256FromSums(sumsText, apkName)
            }
        }

        val notes =
            root
                .str("body")
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .take(4)
                .joinToString("\n")
                .take(280)

        return ReleaseUpdateInfo(
            tagName = tagName,
            htmlUrl = htmlUrl,
            apkUrl = apkUrl,
            apkName = apkName,
            versionName = versionName,
            versionCode = versionCode,
            sha256 = sha256,
            notesSummary = notes,
        )
    }

    suspend fun downloadVerifiedApk(
        release: ReleaseUpdateInfo,
        cacheDir: File,
        userAgentVersion: String = "0.7.1",
        onProgress: (Int) -> Unit = {},
    ): File =
        withContext(Dispatchers.IO) {
            val apkUrl = release.apkUrl ?: throw IOException("该版本未提供 Android 安装包")
            val expectedSha256 =
                release.sha256?.takeIf { SHA256_REGEX.matches(it) }
                    ?: throw IOException("缺少官方 SHA-256 校验值，已拒绝应用内下载，请前往发布页核对")
            if (
                !allowLoopbackForTests &&
                    !isAllowedOfficialUpdateUrl(apkUrl, asset = true, repository = repository)
            ) {
                throw IOException("安装包下载地址不受信任")
            }

            val updatesDir = File(cacheDir, "updates").apply { mkdirs() }
            val targetFile = File(updatesDir, "wxxyshall-update.apk")
            val partialFile = File(updatesDir, "wxxyshall-update.apk.part")

            try {
                var currentUrl: HttpUrl =
                    apkUrl.toHttpUrlOrNull() ?: throw IOException("安装包地址无效")
                repeat(6) { hop ->
                    coroutineContext.ensureActive()
                    validateTargetHost(currentUrl)
                    val request =
                        Request.Builder()
                            .url(currentUrl)
                            .get()
                            .header("User-Agent", "WxxyshallAndroid/$userAgentVersion")
                            .build()
                    client.newCall(request).execute().use { response ->
                        if (response.code in 300..399) {
                            val location =
                                response.header("Location") ?: throw IOException("下载重定向缺少目标地址")
                            val next =
                                currentUrl.resolve(location) ?: throw IOException("下载重定向地址无效")
                            validateTargetHost(next)
                            if (hop == 5) throw IOException("下载重定向次数过多")
                            currentUrl = next
                            return@use
                        }
                        if (response.code != 200) {
                            throw IOException("下载安装包失败（HTTP ${response.code}）")
                        }
                        val responseBody = response.body ?: throw IOException("下载内容为空")
                        val totalBytes = responseBody.contentLength()
                        if (totalBytes > MAX_APK_BYTES) {
                            throw IOException("安装包体积超过安全上限")
                        }
                        val digest = MessageDigest.getInstance("SHA-256")
                        var downloaded = 0L
                        var lastReported = -1
                        responseBody.byteStream().use { input ->
                            FileOutputStream(partialFile).use { output ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    coroutineContext.ensureActive()
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    downloaded += read
                                    if (downloaded > MAX_APK_BYTES) {
                                        throw IOException("安装包体积超过安全上限")
                                    }
                                    output.write(buffer, 0, read)
                                    digest.update(buffer, 0, read)
                                    if (totalBytes > 0L) {
                                        val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 99)
                                        if (pct != lastReported) {
                                            lastReported = pct
                                            onProgress(pct)
                                        }
                                    }
                                }
                                output.fd.sync()
                            }
                        }
                        if (downloaded <= 0L) {
                            throw IOException("下载的安装包为空")
                        }
                        val actualSha256 =
                            digest.digest().joinToString("") { "%02x".format(it) }
                        if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                            throw IOException("SHA-256 完整性校验未通过，已丢弃下载文件")
                        }
                        if (targetFile.exists() && !targetFile.delete()) {
                            throw IOException("无法替换旧更新缓存文件")
                        }
                        if (!partialFile.renameTo(targetFile)) {
                            throw IOException("无法保存已校验的安装包")
                        }
                        onProgress(100)
                        return@withContext targetFile
                    }
                }
                throw IOException("下载未完成")
            } catch (error: Throwable) {
                partialFile.delete()
                throw error
            }
        }

    private fun fetchSmallTextFollowingAllowedRedirects(
        initialUrl: String,
        userAgentVersion: String,
    ): String {
        var currentUrl = initialUrl.toHttpUrlOrNull() ?: throw IOException("校验文件地址无效")
        repeat(6) { hop ->
            validateTargetHost(currentUrl)
            val request =
                Request.Builder()
                    .url(currentUrl)
                    .get()
                    .header("User-Agent", "WxxyshallAndroid/$userAgentVersion")
                    .build()
            client.newCall(request).execute().use { response ->
                if (response.code in 300..399) {
                    val location = response.header("Location") ?: throw IOException("校验文件重定向缺少地址")
                    val next = currentUrl.resolve(location) ?: throw IOException("校验文件重定向无效")
                    validateTargetHost(next)
                    if (hop == 5) throw IOException("校验文件重定向次数过多")
                    currentUrl = next
                    return@use
                }
                if (response.code != 200) {
                    throw IOException("读取更新校验文件失败（HTTP ${response.code}）")
                }
                val source = response.body?.source() ?: throw IOException("校验文件为空")
                if (source.request(MAX_METADATA_BYTES + 1)) {
                    throw IOException("校验文件超过大小上限")
                }
                return response.body?.string().orEmpty()
            }
        }
        throw IOException("读取更新校验文件失败")
    }

    private fun validateTargetHost(url: HttpUrl) {
        if (allowLoopbackForTests && (url.host == "127.0.0.1" || url.host == "localhost")) {
            return
        }
        if (url.scheme != "https" || url.host !in ALLOWED_DOWNLOAD_HOSTS) {
            throw IOException("拒绝访问非官方更新主机：${url.host}")
        }
    }

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeUnless { it == "null" }.orEmpty()

    private fun JsonObject.bool(key: String): Boolean =
        (this[key] as? JsonPrimitive)?.booleanOrNull ?: false

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.let {
            it.longOrNull ?: it.contentOrNull?.trim()?.toLongOrNull()
        }

    companion object {
        fun defaultClient(): OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .followRedirects(false)
                .followSslRedirects(false)
                .build()

        /**
         * Verifies package name, signing certificate SHA-256 fingerprints, and monotonic
         * `longVersionCode` against the currently installed app before returning an install Intent.
         */
        fun buildVerifiedInstallIntent(context: Context, apkFile: File): Intent {
            require(apkFile.isFile && apkFile.length() > 0L) { "未找到已下载的安装包" }
            val pm = context.packageManager
            val flags =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    PackageManager.GET_SIGNING_CERTIFICATES
                } else {
                    @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
                }
            val archiveInfo =
                pm.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: error("无法识别下载的 APK 安装包")
            if (archiveInfo.packageName != context.packageName) {
                if (context.packageName.endsWith(".debug")) {
                    error("当前运行的是 Debug 调试包，正式版 APK 包名不同，无法直接覆盖，请用正式版升级")
                }
                error("安装包应用包名不匹配，已拒绝安装")
            }
            val installedInfo = pm.getPackageInfo(context.packageName, flags)
            val installedCerts = certificateFingerprints(installedInfo)
            val archiveCerts = certificateFingerprints(archiveInfo)
            require(installedCerts.isNotEmpty() && installedCerts == archiveCerts) {
                "安装包签名证书与当前应用不一致，已阻止安装"
            }
            val archiveCode = PackageInfoCompat.getLongVersionCode(archiveInfo)
            val installedCode = PackageInfoCompat.getLongVersionCode(installedInfo)
            require(archiveCode > installedCode) {
                "下载的安装包版本码（$archiveCode）不高于当前已安装版本（$installedCode）"
            }
            val contentUri =
                FileProvider.getUriForFile(context, "${context.packageName}.files", apkFile)
            return Intent(Intent.ACTION_VIEW)
                .setDataAndType(contentUri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        private fun certificateFingerprints(info: PackageInfo): Set<String> {
            val signatures: List<Signature> =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val signingInfo = info.signingInfo ?: return emptySet()
                    if (signingInfo.hasMultipleSigners()) {
                        signingInfo.apkContentsSigners?.filterNotNull().orEmpty()
                    } else {
                        signingInfo.signingCertificateHistory?.filterNotNull().orEmpty()
                    }
                } else {
                    @Suppress("DEPRECATION") info.signatures?.filterNotNull().orEmpty()
                }
            return signatures
                .map { sig ->
                    MessageDigest.getInstance("SHA-256")
                        .digest(sig.toByteArray())
                        .joinToString("") { "%02x".format(it) }
                }
                .toSet()
        }
    }
}
