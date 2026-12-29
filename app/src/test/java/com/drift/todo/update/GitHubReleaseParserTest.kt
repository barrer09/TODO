package com.drift.todo.update

import com.drift.todo.domain.UpdateRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubReleaseParserTest {
    private val validHash = "ff752e8fd1206c483ef9bb3f809a4c0b25cfa7b8b8d3aeea15da627adba5d0b1"

    @Test
    fun parseLatestReleasePrefersSignedReleaseApkAndReadsDigestAndChecksumAsset() {
        val json = """
            {
              "tag_name": "v0.1.0",
              "name": "DRIFT 0.1.0",
              "draft": false,
              "prerelease": false,
              "published_at": "2026-12-29T12:00:00Z",
              "html_url": "https://github.com/barrer09/TODO/releases/tag/v0.1.0",
              "body": "视觉与动效升级\\n支持在线获取更新",
              "assets": [
                {
                  "name": "app-debug-androidTest.apk",
                  "size": 1771054,
                  "browser_download_url": "https://github.com/barrer09/TODO/releases/download/v0.1.0/app-debug-androidTest.apk"
                },
                {
                  "name": "app-release-unsigned.apk",
                  "size": 1170000,
                  "browser_download_url": "https://github.com/barrer09/TODO/releases/download/v0.1.0/app-release-unsigned.apk"
                },
                {
                  "name": "drift-0.1.0.apk",
                  "size": 1179148,
                  "digest": "sha256:$validHash",
                  "browser_download_url": "https://github.com/barrer09/TODO/releases/download/v0.1.0/drift-0.1.0.apk"
                },
                {
                  "name": "drift-0.1.0.apk.sha256",
                  "size": 90,
                  "browser_download_url": "https://github.com/barrer09/TODO/releases/download/v0.1.0/drift-0.1.0.apk.sha256"
                }
              ]
            }
        """.trimIndent()

        val release = GitHubReleaseParser.parseLatestRelease(json)
        assertNotNull(release)
        release!!
        assertEquals("v0.1.0", release.tagName)
        assertEquals("0.1.0", release.versionName)
        assertEquals("drift-0.1.0.apk", release.apkName)
        assertEquals(1179148L, release.apkSizeBytes)
        assertEquals(validHash, release.expectedSha256)
        assertEquals(
            "https://github.com/barrer09/TODO/releases/download/v0.1.0/drift-0.1.0.apk.sha256",
            release.checksumAssetUrl,
        )
        assertFalse(release.isPrerelease)
        assertTrue(UpdateRules.isNewer(release.versionName, "0.1.0-beta.4"))
    }

    @Test
    fun parseReleaseListRespectsPrereleaseFlagAndSkipsDrafts() {
        val json = """
            [
              {
                "tag_name": "v0.2.0",
                "draft": true,
                "prerelease": false,
                "assets": [
                  {
                    "name": "drift-0.2.0.apk",
                    "size": 1200000,
                    "browser_download_url": "https://github.com/barrer09/TODO/releases/download/v0.2.0/drift-0.2.0.apk"
                  }
                ]
              },
              {
                "tag_name": "v0.1.0-beta.5",
                "draft": false,
                "prerelease": true,
                "body": "Beta 5 修复",
                "assets": [
                  {
                    "name": "drift-beta5.apk",
                    "size": 1180000,
                    "browser_download_url": "https://github.com/barrer09/TODO/releases/download/v0.1.0-beta.5/drift-beta5.apk"
                  }
                ]
              }
            ]
        """.trimIndent()

        assertNull(GitHubReleaseParser.parseReleaseList(json, allowPrerelease = false))
        val beta = GitHubReleaseParser.parseReleaseList(json, allowPrerelease = true)
        assertNotNull(beta)
        assertEquals("0.1.0-beta.5", beta!!.versionName)
        assertTrue(beta.isPrerelease)
    }

    @Test
    fun parseLatestReleaseIgnoresUntrustedHttpAssetUrls() {
        val json = """
            {
              "tag_name": "v0.1.0",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "drift.apk",
                  "size": 1000,
                  "browser_download_url": "http://github.com/barrer09/TODO/releases/download/v0.1.0/drift.apk"
                }
              ]
            }
        """.trimIndent()
        assertNull(GitHubReleaseParser.parseLatestRelease(json))
    }

    @Test(expected = UpdateFormatException::class)
    fun parseLatestReleaseRejectsMalformedJson() {
        GitHubReleaseParser.parseLatestRelease("{broken")
    }

    @Test
    fun parseLatestReleaseRefusesUnsignedOrDebugOnlyReleasesAndMismatchedChecksumFallback() {
        val unsignedOnly = """
            {
              "tag_name": "v0.2.0",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "app-release-unsigned.apk",
                  "size": 1000,
                  "browser_download_url": "https://github.com/barrer09/TODO/releases/download/v0.2.0/app-release-unsigned.apk"
                },
                {
                  "name": "app-debug.apk",
                  "size": 1000,
                  "browser_download_url": "https://github.com/barrer09/TODO/releases/download/v0.2.0/app-debug.apk"
                }
              ]
            }
        """.trimIndent()
        assertNull(GitHubReleaseParser.parseLatestRelease(unsignedOnly))

        val mismatchedChecksum = """
            {
              "tag_name": "v0.2.0",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "drift-0.2.0.apk",
                  "size": 1000,
                  "browser_download_url": "https://github.com/barrer09/TODO/releases/download/v0.2.0/drift-0.2.0.apk"
                },
                {
                  "name": "app-debug.apk.sha256",
                  "size": 90,
                  "browser_download_url": "https://github.com/barrer09/TODO/releases/download/v0.2.0/app-debug.apk.sha256"
                }
              ]
            }
        """.trimIndent()
        val parsed = GitHubReleaseParser.parseLatestRelease(mismatchedChecksum)
        assertNotNull(parsed)
        assertNull(parsed!!.checksumAssetUrl)
    }

    @Test(expected = UpdateFormatException::class)
    fun parseLatestReleaseRejectsExcessiveNestingWithoutStackOverflow() {
        val deeplyNested = "[".repeat(64) + "]".repeat(64)
        GitHubReleaseParser.parseLatestRelease(deeplyNested)
    }
}
