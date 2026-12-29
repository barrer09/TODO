package com.drift.todo.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.drift.todo.domain.UpdateRelease
import com.drift.todo.domain.UpdateRules
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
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

interface AppUpdater {
    fun currentVersion(): CurrentAppVersion
    suspend fun checkForUpdate(): UpdateCheckResult
    suspend fun downloadUpdate(
        release: UpdateRelease,
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): UpdateDownloadResult

    fun canRequestPackageInstalls(): Boolean
    fun buildUnknownSourcesSettingsIntent(): Intent
    fun buildInstallIntent(apkFile: File): Intent
    fun buildBrowserIntent(url: String): Intent
}

class GitHubAppUpdater(
    private val context: Context,
) : AppUpdater {
    private val appContext = context.applicationContext

    override fun currentVersion(): CurrentAppVersion {
        val info = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.packageManager.getPackageInfo(
                    appContext.packageName,
                    PackageManager.PackageInfoFlags.of(0),
                )
            } else {
                @Suppress("DEPRECATION")
                appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            }
        }.getOrNull()
        val versionName = info?.versionName?.takeIf { it.isNotBlank() } ?: "0.0.0"
        val versionCode = if (info != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
            else @Suppress("DEPRECATION") info.versionCode.toLong()
        } else {
            0L
        }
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
                if (listResp.code in 200..299) {
                    val listCandidate = GitHubReleaseParser.parseReleaseList(
                        jsonText = listResp.body,
                        allowPrerelease = currentIsPre,
                    )
                    if (listCandidate != null) {
                        release = listCandidate
                    }
                }
            }

            if (release == null) {
                return@withContext UpdateCheckResult.UpToDate(current.versionName)
            }

            if (!UpdateRules.isNewer(release.versionName, current.versionName)) {
                return@withContext UpdateCheckResult.UpToDate(current.versionName)
            }

            // Resolve optional checksum asset if digest wasn't embedded in API/body.
            val resolvedRelease = if (release.expectedSha256 == null && release.checksumAssetUrl != null) {
                val checksumText = runCatching {
                    val resp = fetchText(release.checksumAssetUrl, maxBytes = MAX_CHECKSUM_BYTES)
                    if (resp.code in 200..299) resp.body else null
                }.getOrNull()
                val parsed = UpdateRules.parseSha256FromText(checksumText, release.apkName)
                if (parsed != null) release.copy(expectedSha256 = parsed) else release
            } else {
                release
            }

            UpdateCheckResult.Available(resolvedRelease)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: UpdateFormatException) {
            UpdateCheckResult.Failed(error.message ?: "无法解析更新信息。")
        } catch (_: UnknownHostException) {
            UpdateCheckResult.Failed("当前无法连接网络，请检查联网后再试。")
        } catch (_: SocketTimeoutException) {
            UpdateCheckResult.Failed("连接 GitHub 超时，请稍后再试或用浏览器打开发布页。")
        } catch (error: IOException) {
            UpdateCheckResult.Failed("网络请求失败：${error.message ?: "请稍后再试。"}")
        } catch (error: Exception) {
            UpdateCheckResult.Failed("检查更新时发生错误：${error.message ?: "未知错误。"}")
        }
    }

    override suspend fun downloadUpdate(
        release: UpdateRelease,
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): UpdateDownloadResult = withContext(Dispatchers.IO) {
        if (!UpdateRules.isTrustedHttpsUrl(release.apkDownloadUrl)) {
            return@withContext UpdateDownloadResult.Failed(
                "下载地址不在受信任的 GitHub HTTPS 域名内，已拒绝下载。",
                release.htmlUrl,
            )
        }
        if (release.apkSizeBytes > UpdateRules.MAX_APK_SIZE_BYTES) {
            return@withContext UpdateDownloadResult.Failed(
                "安装包体积超过安全上限，请前往发布页手动核对。",
                release.htmlUrl,
            )
        }

        val updatesDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
        // Clean stale downloads before writing the new APK.
        updatesDir.listFiles()?.forEach { file -> runCatching { file.delete() } }

        val safeName = release.apkName.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
        val partFile = File(updatesDir, "$safeName.part")
        val targetFile = File(updatesDir, safeName)

        var conn: HttpURLConnection? = null
        try {
            conn = openTrustedConnection(release.apkDownloadUrl, accept = "application/octet-stream")
            val code = conn.responseCode
            if (code !in 200..299) {
                return@withContext UpdateDownloadResult.Failed(
                    "下载安装包失败（HTTP $code），可改用浏览器打开发布页。",
                    release.htmlUrl,
                )
            }
            val contentLength = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
            if (contentLength > UpdateRules.MAX_APK_SIZE_BYTES) {
                return@withContext UpdateDownloadResult.Failed(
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
                return@withContext UpdateDownloadResult.Failed(
                    "安装包 SHA-256 校验未通过，已自动删除下载文件。请重试或前往发布页核对。",
                    release.htmlUrl,
                )
            }

            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }

            // Verify that the downloaded file is a valid APK matching this app's package name.
            val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.packageManager.getPackageArchiveInfo(
                    targetFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(0),
                )
            } else {
                @Suppress("DEPRECATION")
                appContext.packageManager.getPackageArchiveInfo(targetFile.absolutePath, 0)
            }
            if (archiveInfo == null || archiveInfo.packageName != appContext.packageName) {
                targetFile.delete()
                return@withContext UpdateDownloadResult.Failed(
                    "下载的安装包无效或包名不匹配，已删除文件。",
                    release.htmlUrl,
                )
            }

            UpdateDownloadResult.Ready(
                release = release,
                apkFile = targetFile,
                actualSha256 = actualSha256,
                sha256Verified = expected != null,
            )
        } catch (cancelled: CancellationException) {
            partFile.delete()
            targetFile.delete()
            throw cancelled
        } catch (_: UnknownHostException) {
            partFile.delete()
            UpdateDownloadResult.Failed("网络已断开，下载中止。", release.htmlUrl)
        } catch (_: SocketTimeoutException) {
            partFile.delete()
            UpdateDownloadResult.Failed("下载超时，请重试或改用浏览器下载。", release.htmlUrl)
        } catch (error: IOException) {
            partFile.delete()
            UpdateDownloadResult.Failed("下载失败：${error.message ?: "请重试。"}", release.htmlUrl)
        } catch (error: Exception) {
            partFile.delete()
            UpdateDownloadResult.Failed("处理安装包失败：${error.message ?: "未知错误。"}", release.htmlUrl)
        } finally {
            conn?.disconnect()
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
        val safeUrl = if (UpdateRules.isTrustedHttpsUrl(url)) url else UpdateRules.RELEASES_PAGE_URL
        return Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private data class HttpTextResponse(val code: Int, val body: String)

    private fun fetchText(url: String, maxBytes: Int): HttpTextResponse {
        val conn = openTrustedConnection(url, accept = "application/vnd.github+json")
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            if (stream == null) return HttpTextResponse(code, "")
            val out = ByteArrayOutputStream()
            stream.use { input ->
                val buf = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) throw IOException("响应内容超出安全限制")
                    out.write(buf, 0, read)
                }
            }
            return HttpTextResponse(code, out.toString(Charsets.UTF_8.name()))
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Follows up to [MAX_REDIRECTS] redirects manually so every single hop is validated against
     * [UpdateRules.isTrustedHttpsUrl] (prevents HTTPS -> HTTP downgrade or untrusted redirect).
     */
    private fun openTrustedConnection(initialUrl: String, accept: String): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS + 1) { hop ->
            if (!UpdateRules.isTrustedHttpsUrl(currentUrl)) {
                throw IOException("拒绝访问不受信任的地址")
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", accept)
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "DRIFT-Android/${currentVersion().versionName}")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank() || hop >= MAX_REDIRECTS) {
                    throw IOException("重定向次数过多或目标无效")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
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
