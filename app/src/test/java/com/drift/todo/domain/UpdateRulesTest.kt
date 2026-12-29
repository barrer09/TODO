package com.drift.todo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateRulesTest {
    @Test
    fun semVerComparisonHandlesStableVsPrereleaseAndNumericParts() {
        assertTrue(UpdateRules.isNewer("0.1.0", "0.1.0-beta.4"))
        assertTrue(UpdateRules.isNewer("v0.1.0-beta.5", "0.1.0-beta.4"))
        assertTrue(UpdateRules.isNewer("0.1.0-beta.10", "0.1.0-beta.2"))
        assertTrue(UpdateRules.isNewer("0.2.0", "0.1.9"))
        assertTrue(UpdateRules.isNewer("1.0.0", "0.9.9"))

        assertFalse(UpdateRules.isNewer("0.1.0-beta.4", "0.1.0-beta.4"))
        assertFalse(UpdateRules.isNewer("0.1.0-beta.4", "0.1.0"))
        assertFalse(UpdateRules.isNewer("0.1.0-beta.3", "0.1.0-beta.4"))
        assertFalse(UpdateRules.isNewer("not-a-version", "0.1.0-beta.4"))
    }

    @Test
    fun trustedHttpsUrlAllowlistBlocksHttpAndForeignHosts() {
        assertTrue(UpdateRules.isTrustedHttpsUrl("https://api.github.com/repos/barrer09/TODO/releases/latest"))
        assertTrue(UpdateRules.isTrustedHttpsUrl("https://github.com/barrer09/TODO/releases/download/v0.1.0/app-release.apk"))
        assertTrue(UpdateRules.isTrustedHttpsUrl("https://objects.githubusercontent.com/github-production-release-asset/foo.apk"))
        assertTrue(UpdateRules.isTrustedHttpsUrl("https://release-assets.githubusercontent.com/bar.apk"))

        assertFalse(UpdateRules.isTrustedHttpsUrl("http://github.com/barrer09/TODO/releases"))
        assertFalse(UpdateRules.isTrustedHttpsUrl("https://evil.example.com/app.apk"))
        assertFalse(UpdateRules.isTrustedHttpsUrl("https://github.com.evil.example/app.apk"))
        assertFalse(UpdateRules.isTrustedHttpsUrl("file:///sdcard/app.apk"))
        assertFalse(UpdateRules.isTrustedHttpsUrl(""))
    }

    @Test
    fun sha256ParsingSupportsAssetDigestSumFilesAndReleaseBody() {
        val hashA = "a".repeat(64)
        val hashB = "0123456789abcdef".repeat(4)

        assertEquals(hashA, UpdateRules.parseAssetDigest("sha256:${hashA.uppercase()}"))
        assertEquals(hashB, UpdateRules.parseAssetDigest(hashB))
        assertNull(UpdateRules.parseAssetDigest("sha256:1234"))

        val sumFile = """
            $hashA  app-debug.apk
            $hashB *app-release.apk
        """.trimIndent()
        assertEquals(hashB, UpdateRules.parseSha256FromText(sumFile, "app-release.apk"))
        assertEquals(hashA, UpdateRules.parseSha256FromText(sumFile, "app-debug.apk"))
        assertNull(UpdateRules.parseSha256FromText(sumFile, "other.apk"))

        val body = """
            ## 更新内容
            - 支持在线更新
            SHA-256: `$hashB`
        """.trimIndent()
        assertEquals(hashB, UpdateRules.parseSha256FromText(body, "app-release.apk"))
        assertEquals(hashA, UpdateRules.parseSha256FromText(hashA, "app-release.apk"))
        assertNull(UpdateRules.parseSha256FromText("没有校验值", "app-release.apk"))
    }

    @Test
    fun formatBytesProducesReadableUnits() {
        assertEquals("512 B", UpdateRules.formatBytes(512L))
        assertEquals("10.0 KB", UpdateRules.formatBytes(10L * 1024L))
        assertEquals("1.12 MB", UpdateRules.formatBytes(1_179_148L))
    }
}
