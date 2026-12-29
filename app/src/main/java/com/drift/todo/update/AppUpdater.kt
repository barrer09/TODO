package com.drift.todo.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.drift.todo.domain.UpdateRelease
import com.drift.todo.domain.UpdateRules
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class CurrentAppVersion(
    val versionName: String,
    val versionCode: Long,
)

sealed interface UpdateCheckResult {
    data class UpToDate(val currentVersion: String) : UpdateCheckResult
    data class Available(val release: UpdateRelease) : UpdateCheckResult
    data class Failed(val message: String, val fallbackUrl: String = UpdateRules.RELEASES_PAGE_URL) : UpdateCheckResult
}

sealed interface UpdateDownloadResult {
    data class Ready(
        val release: UpdateRelease,
        val apkFile: File,
        val actualSha256: String,
        val sha256Verified: Boolean,
    ) : UpdateDownloadResult

    data class Failed(val message: String, val fallbackUrl: String) : UpdateDownloadResult
}

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val currentVersion: String) : UpdateUiState
    data class Available(val release: UpdateRelease) : UpdateUiState
    data class Downloading(
        val release: UpdateRelease,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : UpdateUiState

    data class ReadyToInstall(
        val release: UpdateRelease,
        val apkFile: File,
        val actualSha256: String,
        val sha256Verified: Boolean,
    ) : UpdateUiState

    data class Failed(
        val message: String,
        val fallbackUrl: String = UpdateRules.RELEASES_PAGE_URL,
    ) : UpdateUiState
}

interface AppUpdater {
    fun currentVersion(): CurrentAppVersion
    suspend fun checkForUpdate(): UpdateCheckResult
    suspend fun downloadUpdate(
        release: UpdateRelease,
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): UpdateDownloadResult

    suspend fun findCachedVerifiedApk(release: UpdateRelease): UpdateDownloadResult.Ready? = null
    suspend fun clearStaleUpdateCache() {}

    fun canRequestPackageInstalls(): Boolean
    fun buildUnknownSourcesSettingsIntent(): Intent
    fun buildInstallIntent(apkFile: File): Intent
    fun buildBrowserIntent(url: String): Intent
}

