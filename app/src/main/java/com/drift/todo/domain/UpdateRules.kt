package com.drift.todo.domain

import java.net.URI
import java.util.Locale

data class AppVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null,
) : Comparable<AppVersion> {
    override fun compareTo(other: AppVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        val a = preRelease
        val b = other.preRelease
        return when {
            a == null && b == null -> 0
            a == null -> 1 // stable release > pre-release
            b == null -> -1
            else -> comparePreRelease(a, b)
        }
    }

    private fun comparePreRelease(a: String, b: String): Int {
        val partsA = a.split('.')
        val partsB = b.split('.')
        val limit = minOf(partsA.size, partsB.size)
        for (i in 0 until limit) {
            val pa = partsA[i]
            val pb = partsB[i]
            val isNumA = pa.isNotEmpty() && pa.all { it in '0'..'9' }
            val isNumB = pb.isNotEmpty() && pb.all { it in '0'..'9' }
            val cmp = when {
                isNumA && isNumB -> compareUnsignedDecimal(pa, pb)
                isNumA -> -1 // numeric identifiers have lower precedence than non-numeric
                isNumB -> 1
                else -> pa.compareTo(pb, ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return partsA.size.compareTo(partsB.size)
    }

    private fun compareUnsignedDecimal(a: String, b: String): Int {
        val na = a.trimStart('0').ifEmpty { "0" }
        val nb = b.trimStart('0').ifEmpty { "0" }
        if (na.length != nb.length) return na.length.compareTo(nb.length)
        return na.compareTo(nb)
    }
}

data class UpdateRelease(
    val tagName: String,
    val versionName: String,
    val title: String,
    val notes: String,
    val htmlUrl: String,
    val apkName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val expectedSha256: String?,
    val checksumAssetUrl: String?,
    val publishedAt: String?,
    val isPrerelease: Boolean,
)

/**
 * Pure rules for online update checking, SemVer comparison, trusted GitHub URLs,
 * and SHA-256 verification. Kept Android-free for direct JVM testing.
 */
object UpdateRules {
    const val GITHUB_OWNER: String = "barrer09"
    const val GITHUB_REPO: String = "TODO"
    const val LATEST_RELEASE_API_URL: String =
        "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
    const val RELEASES_LIST_API_URL: String =
        "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases?per_page=5"
    const val RELEASES_PAGE_URL: String =
        "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases"
    const val MAX_APK_SIZE_BYTES: Long = 100L * 1024L * 1024L

    private val TrustedHosts = setOf(
        "github.com",
        "api.github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com",
    )

    private val VersionPattern = Regex(
        """^[vV]?(\d+)\.(\d+)(?:\.(\d+))?(?:-([0-9A-Za-z.-]+))?(?:\+[0-9A-Za-z.-]+)?$""",
    )
    private val Sha256HexPattern = Regex("""^[0-9a-fA-F]{64}$""")
    private val Sha256InlinePattern = Regex("""(?i)\bsha-?256\b\s*[:=：]?\s*`?([0-9a-f]{64})(?![0-9a-f])`?""")
    private val WhitespacePattern = Regex("""\s+""")

    fun parseVersion(raw: String): AppVersion? {
        val trimmed = raw.trim()
        val match = VersionPattern.matchEntire(trimmed) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].toIntOrNull() ?: return null
        val patchRaw = match.groupValues[3]
        val patch = if (patchRaw.isEmpty()) 0 else patchRaw.toIntOrNull() ?: return null
        val pre = match.groupValues[4].takeIf { it.isNotEmpty() }
        return AppVersion(major, minor, patch, pre)
    }

    /** True when [remoteVersion] is strictly newer than [currentVersion]. */
    fun isNewer(remoteVersion: String, currentVersion: String): Boolean {
        val remote = parseVersion(remoteVersion) ?: return false
        val current = parseVersion(currentVersion) ?: return false
        return remote > current
    }

    fun isPrereleaseVersion(versionName: String): Boolean =
        parseVersion(versionName)?.preRelease != null

    /**
     * Restricts update API calls, redirects, and APK downloads to HTTPS endpoints on exact
     * trusted GitHub / GitHub Release CDN hosts, blocking userInfo and non-standard ports.
     */
    fun isTrustedHttpsUrl(url: String): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        if (!"https".equals(uri.scheme, ignoreCase = true)) return false
        if (uri.rawUserInfo != null) return false
        if (uri.port != -1 && uri.port != 443) return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        if (host.startsWith(".")) return false
        return host in TrustedHosts
    }

    /**
     * Stricter check for initial release metadata / asset URLs: enforces this repository's
     * path prefix when pointing at `github.com` or `api.github.com`.
     */
    fun isTrustedRepoReleaseUrl(url: String): Boolean {
        if (!isTrustedHttpsUrl(url)) return false
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        val path = uri.rawPath.orEmpty()
        if (hasUnsafePathSegment(path)) return false
        return when (host) {
            "github.com" -> pathWithin(path, "/$GITHUB_OWNER/$GITHUB_REPO/releases")
            "api.github.com" -> pathWithin(path, "/repos/$GITHUB_OWNER/$GITHUB_REPO/releases")
            else -> true // trusted release asset CDN hosts
        }
    }

    private fun hasUnsafePathSegment(rawPath: String): Boolean {
        if (rawPath.contains('\\') || rawPath.contains("%2e", ignoreCase = true) ||
            rawPath.contains("%2f", ignoreCase = true) || rawPath.contains("%5c", ignoreCase = true)
        ) {
            return true
        }
        return rawPath.split('/').any { it == "." || it == ".." }
    }

    private fun pathWithin(path: String, prefix: String): Boolean =
        path.equals(prefix, ignoreCase = true) || path.startsWith("$prefix/", ignoreCase = true)

    /** Extracts a normalized 64-char lowercase hex SHA-256 from a GitHub asset digest ("sha256:..."). */
    fun parseAssetDigest(digest: String?): String? {
        if (digest.isNullOrBlank()) return null
        val trimmed = digest.trim()
        val hex = if (trimmed.startsWith("sha256:", ignoreCase = true)) {
            trimmed.substringAfter(':').trim()
        } else {
            trimmed
        }
        return hex.takeIf { Sha256HexPattern.matches(it) }?.lowercase(Locale.ROOT)
    }

    /**
     * Extracts a 64-char lowercase hex SHA-256 from a checksum file (e.g. `sha256sum` output)
     * or release notes body. Prefers a line mentioning [apkName] when multiple hashes exist,
     * and refuses a single-line checksum whose explicit filename disagrees with [apkName].
     */
    fun parseSha256FromText(text: String?, apkName: String? = null): String? {
        if (text.isNullOrBlank()) return null
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()

        // 1. Standard sha256sum format: "<64-hex>  <filename>" or "<64-hex> *<filename>"
        val sumMatches = lines.mapNotNull { line ->
            val parts = line.split(WhitespacePattern, limit = 2)
            val hash = parts.firstOrNull()?.takeIf { Sha256HexPattern.matches(it) }?.lowercase(Locale.ROOT)
                ?: return@mapNotNull null
            val target = parts.getOrNull(1)?.trimStart('*')?.trim()?.takeIf { it.isNotEmpty() }
            hash to target
        }
        if (sumMatches.isNotEmpty()) {
            if (!apkName.isNullOrBlank()) {
                val exact = sumMatches.firstOrNull { (_, target) ->
                    target != null && (target.equals(apkName, ignoreCase = true) ||
                        target.endsWith("/$apkName", ignoreCase = true) ||
                        target.endsWith("\\$apkName", ignoreCase = true))
                }
                if (exact != null) return exact.first
            }
            if (sumMatches.size == 1 && (apkName.isNullOrBlank() || sumMatches.first().second == null)) {
                return sumMatches.first().first
            }
        }

        // 2. Inline declaration in release notes: "SHA-256: <64-hex>"
        val inline = Sha256InlinePattern.find(text)?.groupValues?.getOrNull(1)
        if (inline != null && Sha256HexPattern.matches(inline)) {
            return inline.lowercase(Locale.ROOT)
        }
        return null
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "未知大小"
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
        }
    }
}
