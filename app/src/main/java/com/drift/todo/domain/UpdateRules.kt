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
            val numA = pa.toLongOrNull()
            val numB = pb.toLongOrNull()
            val cmp = when {
                numA != null && numB != null -> numA.compareTo(numB)
                numA != null -> -1 // numeric identifiers have lower precedence than non-numeric
                numB != null -> 1
                else -> pa.compareTo(pb, ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return partsA.size.compareTo(partsB.size)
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

    private val VersionPattern = Regex(
        """^[vV]?(\d+)\.(\d+)(?:\.(\d+))?(?:-([0-9A-Za-z.-]+))?(?:\+[0-9A-Za-z.-]+)?$""",
    )
    private val Sha256HexPattern = Regex("""^[0-9a-fA-F]{64}$""")
    private val Sha256InlinePattern = Regex("""(?i)\bsha-?256\b\s*[:=：]?\s*`?([0-9a-f]{64})`?""")

    fun parseVersion(raw: String): AppVersion? {
        val trimmed = raw.trim()
        val match = VersionPattern.matchEntire(trimmed) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].toIntOrNull() ?: return null
        val patch = match.groupValues[3].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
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
     * Restricts update API calls, redirects, and APK downloads to HTTPS endpoints on GitHub domains.
     */
    fun isTrustedHttpsUrl(url: String): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        if (!"https".equals(uri.scheme, ignoreCase = true)) return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        return host == "github.com" ||
            host == "api.github.com" ||
            host.endsWith(".githubusercontent.com") ||
            host.endsWith(".github.com")
    }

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
     * or release notes body. Prefers a line mentioning [apkName] when multiple hashes exist.
     */
    fun parseSha256FromText(text: String?, apkName: String? = null): String? {
        if (text.isNullOrBlank()) return null
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()

        // 1. Standard sha256sum format: "<64-hex>  <filename>" or "<64-hex> *<filename>"
        val sumMatches = lines.mapNotNull { line ->
            val parts = line.split(Regex("""\s+"""), limit = 2)
            val hash = parts.firstOrNull()?.takeIf { Sha256HexPattern.matches(it) }?.lowercase(Locale.ROOT)
                ?: return@mapNotNull null
            val target = parts.getOrNull(1)?.trimStart('*')?.trim()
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
            if (sumMatches.size == 1) return sumMatches.first().first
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