class GitHubAppUpdater(
    context: Context,
) : AppUpdater {
    private val appContext = context.applicationContext
    private val downloadMutex = Mutex()

    override fun currentVersion(): CurrentAppVersion {
        val info = getInstalledPackageInfo(withSigningInfo = false)
        val versionName = info?.versionName?.takeIf { it.isNotBlank() } ?: "0.0.0"
        val versionCode = info?.versionCodeCompat() ?: 0L
        return CurrentAppVersion(versionName = versionName, versionCode = versionCode)
    }

    override suspend fun checkForUpdate(): UpdateCheckResult = withContext(Dispatchers.IO) {
        val current = currentVersion()
        try {
            val latestResp = fetchText(UpdateRules.LATEST_RELEASE_API_URL, maxBytes = MAX_METADATA_BYTES)
            var release: UpdateRelease? = when (latestResp.code) {
                in 200..299 -> GitHubReleaseParser.parseLatestRelease(latestResp.body)
                404 -> null
                403, 429 -> return@withContext UpdateCheckResult.Failed(
                    "GitHub 访问频率暂时受限，请稍后再试或前往发布页查看。",
                )
                else -> return@withContext UpdateCheckResult.Failed(
                    "检查更新失败（HTTP ${latestResp.code}），请稍后再试。",
                )
            }

            // If no stable release exists yet (404) or the user is already on a pre-release build,
            // also consult recent releases so beta users can receive newer beta or stable builds.
            val currentIsPre = UpdateRules.isPrereleaseVersion(current.versionName)
            if (release == null || (currentIsPre && !UpdateRules.isNewer(release.versionName, current.versionName))) {
                val listResp = fetchText(UpdateRules.RELEASES_LIST_API_URL, maxBytes = MAX_METADATA_BYTES)
                when (listResp.code) {
                    in 200..299 -> {
                        val listCandidate = GitHubReleaseParser.parseReleaseList(
                            jsonText = listResp.body,
                            allowPrerelease = currentIsPre,
                        )
                        if (listCandidate != null) {
                            release = listCandidate
                        }
                    }
                    403, 429 -> return@withContext UpdateCheckResult.Failed(
                        "GitHub 访问频率暂时受限，请稍后再试或前往发布页查看。",
                    )
                    else -> return@withContext UpdateCheckResult.Failed(
                        "检查更新列表失败（HTTP ${listResp.code}），请稍后再试。",
                    )
                }
            }

            if (release == null || !UpdateRules.isNewer(release.versionName, current.versionName)) {
                return@withContext UpdateCheckResult.UpToDate(current.versionName)
            }

            // If the release declares a checksum asset and no inline digest was present, fail closed
            // when the checksum cannot be fetched or parsed rather than silently skipping verification.
            val resolvedRelease = if (release.expectedSha256 == null && release.checksumAssetUrl != null) {
                val checksumResp = fetchText(release.checksumAssetUrl, maxBytes = MAX_CHECKSUM_BYTES)
                if (checksumResp.code !in 200..299) {
                    return@withContext UpdateCheckResult.Failed(
                        "无法获取官方 SHA-256 校验文件（HTTP ${checksumResp.code}），请稍后重试或前往发布页核对。",
                        release.htmlUrl,
                    )
                }
                val parsed = UpdateRules.parseSha256FromText(checksumResp.body, release.apkName)
                    ?: return@withContext UpdateCheckResult.Failed(
                        "官方校验文件中未找到匹配的 SHA-256 摘要，请前往发布页手动核对。",
                        release.htmlUrl,
                    )
                release.copy(expectedSha256 = parsed)
            } else {
                release
            }

            UpdateCheckResult.Available(resolvedRelease)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: UpdateFormatException) {
            UpdateCheckResult.Failed(error.message ?: "无法解析更新信息。")
        } catch (_: UnknownHostException) {
            coroutineContext.ensureActive()
            UpdateCheckResult.Failed("当前无法连接网络，请检查联网后再试。")
        } catch (_: SocketTimeoutException) {
            coroutineContext.ensureActive()
            UpdateCheckResult.Failed("连接 GitHub 超时，请稍后再试或用浏览器打开发布页。")
        } catch (error: IOException) {
            coroutineContext.ensureActive()
            UpdateCheckResult.Failed("网络请求失败：${error.message ?: "请稍后再试。"}")
        } catch (error: Exception) {
            coroutineContext.ensureActive()
            UpdateCheckResult.Failed("检查更新时发生错误：${error.message ?: "未知错误。"}")
        }
    }

    override suspend fun findCachedVerifiedApk(release: UpdateRelease): UpdateDownloadResult.Ready? =
        withContext(Dispatchers.IO) {
            val updatesDir = File(appContext.cacheDir, "updates")
            val candidate = File(updatesDir, safeApkFileName(release.apkName))
            if (!candidate.isFile || candidate.length() <= 0L || candidate.length() > UpdateRules.MAX_APK_SIZE_BYTES) {
                return@withContext null
            }
            val actualSha256 = runCatching { sha256OfFile(candidate) }.getOrNull() ?: return@withContext null
            val expected = release.expectedSha256
            if (expected != null && !actualSha256.equals(expected, ignoreCase = true)) {
                candidate.delete()
                return@withContext null
            }
            if (validateApkArchive(candidate) != null) {
                candidate.delete()
                return@withContext null
            }
            UpdateDownloadResult.Ready(
                release = release,
                apkFile = candidate,
                actualSha256 = actualSha256,
                sha256Verified = expected != null,
            )
        }

    override suspend fun clearStaleUpdateCache() = withContext(Dispatchers.IO) {
        downloadMutex.withLock {
            val updatesDir = File(appContext.cacheDir, "updates")
            if (!updatesDir.isDirectory) return@withLock
            val installedCode = currentVersion().versionCode
            updatesDir.listFiles()?.forEach { file ->
                if (file.name.endsWith(".part")) {
                    file.delete()
                } else if (file.name.endsWith(".apk", ignoreCase = true)) {
                    val info = getArchivePackageInfo(file.absolutePath, withSigningInfo = false)
                    val archiveCode = info?.versionCodeCompat() ?: 0L
                    if (info == null || info.packageName != appContext.packageName || archiveCode <= installedCode) {
                        file.delete()
                    }
                }
            }
        }
    }

    override suspend fun downloadUpdate(
        release: UpdateRelease,
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): UpdateDownloadResult = withContext(Dispatchers.IO) {
        downloadMutex.withLock {
            if (!UpdateRules.isTrustedRepoReleaseUrl(release.apkDownloadUrl)) {
                return@withLock UpdateDownloadResult.Failed(
                    "下载地址不在受信任的 GitHub HTTPS 域名内，已拒绝下载。",
                    release.htmlUrl,
                )
            }
            if (release.apkSizeBytes > UpdateRules.MAX_APK_SIZE_BYTES) {
                return@withLock UpdateDownloadResult.Failed(
                    "安装包体积超过安全上限，请前往发布页手动核对。",
                    release.htmlUrl,
                )
            }

            val updatesDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
            val safeName = safeApkFileName(release.apkName)
            val targetFile = File(updatesDir, safeName)
            val partFile = File.createTempFile("drift-apk-", ".part", updatesDir)

            val activeConn = AtomicReference<HttpURLConnection?>(null)
            var targetWritten = false
            val cancelHandle = coroutineContext.job.invokeOnCompletion { cause ->
                if (cause != null) {
                    runCatching { activeConn.get()?.disconnect() }
                }
            }

            try {
                val conn = openTrustedConnection(
                    initialUrl = release.apkDownloadUrl,
                    accept = "application/octet-stream",
                    onConnectionOpened = { activeConn.set(it) },
                )
                activeConn.set(conn)
                val code = conn.responseCode
                if (code !in 200..299) {
                    return@withLock UpdateDownloadResult.Failed(
                        "下载安装包失败（HTTP $code），可改用浏览器打开发布页。",
                        release.htmlUrl,
                    )
                }
                val contentLength = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
                if (contentLength > UpdateRules.MAX_APK_SIZE_BYTES) {
                    return@withLock UpdateDownloadResult.Failed(
                        "下载文件超过大小限制，已中止。",
                        release.htmlUrl,
                    )
                }

                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                var lastReported = 0L
                withContext(Dispatchers.Main.immediate) { onProgress(0L, contentLength) }

                conn.inputStream.use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            downloaded += read
                            if (downloaded > UpdateRules.MAX_APK_SIZE_BYTES) {
                                throw IOException("安装包体积超过 100 MB 上限")
                            }
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            if (downloaded - lastReported >= 64 * 1024L || (contentLength > 0L && downloaded >= contentLength)) {
                                lastReported = downloaded
                                val snap = downloaded
                                withContext(Dispatchers.Main.immediate) { onProgress(snap, contentLength) }
                            }
                        }
                        output.flush()
                    }
                }
                val finalTotal = if (contentLength > 0L) contentLength else downloaded
                withContext(Dispatchers.Main.immediate) { onProgress(downloaded, finalTotal) }

                val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
                val expected = release.expectedSha256
                if (expected != null && !actualSha256.equals(expected, ignoreCase = true)) {
                    partFile.delete()
                    return@withLock UpdateDownloadResult.Failed(
                        "安装包 SHA-256 校验未通过，已自动删除下载文件。请重试或前往发布页核对。",
                        release.htmlUrl,
                    )
                }

                // Validate APK package name, signing certificate, and versionCode anti-downgrade BEFORE promoting.
                val validationError = validateApkArchive(partFile)
                if (validationError != null) {
                    partFile.delete()
                    return@withLock UpdateDownloadResult.Failed(validationError, release.htmlUrl)
                }

                // Clean older APKs only after the new artifact passes all integrity checks.
                updatesDir.listFiles()?.forEach { file ->
                    if (file != partFile && file != targetFile) {
                        runCatching { file.delete() }
                    }
                }
                if (targetFile.exists()) targetFile.delete()
                targetWritten = true
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }

                UpdateDownloadResult.Ready(
                    release = release,
                    apkFile = targetFile,
                    actualSha256 = actualSha256,
                    sha256Verified = expected != null,
                )
            } catch (cancelled: CancellationException) {
                partFile.delete()
                if (targetWritten) targetFile.delete()
                throw cancelled
            } catch (_: UnknownHostException) {
                partFile.delete()
                if (targetWritten) targetFile.delete()
                coroutineContext.ensureActive()
                UpdateDownloadResult.Failed("网络已断开，下载中止。", release.htmlUrl)
            } catch (_: SocketTimeoutException) {
                partFile.delete()
                if (targetWritten) targetFile.delete()
                coroutineContext.ensureActive()
                UpdateDownloadResult.Failed("下载超时，请重试或改用浏览器下载。", release.htmlUrl)
            } catch (error: IOException) {
                partFile.delete()
                if (targetWritten) targetFile.delete()
                coroutineContext.ensureActive()
                UpdateDownloadResult.Failed("下载失败：${error.message ?: "请重试。"}", release.htmlUrl)
            } catch (error: Exception) {
                partFile.delete()
                if (targetWritten) targetFile.delete()
                coroutineContext.ensureActive()
                UpdateDownloadResult.Failed("处理安装包失败：${error.message ?: "未知错误。"}", release.htmlUrl)
            } finally {
                cancelHandle.dispose()
                runCatching { activeConn.get()?.disconnect() }
            }
        }
    }

    override fun canRequestPackageInstalls(): Boolean =
        appContext.packageManager.canRequestPackageInstalls()

    override fun buildUnknownSourcesSettingsIntent(): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${appContext.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    override fun buildInstallIntent(apkFile: File): Intent {
        require(apkFile.isFile && apkFile.length() > 0L) { "APK file missing or empty" }
        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            apkFile,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    override fun buildBrowserIntent(url: String): Intent {
        val safeUrl = if (UpdateRules.isTrustedRepoReleaseUrl(url)) url else UpdateRules.RELEASES_PAGE_URL
        return Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun safeApkFileName(apkName: String): String =
        apkName.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }

    /**
     * Validates that [apkFile] is a valid APK for this package with a strictly newer versionCode
     * and a matching signing certificate digest. Returns an error message or null if valid.
     */
    private fun validateApkArchive(apkFile: File): String? {
        val archiveInfo = getArchivePackageInfo(apkFile.absolutePath, withSigningInfo = true)
            ?: return "下载的安装包无效或已损坏，已删除文件。"
        if (archiveInfo.packageName != appContext.packageName) {
            return "下载的安装包包名不匹配，已删除文件。"
        }
        val currentCode = currentVersion().versionCode
        val archiveCode = archiveInfo.versionCodeCompat()
        if (currentCode > 0L && archiveCode <= currentCode) {
            return "安装包版本号（vc$archiveCode）不高于当前版本（vc$currentCode），已拒绝降级安装。"
        }
        val installedInfo = getInstalledPackageInfo(withSigningInfo = true)
        val installedCerts = installedInfo?.signingCertificateDigests().orEmpty()
        val archiveCerts = archiveInfo.signingCertificateDigests()
        if (archiveCerts.isEmpty()) {
            return "下载的安装包缺少有效签名，已删除文件。"
        }
        if (installedCerts.isNotEmpty() && archiveCerts.none { it in installedCerts }) {
            return "安装包签名证书与当前应用不一致，无法覆盖安装，已删除文件。"
        }
        return null
    }

    private fun getInstalledPackageInfo(withSigningInfo: Boolean): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val flags = if (withSigningInfo) PackageManager.GET_SIGNING_CERTIFICATES.toLong() else 0L
            appContext.packageManager.getPackageInfo(
                appContext.packageName,
                PackageManager.PackageInfoFlags.of(flags),
            )
        } else {
            val flags = when {
                !withSigningInfo -> 0
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> PackageManager.GET_SIGNING_CERTIFICATES
                else -> @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
            }
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageInfo(appContext.packageName, flags)
        }
    }.getOrNull()

    private fun getArchivePackageInfo(path: String, withSigningInfo: Boolean): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val flags = if (withSigningInfo) PackageManager.GET_SIGNING_CERTIFICATES.toLong() else 0L
            appContext.packageManager.getPackageArchiveInfo(
                path,
                PackageManager.PackageInfoFlags.of(flags),
            )
        } else {
            val flags = when {
                !withSigningInfo -> 0
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> PackageManager.GET_SIGNING_CERTIFICATES
                else -> @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
            }
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageArchiveInfo(path, flags)
        }
    }.getOrNull()

    private fun PackageInfo.versionCodeCompat(): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode
        else @Suppress("DEPRECATION") versionCode.toLong()

    private fun PackageInfo.signingCertificateDigests(): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = signingInfo ?: return emptySet()
            if (info.hasMultipleSigners()) info.apkContentsSigners else info.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION")
            signatures
        } ?: return emptySet()

        val md = MessageDigest.getInstance("SHA-256")
        return signatures.mapTo(HashSet()) { sig ->
            md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }
    }

    private fun sha256OfFile(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private data class HttpTextResponse(val code: Int, val body: String)

    private suspend fun fetchText(url: String, maxBytes: Int): HttpTextResponse {
        val activeConn = AtomicReference<HttpURLConnection?>(null)
        val cancelHandle = kotlin.coroutines.coroutineContext.job.invokeOnCompletion { cause ->
            if (cause != null) runCatching { activeConn.get()?.disconnect() }
        }
        try {
            val conn = openTrustedConnection(
                initialUrl = url,
                accept = "application/vnd.github+json",
                onConnectionOpened = { activeConn.set(it) },
            )
            activeConn.set(conn)
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            if (stream == null) return HttpTextResponse(code, "")
            val out = ByteArrayOutputStream()
            stream.use { input ->
                val buf = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    kotlin.coroutines.coroutineContext.ensureActive()
                    val read = input.read(buf)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) throw IOException("响应内容超出安全限制")
                    out.write(buf, 0, read)
                }
            }
            return HttpTextResponse(code, out.toString(Charsets.UTF_8.name()))
        } finally {
            cancelHandle.dispose()
            runCatching { activeConn.get()?.disconnect() }
        }
    }

    /**
     * Follows up to [MAX_REDIRECTS] redirects manually so every single hop is validated against
     * [UpdateRules.isTrustedHttpsUrl] (prevents HTTPS -> HTTP downgrade or untrusted redirect).
     * GitHub API headers are sent only to `api.github.com` and never forwarded to release CDNs.
     */
    private fun openTrustedConnection(
        initialUrl: String,
        accept: String,
        onConnectionOpened: (HttpURLConnection) -> Unit = {},
    ): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS + 1) { hop ->
            val trusted = if (hop == 0) {
                UpdateRules.isTrustedRepoReleaseUrl(currentUrl)
            } else {
                UpdateRules.isTrustedHttpsUrl(currentUrl)
            }
            if (!trusted) {
                throw IOException("拒绝访问不受信任的地址")
            }
            val parsedUrl = URL(currentUrl)
            val isApiHost = parsedUrl.host.lowercase(Locale.ROOT) == "api.github.com"
            val conn = (parsedUrl.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", if (isApiHost) accept else "*/*")
                if (isApiHost) {
                    setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                }
                setRequestProperty("User-Agent", "DRIFT-Android/${currentVersion().versionName}")
            }
            onConnectionOpened(conn)
            val code = try {
                conn.responseCode
            } catch (t: Throwable) {
                runCatching { conn.disconnect() }
                throw t
            }
            if (code in listOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                runCatching { conn.disconnect() }
                if (location.isNullOrBlank() || hop >= MAX_REDIRECTS) {
                    throw IOException("重定向次数过多或目标无效")
                }
                currentUrl = URL(parsedUrl, location).toString()
            } else {
                return conn
            }
        }
        throw IOException("重定向失败")
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 20_000
        private const val MAX_REDIRECTS = 5
        private const val MAX_METADATA_BYTES = 512 * 1024
        private const val MAX_CHECKSUM_BYTES = 64 * 1024
    }
}
