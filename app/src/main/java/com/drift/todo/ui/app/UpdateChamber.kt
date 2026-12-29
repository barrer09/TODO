package com.drift.todo.ui.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.drift.todo.domain.UpdateRelease
import com.drift.todo.domain.UpdateRules
import com.drift.todo.ui.theme.LocalDriftPalette
import java.io.File

internal sealed interface UpdateUiState {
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

/**
 * The update bay: manual-only version checks against GitHub Releases (barrer09/TODO),
 * in-app HTTPS download with SHA-256 verification, and FileProvider system install handoff.
 */
@Composable
internal fun UpdateChamber(
    currentVersionLabel: String,
    state: UpdateUiState,
    canInstallPackages: Boolean,
    onCheck: () -> Unit,
    onDownload: (UpdateRelease) -> Unit,
    onCancelDownload: () -> Unit,
    onInstall: (File) -> Unit,
    onOpenInstallPermission: () -> Unit,
    onOpenBrowser: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    Chamber("UPDATE BAY / 在线更新", onDismiss) {
        DriftText(
            "当前版本：$currentVersionLabel\n更新来源：GitHub Releases（${UpdateRules.GITHUB_OWNER}/${UpdateRules.GITHUB_REPO}）",
            size = 13,
            mono = true,
            color = Fog,
        )
        DriftText(
            "只会在你点击时联网检查与下载，不会在后台自动联网，也不上传任何任务或设备信息。",
            size = 12,
            color = Fog,
        )

        when (state) {
            UpdateUiState.Idle -> {
                OrbitAction(
                    label = "检查更新",
                    onClick = onCheck,
                    modifier = Modifier.fillMaxWidth(),
                    selected = true,
                    description = "检查 GitHub Releases 新版本",
                )
                OrbitAction(
                    label = "在浏览器打开发布页",
                    onClick = { onOpenBrowser(UpdateRules.RELEASES_PAGE_URL) },
                    modifier = Modifier.fillMaxWidth(),
                    description = "在浏览器打开 GitHub 发布页",
                )
            }

            UpdateUiState.Checking -> {
                OperationNotice(message = "正在连接 GitHub Releases 检查最新版本…", isError = false)
                OrbitAction(
                    label = "检查中…",
                    onClick = {},
                    modifier = Modifier.fillMaxWidth(),
                    enabled = false,
                )
            }

            is UpdateUiState.UpToDate -> {
                OperationNotice(message = "当前已是最新版本（v${state.currentVersion}）。", isError = false)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OrbitAction(
                        label = "重新检查",
                        onClick = onCheck,
                        modifier = Modifier.weight(1f),
                        selected = true,
                    )
                    OrbitAction(
                        label = "打开发布页",
                        onClick = { onOpenBrowser(UpdateRules.RELEASES_PAGE_URL) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            is UpdateUiState.Available -> {
                val release = state.release
                ReleaseSummaryCard(release)
                OrbitAction(
                    label = "下载安装包（${UpdateRules.formatBytes(release.apkSizeBytes)}）",
                    onClick = { onDownload(release) },
                    modifier = Modifier.fillMaxWidth(),
                    selected = true,
                    description = "下载新版本安装包 ${release.apkName}",
                )
                OrbitAction(
                    label = "在浏览器打开发布页",
                    onClick = { onOpenBrowser(release.htmlUrl) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            is UpdateUiState.Downloading -> {
                val progress = if (state.totalBytes > 0L) {
                    (state.downloadedBytes.toFloat() / state.totalBytes.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                val percent = (progress * 100f).toInt()
                val sizeText = if (state.totalBytes > 0L) {
                    "${UpdateRules.formatBytes(state.downloadedBytes)} / ${UpdateRules.formatBytes(state.totalBytes)}（$percent%）"
                } else {
                    "已下载 ${UpdateRules.formatBytes(state.downloadedBytes)}"
                }
                DriftText("正在下载 ${state.release.apkName}", size = 14, color = Ink, weight = FontWeight.Medium)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Night)
                        .border(1.dp, Stroke, RoundedCornerShape(999.dp)),
                ) {
                    if (progress > 0f) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(progress)
                                .background(Lime),
                        )
                    }
                }
                DriftText(sizeText, size = 12, mono = true, color = Info)
                OrbitAction(
                    label = "取消下载",
                    onClick = onCancelDownload,
                    modifier = Modifier.fillMaxWidth(),
                    description = "取消下载安装包",
                )
            }

            is UpdateUiState.ReadyToInstall -> {
                val release = state.release
                OperationNotice(
                    message = if (state.sha256Verified) {
                        "安装包下载完成，SHA-256 校验通过。"
                    } else {
                        "安装包已下载。此发布未附带官方 SHA-256，请核对下方摘要或改去发布页确认。"
                    },
                    isError = !state.sha256Verified,
                )
                DriftText(
                    "文件：${release.apkName}\nSHA-256：${state.actualSha256}",
                    size = 11,
                    mono = true,
                    color = Fog,
                )
                if (!canInstallPackages) {
                    DriftText(
                        "系统尚未允许 DRIFT 安装更新包。请先前往系统设置开启「允许安装未知应用」，再返回点安装。",
                        size = 12,
                        color = Coral,
                    )
                    OrbitAction(
                        label = "前往允许安装权限",
                        onClick = onOpenInstallPermission,
                        modifier = Modifier.fillMaxWidth(),
                        selected = true,
                        description = "前往系统设置开启安装未知应用权限",
                    )
                } else {
                    OrbitAction(
                        label = "安装更新（v${release.versionName}）",
                        onClick = { onInstall(state.apkFile) },
                        modifier = Modifier.fillMaxWidth(),
                        selected = true,
                        description = "调用系统安装器安装更新",
                    )
                }
                OrbitAction(
                    label = "在浏览器打开发布页",
                    onClick = { onOpenBrowser(release.htmlUrl) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            is UpdateUiState.Failed -> {
                OperationNotice(message = state.message, isError = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OrbitAction(
                        label = "重试",
                        onClick = onCheck,
                        modifier = Modifier.weight(1f),
                        selected = true,
                    )
                    OrbitAction(
                        label = "打开发布页",
                        onClick = { onOpenBrowser(state.fallbackUrl) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ReleaseSummaryCard(release: UpdateRelease) {
    val palette = LocalDriftPalette.current
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.surfaceElevated)
            .border(1.dp, Stroke, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val badge = if (release.isPrerelease) "发现新测试版：v${release.versionName}" else "发现新版本：v${release.versionName}"
        DriftText(badge, size = 16, color = Lime, weight = FontWeight.Medium)
        if (release.title.isNotBlank() && !release.title.equals(release.tagName, ignoreCase = true)) {
            DriftText(release.title, size = 13, color = Ink)
        }
        val notesText = release.notes.ifBlank { "此版本未填写更新说明。" }
        DriftText(notesText, size = 13, color = Fog)
        val checksumHint = if (release.expectedSha256 != null) {
            "✓ 已提供官方 SHA-256 校验值"
        } else {
            "未提供官方 SHA-256 校验值，下载后将展示文件摘要"
        }
        DriftText(
            "${release.apkName} · ${UpdateRules.formatBytes(release.apkSizeBytes)}\n$checksumHint",
            size = 11,
            mono = true,
            color = if (release.expectedSha256 != null) Info else Fog,
        )
    }
}
