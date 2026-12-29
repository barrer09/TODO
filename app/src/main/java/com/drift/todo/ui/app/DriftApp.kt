package com.drift.todo.ui.app

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drift.todo.data.BackupFormatException
import com.drift.todo.data.DriftBackupCodec
import com.drift.todo.domain.LocationRules
import com.drift.todo.domain.FogRules
import com.drift.todo.domain.TaskStatus
import com.drift.todo.presentation.DriftViewModel
import com.drift.todo.ui.field.DriftNebulaField
import com.drift.todo.ui.field.UncategorizedOrbKey
import com.drift.todo.ui.semantics.DriftPreferences
import com.drift.todo.update.GitHubAppUpdater
import com.drift.todo.update.UpdateCheckResult
import com.drift.todo.update.UpdateDownloadResult
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun DriftApp(viewModel: DriftViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var newDue by rememberSaveable { mutableStateOf<Long?>(null) }
    var newCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var activeOrbKey by rememberSaveable { mutableStateOf<String?>(null) }
    var showCategories by rememberSaveable { mutableStateOf(false) }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var showStructure by rememberSaveable { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var showTrash by rememberSaveable { mutableStateOf(false) }
    var showBackup by rememberSaveable { mutableStateOf(false) }
    var showUpdate by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val preferences = remember(context) { DriftPreferences(context) }
    var reduceMotion by rememberSaveable { mutableStateOf(preferences.reduceMotion) }

    // Manual-only online update state; no network request is made until the user taps check.
    val updater = remember(context) { GitHubAppUpdater(context) }
    val currentAppVersion = remember(updater) { updater.currentVersion() }
    val updateScope = rememberCoroutineScope()
    var updateState by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) }
    var updateDownloadJob by remember { mutableStateOf<Job?>(null) }
    var canInstallPackages by remember { mutableStateOf(updater.canRequestPackageInstalls()) }

    // Backup state belongs to this screen, not to the saved library. The file pickers return
    // through ActivityResult; the write happens here, after the user chose the destination.
    val backupScope = rememberCoroutineScope()
    var backupBusy by remember { mutableStateOf(false) }
    var backupStatus by remember { mutableStateOf<String?>(null) }
    var backupFailed by remember { mutableStateOf(false) }
    var exportIncludesLocations by remember { mutableStateOf(false) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            val includeLocations = exportIncludesLocations
            backupScope.launch {
                backupBusy = true
                backupFailed = false
                backupStatus = "正在导出…"
                try {
                    val backup = viewModel.exportBackup(includeLocations)
                    writeBackupDocument(context.contentResolver, uri, DriftBackupCodec.encode(backup))
                    backupStatus = "已导出 ${backup.tasks.size} 件任务、${backup.categories.size} 个分类。"
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    backupFailed = true
                    backupStatus = "导出失败：${error.message ?: "无法写入这个文件。"}"
                } finally {
                    backupBusy = false
                }
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            backupScope.launch {
                backupBusy = true
                backupFailed = false
                backupStatus = "正在读取文件…"
                try {
                    val text = readBackupDocument(context.contentResolver, uri)
                    val backup = DriftBackupCodec.decode(text)
                    backupStatus = viewModel.importBackup(backup).summary()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: BackupFormatException) {
                    backupFailed = true
                    backupStatus = "无法导入：${error.message}"
                } catch (_: Exception) {
                    backupFailed = true
                    backupStatus = "导入失败，数据未更改。"
                } finally {
                    backupBusy = false
                }
            }
        }
    }

    val activeCategory = state.categories.firstOrNull { it.id == activeOrbKey }
    val selected = state.allTasks.firstOrNull { it.id == selectedId }
    val modalOpen = creating || selected != null || showCategories || showStructure || showHelp || showTrash || showBackup || showUpdate
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.startLocationUpdates()
                Lifecycle.Event.ON_RESUME -> canInstallPackages = updater.canRequestPackageInstalls()
                Lifecycle.Event.ON_STOP -> viewModel.stopLocationUpdates()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.stopLocationUpdates()
        }
    }

    LaunchedEffect(state.loading, state.launchCategoryId) {
        val targetId = state.launchCategoryId
        if (!state.loading && targetId != null) {
            if (activeOrbKey == null && !modalOpen && !showSearch && state.query.text.isEmpty()) {
                activeOrbKey = targetId
            }
            viewModel.markLaunchNavigationHandled()
        }
    }

    LaunchedEffect(activeOrbKey, activeCategory, state.loading) {
        if (activeOrbKey != null && activeOrbKey != UncategorizedOrbKey && activeCategory == null && !state.loading) {
            activeOrbKey = null
        }
    }

    BackHandler(enabled = activeOrbKey != null) {
        activeOrbKey = null
    }
    BackHandler(enabled = activeOrbKey == null && (showSearch || state.query.text.isNotEmpty())) {
        viewModel.search("")
        showSearch = false
    }
    val closeEditor = { viewModel.clearError(); creating = false; selectedId = null; newDue = null; newCategory = null }

    val levelCount = when {
        activeOrbKey == UncategorizedOrbKey -> state.tasks.count { it.categoryId == null }
        activeOrbKey != null -> state.tasks.count { it.categoryId == activeOrbKey }
        else -> state.tasks.size
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF050914)).systemBarsPadding()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (activeOrbKey != null) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0xFF10192D))
                                .border(1.dp, Color(0xFF34497A), RoundedCornerShape(999.dp))
                                .clickable(role = Role.Button) { activeOrbKey = null }
                                .semantics { contentDescription = "返回分类星环" }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            DriftText("‹ 分类", size = 12, color = Lime, weight = FontWeight.Medium, maxLines = 1, softWrap = false)
                        }
                    }
                    DriftText(
                        text = when {
                            activeOrbKey == UncategorizedOrbKey -> "◇ 随手记"
                            activeCategory != null -> "${activeCategory.symbol} ${activeCategory.name}"
                            else -> "D R I F T"
                        },
                        size = if (activeOrbKey == null) 24 else 18,
                        weight = if (activeOrbKey == null) FontWeight.Light else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    DriftText("$levelCount 件事", size = 12, color = Lime, weight = FontWeight.Medium, maxLines = 1, softWrap = false)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(0.dp), verticalAlignment = Alignment.CenterVertically) {
                    HeaderIconButton("⌕", selected = showSearch, description = "搜索任务") {
                        viewModel.markLaunchNavigationHandled()
                        showSearch = !showSearch
                    }
                    HeaderIconButton("≡", selected = false, description = "打开可线性浏览的任务视图") {
                        viewModel.markLaunchNavigationHandled()
                        showStructure = true
                    }
                    HeaderIconButton("?", selected = false, description = "使用指引") {
                        viewModel.markLaunchNavigationHandled()
                        showHelp = true
                    }
                }
            }
            DriftText(
                text = when {
                    state.query.text.isNotBlank() && activeOrbKey == null -> "全局搜索「${state.query.text}」"
                    activeOrbKey != null -> "点圆环直接完成 · 拖入中心圈设为优先"
                    state.nearestMatch != null -> "📍 附近：${state.nearestMatch!!.category.name}（${LocationRules.formatDistance(state.nearestMatch!!.distanceMeters)}）· 点击气泡进入"
                    state.currentLocation?.placeName != null -> "📍 当前：${state.currentLocation!!.placeName} · 点开分类气泡查看待办"
                    else -> "点开一个飘浮的分类气泡，查看里面的待办"
                },
                size = 12,
                color = Fog,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )

            if (showSearch || state.query.text.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SignalInput(state.query.text, viewModel::search, "搜索标题或备注", Modifier.weight(1f))
                    OrbitAction("×", { viewModel.search(""); showSearch = false }, description = "清空并关闭搜索")
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFF0C1429))
                        .border(1.dp, Color(0xFF2C3F6B), RoundedCornerShape(999.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    listOf(
                        TaskStatus.OPEN to "待办",
                        TaskStatus.DONE to "已完成",
                        TaskStatus.ALL to "全部",
                    ).forEach { (status, label) ->
                        val active = state.query.status == status
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (active) Lime else Color.Transparent)
                                .clickable(role = Role.Button) { viewModel.status(status) }
                                .semantics {
                                    contentDescription = if (active) "切换任务状态：当前$label" else "切换到$label"
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            DriftText(label, size = 12, color = if (active) Color(0xFF050914) else Fog, weight = if (active) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
                DriftText(
                    text = when {
                        state.query.text.isNotBlank() && activeOrbKey == null -> "全局搜索"
                        activeOrbKey != null -> "分类内事项"
                        else -> "分类星环"
                    },
                    size = 12,
                    color = Fog,
                )
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (state.loading) {
                DriftText("正在唤醒星场…", Modifier.align(Alignment.Center), color = Lime)
            } else {
                DriftNebulaField(
                    tasks = state.tasks,
                    categories = state.categories,
                    selectedCategoryKey = activeOrbKey,
                    searchQuery = state.query.text,
                    onSelectCategory = {
                        viewModel.markLaunchNavigationHandled()
                        activeOrbKey = it
                    },
                    onTaskClick = { selectedId = it },
                    onToggleComplete = { id, completed -> viewModel.complete(id, completed) },
                    onSetPriority = viewModel::setPriority,
                    onSetFog = viewModel::setFog,
                    modifier = Modifier.fillMaxSize(),
                    animateMotion = !modalOpen && !reduceMotion,
                )
            }
        }

        Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.message?.let { message ->
                Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DriftText(message, Modifier.weight(1f), size = 13, color = if (state.error) Coral else Ink)
                    if (state.canUndo) OrbitAction("撤销", viewModel::undoDelete, enabled = !state.busy)
                    OrbitAction("×", viewModel::dismissMessage, description = "关闭消息")
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (state.trash.isNotEmpty()) {
                    OrbitAction(
                        label = "回收站 ${state.trash.size}",
                        onClick = { showTrash = true },
                        enabled = !state.loading && !state.busy,
                        description = "打开回收站，${state.trash.size} 件已删除任务",
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    DriftText(
                        text = if (activeOrbKey == null) "气泡会轻轻飘动 · 点击进入" else "${state.allTasks.count { it.isCompleted }} 件已完成",
                        size = 12,
                        color = Fog,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (activeOrbKey == null) {
                        OrbitAction("＋ 分类", {
                            viewModel.markLaunchNavigationHandled()
                            showCategories = true
                        }, enabled = !state.loading && !state.busy, description = "管理分类")
                    }
                    OrbitAction(
                        label = "＋ 记一件事",
                        onClick = {
                            viewModel.markLaunchNavigationHandled()
                            newDue = null
                            newCategory = activeCategory?.id
                            creating = true
                        },
                        selected = true,
                        enabled = !state.loading && !state.busy,
                        description = "新建任务",
                    )
                }
            }
        }
    }

    if (creating || selected != null) {
        TaskEditor(
            initial = selected,
            initialDue = newDue,
            initialCategory = newCategory,
            categories = state.categories,
            busy = state.busy,
            message = if (showCategories) null else state.message,
            isError = if (showCategories) false else state.error,
            onSave = { viewModel.saveTask(it, closeEditor) },
            onComplete = { task -> viewModel.saveTask(task.copy(completedAt = if (task.isCompleted) null else System.currentTimeMillis()), closeEditor) },
            onDelete = { task -> viewModel.deleteTask(task, closeEditor) },
            onManageCategories = { showCategories = true },
            onDismiss = closeEditor,
        )
    }
    if (showCategories) {
        CategoryStudio(
            categories = state.categories,
            tasks = state.allTasks,
            busy = state.busy,
            message = state.message,
            isError = state.error,
            selectionEnabled = !creating && selected == null,
            currentLocation = state.currentLocation,
            locating = state.locating,
            onRequestLocation = viewModel::fetchCurrentLocation,
            onSelect = { id, unclassified ->
                viewModel.markLaunchNavigationHandled()
                activeOrbKey = if (unclassified) UncategorizedOrbKey else id
                showCategories = false
            },
            onSave = viewModel::saveCategory,
            onDelete = viewModel::deleteCategory,
            onDismiss = { viewModel.clearError(); showCategories = false },
        )
    }
    if (showStructure) {
        DriftStructurePage(
            tasks = state.tasks,
            categories = state.categories,
            busy = state.busy,
            onTaskClick = { showStructure = false; selectedId = it },
            onToggleComplete = { id, completed -> viewModel.complete(id, completed) },
            onSetPriority = viewModel::setPriority,
            onSetFog = viewModel::setFog,
            onDismiss = { showStructure = false },
        )
    }
    if (showTrash) {
        DriftTrashPage(
            entries = state.trash,
            categories = state.categories,
            busy = state.busy,
            onRestore = viewModel::restoreFromTrash,
            onDismiss = { showTrash = false },
        )
    }
    if (showHelp) {
        Chamber("FLIGHT MANUAL / 使用指引", { showHelp = false }) {
            DriftText("把事放轻一点。", size = 28, weight = FontWeight.Light)
            DriftText("○ 首页是飘浮的分类气泡：点开一个分类，就能看到里面的待办。\n\n◈ 点击任务左侧的发光圆环即可直接完成；点击任务名称可编辑备注、分类或可选时间。\n\n✦ 把任务拖进中心「优先焦点」圈可设为高优先，拖出则恢复普通。\n\n⌕ 顶部搜索可直接跨全部分类查找事项；「≡」可随时切换列表视图。\n\n△ 分类可自由新增、改名、换色和删除，删除分类不会删除任务。\n\n⟲ 删除的任务先进入回收站，保留 30 天，可随时找回。\n\n◌ 还没想好什么时候做的事可以放进雾里：不排在前面、不催、不占高亮。没有时间落点又 ${FogRules.QUIET_DAYS} 天没动过的待办会自动沉进雾里，随时可以从雾里转正。", color = Fog)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF0C1429))
                    .toggleable(
                        value = reduceMotion,
                        role = Role.Switch,
                        onValueChange = { reduceMotion = it; preferences.reduceMotion = it },
                    )
                    .semantics {
                        contentDescription = "减少动效"
                        stateDescription = if (reduceMotion) "已开启" else "未开启"
                    }
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f).clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    DriftText("减少动效", size = 15, color = Ink, weight = FontWeight.Medium)
                    DriftText("暂停星尘飘移与气泡浮动；系统开启省电模式、关闭动画或退到后台时也会自动静止。", size = 12, color = Fog)
                }
                Box(
                    Modifier
                        .size(width = 46.dp, height = 26.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (reduceMotion) Lime else Color(0xFF1A2742))
                        .padding(3.dp)
                        .clearAndSetSemantics { },
                    contentAlignment = if (reduceMotion) Alignment.CenterEnd else Alignment.CenterStart,
                ) {
                    Box(Modifier.size(20.dp).clip(CircleShape).background(if (reduceMotion) Color(0xFF050914) else Fog))
                }
            }
            OrbitAction(
                label = "备份与迁移…",
                onClick = { showHelp = false; showBackup = true },
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.busy,
                description = "打开备份与迁移",
            )
            OrbitAction(
                label = "检查更新…",
                onClick = {
                    showHelp = false
                    canInstallPackages = updater.canRequestPackageInstalls()
                    showUpdate = true
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.busy,
                description = "打开在线更新",
            )
            DriftText(
                "任务、分类与定位默认只在这台设备上\n不参与云备份或设备迁移 · 无账号\n联网仅用于系统地名解析与你手动检查更新\n备份与迁移只由你发起，导出的是明文 JSON",
                size = 12,
                mono = true,
                color = Lime,
            )
        }
    }
    if (showUpdate) {
        val startCheck: () -> Unit = {
            if (updateState !is UpdateUiState.Checking && updateState !is UpdateUiState.Downloading) {
                updateScope.launch {
                    updateState = UpdateUiState.Checking
                    updateState = when (val result = updater.checkForUpdate()) {
                        is UpdateCheckResult.UpToDate -> UpdateUiState.UpToDate(result.currentVersion)
                        is UpdateCheckResult.Available -> UpdateUiState.Available(result.release)
                        is UpdateCheckResult.Failed -> UpdateUiState.Failed(result.message, result.fallbackUrl)
                    }
                }
            }
        }
        UpdateChamber(
            currentVersionLabel = "v${currentAppVersion.versionName} (vc${currentAppVersion.versionCode})",
            state = updateState,
            canInstallPackages = canInstallPackages,
            onCheck = startCheck,
            onDownload = { release ->
                updateDownloadJob?.cancel()
                updateDownloadJob = updateScope.launch {
                    updateState = UpdateUiState.Downloading(release, 0L, release.apkSizeBytes)
                    val result = updater.downloadUpdate(release) { downloaded, total ->
                        updateState = UpdateUiState.Downloading(release, downloaded, total)
                    }
                    canInstallPackages = updater.canRequestPackageInstalls()
                    updateState = when (result) {
                        is UpdateDownloadResult.Ready -> UpdateUiState.ReadyToInstall(
                            release = result.release,
                            apkFile = result.apkFile,
                            actualSha256 = result.actualSha256,
                            sha256Verified = result.sha256Verified,
                        )
                        is UpdateDownloadResult.Failed -> UpdateUiState.Failed(result.message, result.fallbackUrl)
                    }
                }
            },
            onCancelDownload = {
                updateDownloadJob?.cancel()
                updateDownloadJob = null
                val current = updateState
                updateState = if (current is UpdateUiState.Downloading) {
                    UpdateUiState.Available(current.release)
                } else {
                    UpdateUiState.Idle
                }
            },
            onInstall = { apkFile ->
                canInstallPackages = updater.canRequestPackageInstalls()
                if (canInstallPackages) {
                    runCatching { context.startActivity(updater.buildInstallIntent(apkFile)) }
                        .onFailure {
                            updateState = UpdateUiState.Failed("无法调起系统安装器，请改用浏览器下载安装。")
                        }
                }
            },
            onOpenInstallPermission = {
                runCatching { context.startActivity(updater.buildUnknownSourcesSettingsIntent()) }
                    .onFailure {
                        updateState = UpdateUiState.Failed("无法打开系统安装权限设置，请在系统设置中手动开启。")
                    }
            },
            onOpenBrowser = { url ->
                runCatching { context.startActivity(updater.buildBrowserIntent(url)) }
                    .onFailure {
                        updateState = UpdateUiState.Failed("设备上未找到可用的浏览器应用。")
                    }
            },
            onDismiss = {
                updateDownloadJob?.cancel()
                updateDownloadJob = null
                showUpdate = false
                if (updateState is UpdateUiState.Downloading) {
                    updateState = UpdateUiState.Idle
                }
            },
        )
    }
    if (showBackup) {
        BackupChamber(
            taskCount = state.allTasks.size,
            categoryCount = state.categories.size,
            busy = backupBusy || state.busy,
            status = backupStatus,
            statusIsError = backupFailed,
            onExport = { includeLocations ->
                exportIncludesLocations = includeLocations
                val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))
                exportLauncher.launch("drift-backup-$stamp.json")
            },
            onImport = { importLauncher.launch(arrayOf("*/*")) },
            onDismiss = {
                if (!backupBusy) {
                    showBackup = false
                    backupStatus = null
                    backupFailed = false
                }
            },
        )
    }
}

@Composable
private fun HeaderIconButton(
    glyph: String,
    selected: Boolean,
    description: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (selected) Lime else Color(0xFF10192D))
                .border(1.dp, if (selected) Lime else Color(0xFF34497A), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            DriftText(glyph, size = 15, color = if (selected) Color(0xFF050914) else Ink, weight = FontWeight.Medium)
        }
    }
}
