package com.drift.todo.update

import com.drift.todo.domain.UpdateRelease
import com.drift.todo.domain.UpdateRules

class UpdateFormatException(message: String) : IllegalArgumentException(message)

/**
 * Dependency-free parser for GitHub Releases API JSON responses (`/releases/latest` and `/releases`).
 */
object GitHubReleaseParser {
    fun parseLatestRelease(jsonText: String): UpdateRelease? {
        val root = try {
            MiniJsonReader(jsonText).parseRoot()
        } catch (error: IllegalArgumentException) {
            throw UpdateFormatException("更新信息格式无法识别：${error.message}")
        }
        val obj = root as? Map<*, *> ?: throw UpdateFormatException("更新信息顶层不是 JSON 对象。")
        return parseReleaseObject(obj)
    }

    fun parseReleaseList(jsonText: String, allowPrerelease: Boolean): UpdateRelease? {
        val root = try {
            MiniJsonReader(jsonText).parseRoot()
        } catch (error: IllegalArgumentException) {
            throw UpdateFormatException("更新列表格式无法识别：${error.message}")
        }
        val list = root as? List<*> ?: throw UpdateFormatException("更新列表顶层不是 JSON 数组。")
        val candidates = list.mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            val release = parseReleaseObject(obj) ?: return@mapNotNull null
            if (!allowPrerelease && release.isPrerelease) return@mapNotNull null
            release
        }
        return candidates.maxWithOrNull(
            compareBy { UpdateRules.parseVersion(it.versionName) },
        )
    }

    private fun parseReleaseObject(obj: Map<*, *>): UpdateRelease? {
        if (obj["draft"] == true) return null
        val tagName = (obj["tag_name"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val versionName = tagName.removePrefix("v").removePrefix("V")
        if (UpdateRules.parseVersion(versionName) == null) return null

        val isPrerelease = obj["prerelease"] == true || UpdateRules.isPrereleaseVersion(versionName)
        val title = (obj["name"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: tagName
        val notes = (obj["body"] as? String)?.trim().orEmpty()
        val htmlUrl = (obj["html_url"] as? String)?.trim()
            ?.takeIf { UpdateRules.isTrustedRepoReleaseUrl(it) }
            ?: UpdateRules.RELEASES_PAGE_URL
        val publishedAt = (obj["published_at"] as? String)?.trim()?.takeIf { it.isNotEmpty() }

        val assets = (obj["assets"] as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
        val apkAsset = pickBestApkAsset(assets) ?: return null
        val apkName = (apkAsset["name"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val apkUrl = (apkAsset["browser_download_url"] as? String)?.trim()
            ?.takeIf { UpdateRules.isTrustedRepoReleaseUrl(it) }
            ?: return null
        val apkSize = (apkAsset["size"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L

        val assetDigest = UpdateRules.parseAssetDigest(apkAsset["digest"] as? String)
        val bodyDigest = UpdateRules.parseSha256FromText(notes, apkName)
        val checksumAssetUrl = pickChecksumAssetUrl(assets, apkName)

        return UpdateRelease(
            tagName = tagName,
            versionName = versionName,
            title = title,
            notes = notes,
            htmlUrl = htmlUrl,
            apkName = apkName,
            apkDownloadUrl = apkUrl,
            apkSizeBytes = apkSize,
            expectedSha256 = assetDigest ?: bodyDigest,
            checksumAssetUrl = checksumAssetUrl,
            publishedAt = publishedAt,
            isPrerelease = isPrerelease,
        )
    }

    private fun pickBestApkAsset(assets: List<Map<*, *>>): Map<*, *>? {
        val signedReleaseApks = assets.filter { asset ->
            val name = (asset["name"] as? String)?.trim()?.lowercase().orEmpty()
            val url = (asset["browser_download_url"] as? String)?.trim().orEmpty()
            name.endsWith(".apk") &&
                !name.contains("androidtest") &&
                !name.contains("unsigned") &&
                !name.contains("debug") &&
                UpdateRules.isTrustedRepoReleaseUrl(url)
        }
        return signedReleaseApks.firstOrNull()
    }

    private fun pickChecksumAssetUrl(assets: List<Map<*, *>>, apkName: String): String? {
        val trusted = assets.filter { asset ->
            val url = (asset["browser_download_url"] as? String)?.trim().orEmpty()
            UpdateRules.isTrustedRepoReleaseUrl(url)
        }
        if (trusted.isEmpty()) return null
        val exact = trusted.firstOrNull { asset ->
            val name = (asset["name"] as? String)?.trim().orEmpty()
            name.equals("$apkName.sha256", ignoreCase = true) ||
                name.equals("$apkName.sha256.txt", ignoreCase = true)
        }
        if (exact != null) {
            return (exact["browser_download_url"] as? String)?.trim()
        }
        // Only fall back to generic multi-file checksum manifests, never another APK's *.apk.sha256.
        val generic = trusted.firstOrNull { asset ->
            val name = (asset["name"] as? String)?.trim()?.lowercase().orEmpty()
            name == "sha256sums" ||
                name == "sha256sums.txt" ||
                name == "checksums.txt"
        }
        return (generic?.get("browser_download_url") as? String)?.trim()
    }
}

private class MiniJsonReader(private val src: String) {
    private var pos = 0
    private var nodeCount = 0

    fun parseRoot(): Any? {
        skipWs()
        val value = readValue(depth = 0)
        skipWs()
        if (pos < src.length) throw IllegalArgumentException("尾部存在多余字符")
        return value
    }

    private fun readValue(depth: Int): Any? {
        if (depth > MAX_DEPTH) throw IllegalArgumentException("JSON 嵌套层数过多")
        if (++nodeCount > MAX_NODES) throw IllegalArgumentException("JSON 元素数量过多")
        skipWs()
        if (pos >= src.length) throw IllegalArgumentException("JSON 提前结束")
        return when (src[pos]) {
            '{' -> readObject(depth)
            '[' -> readArray(depth)
            '"' -> readString()
            't' -> expectLiteral("true", true)
            'f' -> expectLiteral("false", false)
            'n' -> expectLiteral("null", null)
            '-', in '0'..'9' -> readNumber()
            else -> throw IllegalArgumentException("不认识的字符 '${src[pos]}'")
        }
    }

    private fun readObject(depth: Int): Map<String, Any?> {
        pos++ // '{'
        skipWs()
        val map = LinkedHashMap<String, Any?>()
        if (pos < src.length && src[pos] == '}') {
            pos++
            return map
        }
        while (true) {
            skipWs()
            if (pos >= src.length || src[pos] != '"') {
                throw IllegalArgumentException("对象键必须是字符串")
            }
            val key = readString()
            skipWs()
            if (pos >= src.length || src[pos] != ':') {
                throw IllegalArgumentException("缺少冒号")
            }
            pos++
            map[key] = readValue(depth + 1)
            skipWs()
            if (pos >= src.length) throw IllegalArgumentException("对象未闭合")
            when (src[pos]) {
                ',' -> pos++
                '}' -> {
                    pos++
                    return map
                }
                else -> throw IllegalArgumentException("对象内语法错误")
            }
        }
    }

    private fun readArray(depth: Int): List<Any?> {
        pos++ // '['
        skipWs()
        val list = ArrayList<Any?>()
        if (pos < src.length && src[pos] == ']') {
            pos++
            return list
        }
        while (true) {
            list.add(readValue(depth + 1))
            skipWs()
            if (pos >= src.length) throw IllegalArgumentException("数组未闭合")
            when (src[pos]) {
                ',' -> pos++
                ']' -> {
                    pos++
                    return list
                }
                else -> throw IllegalArgumentException("数组内语法错误")
            }
        }
    }

    private fun readString(): String {
        pos++ // '"'
        val out = StringBuilder()
        while (pos < src.length) {
            val c = src[pos++]
            when (c) {
                '"' -> return out.toString()
                '\\' -> {
                    if (pos >= src.length) throw IllegalArgumentException("转义未结束")
                    when (val esc = src[pos++]) {
                        '"', '\\', '/' -> out.append(esc)
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            if (pos + 4 > src.length) throw IllegalArgumentException("Unicode 转义不完整")
                            val hex = src.substring(pos, pos + 4)
                            if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                                throw IllegalArgumentException("非法 Unicode 转义")
                            }
                            out.append(hex.toInt(16).toChar())
                            pos += 4
                        }
                        else -> throw IllegalArgumentException("未知转义 \\$esc")
                    }
                }
                else -> out.append(c)
            }
        }
        throw IllegalArgumentException("字符串未闭合")
    }

    private fun readNumber(): Number {
        val start = pos
        if (src[pos] == '-') pos++
        val intStart = pos
        while (pos < src.length && src[pos] in '0'..'9') pos++
        if (pos == intStart) throw IllegalArgumentException("非法数字")
        var isFloat = false
        if (pos < src.length && src[pos] == '.') {
            isFloat = true
            pos++
            val fracStart = pos
            while (pos < src.length && src[pos] in '0'..'9') pos++
            if (pos == fracStart) throw IllegalArgumentException("非法数字")
        }
        if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
            isFloat = true
            pos++
            if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
            val expStart = pos
            while (pos < src.length && src[pos] in '0'..'9') pos++
            if (pos == expStart) throw IllegalArgumentException("非法数字")
        }
        val token = src.substring(start, pos)
        return if (isFloat) {
            val d = token.toDoubleOrNull() ?: throw IllegalArgumentException("非法数字 $token")
            if (!d.isFinite()) throw IllegalArgumentException("数字超出范围 $token")
            d
        } else {
            token.toLongOrNull() ?: run {
                val d = token.toDoubleOrNull() ?: throw IllegalArgumentException("非法数字 $token")
                if (!d.isFinite()) throw IllegalArgumentException("数字超出范围 $token")
                d
            }
        }
    }

    private fun <T> expectLiteral(word: String, result: T): T {
        if (!src.startsWith(word, pos)) throw IllegalArgumentException("期望 $word")
        pos += word.length
        return result
    }

    private fun skipWs() {
        while (pos < src.length) {
            when (src[pos]) {
                ' ', '\t', '\r', '\n' -> pos++
                else -> return
            }
        }
    }

    private companion object {
        const val MAX_DEPTH = 32
        const val MAX_NODES = 100_000
    }
}
