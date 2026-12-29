package com.drift.todo.ui.app

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.drift.todo.domain.Category
import com.drift.todo.domain.LocationBinding
import com.drift.todo.domain.LocationRules
import com.drift.todo.domain.LocationSnapshot
import com.drift.todo.domain.TaskItem
import com.drift.todo.domain.UncategorizedTerritory
import com.drift.todo.presentation.LocationPickEvent
import com.drift.todo.ui.theme.LocalDriftPalette
import java.util.UUID

private val CategoryColorNames = listOf("冰蓝", "赤霞", "海青", "青瓷", "藤紫", "云蓝")

@Composable
internal fun CategoryStudio(
    categories: List<Category>,
    tasks: List<TaskItem>,
    busy: Boolean,
    message: String? = null,
    isError: Boolean = false,
    selectionEnabled: Boolean = true,
    currentLocation: LocationSnapshot? = null,
    uncategorizedLocation: LocationBinding? = null,
    locating: Boolean = false,
    pendingLocationPick: LocationPickEvent? = null,
    resetSignal: Long = 0L,
    onRequestLocation: (targetCategoryId: String?) -> Unit = {},
    onConsumeLocationPick: (Long) -> Unit = {},
    onSelect: (String?, Boolean) -> Unit,
    onSave: (Category, () -> Unit) -> Unit,
    onSaveUncategorizedLocation: (LocationBinding?, () -> Unit) -> Unit = { _, _ -> },
    onDelete: (String, () -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val palette = LocalDriftPalette.current
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var color by rememberSaveable { mutableLongStateOf(CategoryPalette.first()) }
    var symbol by rememberSaveable { mutableStateOf("◈") }
    var latitude by rememberSaveable { mutableStateOf<Double?>(null) }
    var longitude by rememberSaveable { mutableStateOf<Double?>(null) }
    var locationLabel by rememberSaveable { mutableStateOf("") }
    var showManualCoords by rememberSaveable { mutableStateOf(false) }
    var latInput by rememberSaveable { mutableStateOf("") }
    var lonInput by rememberSaveable { mutableStateOf("") }
    var locationHint by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDeleteId by rememberSaveable { mutableStateOf<String?>(null) }

    val editingUncategorized = editingId == UncategorizedTerritory.KEY
    val editing = if (editingUncategorized) null else categories.firstOrNull { it.id == editingId }
    val deleted = categories.firstOrNull { it.id == confirmDeleteId }
    val syncManualCoordinates: (String, String) -> Unit = { rawLat, rawLon ->
        latInput = rawLat
        lonInput = rawLon
        if (rawLat.isBlank() && rawLon.isBlank()) {
            latitude = null
            longitude = null
            locationHint = null
        } else {
            val parsedLat = rawLat.trim().toDoubleOrNull()
            val parsedLon = rawLon.trim().toDoubleOrNull()
            if (parsedLat != null && parsedLon != null && LocationRules.isValidCoordinates(parsedLat, parsedLon)) {
                latitude = parsedLat
                longitude = parsedLon
                locationHint = null
            } else {
                latitude = null
                longitude = null
            }
        }
    }
    val reset = {
        editingId = null
        name = ""
        color = CategoryPalette[categories.size % CategoryPalette.size]
        symbol = "◈"
        latitude = null
        longitude = null
        locationLabel = ""
        showManualCoords = false
        latInput = ""
        lonInput = ""
        locationHint = null
    }

    var handledResetSignal by rememberSaveable { mutableLongStateOf(resetSignal) }
    LaunchedEffect(resetSignal) {
        if (resetSignal != handledResetSignal) {
            handledResetSignal = resetSignal
            confirmDeleteId = null
            reset()
        }
    }

    // Apply async location results only if the user is still editing the same target category.
    LaunchedEffect(pendingLocationPick?.requestId) {
        val event = pendingLocationPick ?: return@LaunchedEffect
        if (event.targetCategoryId == editingId) {
            latitude = event.snapshot.latitude
            longitude = event.snapshot.longitude
            latInput = event.snapshot.latitude.toString()
            lonInput = event.snapshot.longitude.toString()
            if (locationLabel.isBlank() && !event.snapshot.placeName.isNullOrBlank()) {
                locationLabel = event.snapshot.placeName
            }
            locationHint = null
        }
        onConsumeLocationPick(event.requestId)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            onRequestLocation(editingId)
        } else {
            locationHint = "未授予位置权限，无法读取当前位置。"
        }
    }

    val hasLocationPermission = {
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    Chamber("TERRITORY STUDIO / 领域工作室", { if (!busy) onDismiss() }) {
        OperationNotice(message, isError)
        DriftText("生活不止一种轨道。", size = 25)
        if (selectionEnabled) {
            OrbitAction("全部领域", { onSelect(null, false) }, Modifier.fillMaxWidth(), enabled = !busy)
        } else {
            DriftText("建立或修改领域后关闭此舱，在任务中选择所属领域。", size = 13, color = Fog)
        }
        categories.forEach { category ->
            val categoryTaskCount = tasks.count { it.categoryId == category.id }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (selectionEnabled) {
                        OrbitAction(
                            "${category.symbol} ${category.name} · $categoryTaskCount",
                            { onSelect(category.id, false) },
                            Modifier.weight(1f),
                            enabled = !busy,
                            description = "查看${category.name}分类任务，共 $categoryTaskCount 件",
                        )
                    } else {
                        DriftText(
                            "${category.symbol} ${category.name}",
                            Modifier.weight(1f),
                            color = palette.guardCategoryTextColor(category.color),
                        )
                    }
                    OrbitAction(
                        "编辑",
                        {
                            editingId = category.id
                            name = category.name
                            color = category.color
                            symbol = category.symbol
                            latitude = category.latitude
                            longitude = category.longitude
                            locationLabel = category.locationLabel.orEmpty()
                            showManualCoords = false
                            latInput = category.latitude?.toString().orEmpty()
                            lonInput = category.longitude?.toString().orEmpty()
                            locationHint = null
                        },
                        enabled = !busy,
                        description = "编辑${category.name}分类",
                    )
                }
                if (category.hasLocation) {
                    val catLat = category.latitude!!
                    val catLon = category.longitude!!
                    val labelPart = category.locationLabel ?: LocationRules.formatCoordinates(catLat, catLon)
                    val distancePart = currentLocation?.let { loc ->
                        val meters = LocationRules.distanceMeters(loc.latitude, loc.longitude, catLat, catLon)
                        val suffix = if (meters <= LocationRules.CATEGORY_LOCATION_RADIUS_METERS) " (2km内)" else ""
                        " · 距此 ${LocationRules.formatDistance(meters)}$suffix"
                    }.orEmpty()
                    DriftText("📍 $labelPart$distancePart", size = 11, color = Lime)
                }
            }
        }
        val uncategorizedTaskCount = tasks.count { it.categoryId == null }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (selectionEnabled) {
                    OrbitAction(
                        "${UncategorizedTerritory.SYMBOL} ${UncategorizedTerritory.NAME} · $uncategorizedTaskCount",
                        { onSelect(null, true) },
                        Modifier.weight(1f),
                        enabled = !busy,
                        description = "查看${UncategorizedTerritory.NAME}（未分类）任务，共 $uncategorizedTaskCount 件",
                    )
                } else {
                    DriftText(
                        "${UncategorizedTerritory.SYMBOL} ${UncategorizedTerritory.NAME}（未分类）",
                        Modifier.weight(1f),
                        color = palette.info,
                    )
                }
                OrbitAction(
                    "编辑",
                    {
                        editingId = UncategorizedTerritory.KEY
                        name = UncategorizedTerritory.NAME
                        latitude = uncategorizedLocation?.latitude
                        longitude = uncategorizedLocation?.longitude
                        locationLabel = uncategorizedLocation?.locationLabel.orEmpty()
                        showManualCoords = false
                        latInput = uncategorizedLocation?.latitude?.toString().orEmpty()
                        lonInput = uncategorizedLocation?.longitude?.toString().orEmpty()
                        locationHint = null
                    },
                    enabled = !busy,
                    description = "编辑${UncategorizedTerritory.NAME}定位",
                )
            }
            if (uncategorizedLocation != null) {
                val catLat = uncategorizedLocation.latitude
                val catLon = uncategorizedLocation.longitude
                val labelPart = uncategorizedLocation.locationLabel ?: LocationRules.formatCoordinates(catLat, catLon)
                val distancePart = currentLocation?.let { loc ->
                    val meters = LocationRules.distanceMeters(loc.latitude, loc.longitude, catLat, catLon)
                    val suffix = if (meters <= LocationRules.CATEGORY_LOCATION_RADIUS_METERS) " (2km内)" else ""
                    " · 距此 ${LocationRules.formatDistance(meters)}$suffix"
                }.orEmpty()
                DriftText("📍 $labelPart$distancePart", size = 11, color = Lime)
            }
        }
        DriftText(
            text = when {
                editingUncategorized -> "编辑「${UncategorizedTerritory.NAME}」定位"
                editing != null -> "重塑「${editing.name}」"
                else -> "＋ 建立新领域"
            },
            size = 19,
            color = Lime,
        )
        if (editingUncategorized) {
            DriftText("「${UncategorizedTerritory.NAME}」用于存放未分类任务，仅支持绑定或清除定位。", size = 12, color = Fog)
        } else {
            SignalInput(name, { if (it.length <= 24) name = it }, "领域名称，例如：健身", enabled = !busy)
            DriftText("选择领域色彩", size = 12, color = Fog)
            CategoryPalette.chunked(3).forEach { colors ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    colors.forEach { argb ->
                        val colorName = CategoryColorNames[CategoryPalette.indexOf(argb)]
                        val isSelected = argb == color
                        OrbitAction(
                            label = if (isSelected) "● $colorName ✓" else "● $colorName",
                            onClick = { color = argb },
                            modifier = Modifier.weight(1f),
                            selected = isSelected,
                            enabled = !busy,
                            description = if (isSelected) "已选领域色彩：$colorName" else "选择领域色彩：$colorName",
                            containerColor = Color(argb.toInt()).copy(alpha = if (palette.isDark) 0.18f else 0.24f),
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("◈", "○", "△", "◇").forEach { mark ->
                    OrbitAction(mark, { symbol = mark }, Modifier.weight(1f), selected = mark == symbol, enabled = !busy, description = "选择领域符号$mark")
                }
            }
        }

        DriftText("领域定位（2km 内打开应用自动进入）", size = 12, color = Fog)
        currentLocation?.let { loc ->
            val currentDisplay = loc.placeName ?: LocationRules.formatCoordinates(loc.latitude, loc.longitude)
            DriftText("当前定位：$currentDisplay", size = 12, color = Fog)
        }
        DriftText(
            text = if (latitude != null && longitude != null) {
                val labelPrefix = locationLabel.trim().takeIf { it.isNotEmpty() }?.let { "$it · " }.orEmpty()
                "📍 已绑定：$labelPrefix${LocationRules.formatCoordinates(latitude!!, longitude!!)}"
            } else {
                "未绑定位置"
            },
            size = 12,
            color = if (latitude != null && longitude != null) Lime else Fog,
        )
        locationHint?.let {
            DriftText(
                it,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                size = 12,
                color = Coral,
            )
        }
        OrbitAction(
            label = if (locating) "定位中…" else "📍 使用当前位置",
            onClick = {
                locationHint = null
                if (hasLocationPermission()) {
                    onRequestLocation(editingId)
                } else {
                    permissionLauncher.launch(
                        arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION),
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy && !locating,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OrbitAction(
                label = if (showManualCoords) "收起坐标" else "手动坐标",
                onClick = { showManualCoords = !showManualCoords },
                modifier = Modifier.weight(1f),
                enabled = !busy,
            )
            if (latitude != null || longitude != null || locationLabel.isNotBlank()) {
                OrbitAction(
                    label = "清除",
                    onClick = {
                        latitude = null
                        longitude = null
                        locationLabel = ""
                        latInput = ""
                        lonInput = ""
                        locationHint = null
                    },
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                    description = "清除领域定位",
                )
            }
        }
        if (showManualCoords) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SignalInput(
                    value = latInput,
                    onValueChange = { input -> syncManualCoordinates(input, lonInput) },
                    hint = "纬度 -90~90",
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                )
                SignalInput(
                    value = lonInput,
                    onValueChange = { input -> syncManualCoordinates(latInput, input) },
                    hint = "经度 -180~180",
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                )
            }
        }
        if ((latitude != null && longitude != null) || latInput.isNotBlank() || lonInput.isNotBlank()) {
            SignalInput(
                value = locationLabel,
                onValueChange = { if (it.length <= 48) locationLabel = it },
                hint = "位置名称（可选，如：公司 / 家）",
                enabled = !busy,
            )
        }

        OrbitAction(
            when {
                busy -> "正在保存…"
                editingUncategorized -> "保存定位"
                editing != null -> "保存领域"
                else -> "生成新领域 ↗"
            },
            {
                var finalLat = latitude
                var finalLon = longitude
                if (latInput.isNotBlank() || lonInput.isNotBlank()) {
                    val parsedLat = latInput.trim().toDoubleOrNull()
                    val parsedLon = lonInput.trim().toDoubleOrNull()
                    if (parsedLat == null || parsedLon == null || !LocationRules.isValidCoordinates(parsedLat, parsedLon)) {
                        showManualCoords = true
                        locationHint = "请输入有效坐标（纬度 -90~90，经度 -180~180）"
                        return@OrbitAction
                    }
                    finalLat = parsedLat
                    finalLon = parsedLon
                }
                if (editingUncategorized) {
                    val binding = if (finalLat != null && finalLon != null) {
                        LocationBinding(
                            latitude = finalLat,
                            longitude = finalLon,
                            locationLabel = locationLabel.trim().ifEmpty { null },
                        )
                    } else {
                        null
                    }
                    onSaveUncategorizedLocation(binding, reset)
                    return@OrbitAction
                }
                val category = Category(
                    id = editing?.id ?: UUID.randomUUID().toString(),
                    name = name,
                    color = color,
                    symbol = symbol,
                    sortOrder = editing?.sortOrder ?: ((categories.maxOfOrNull { it.sortOrder } ?: -1) + 1),
                    latitude = finalLat,
                    longitude = finalLon,
                    locationLabel = if (finalLat != null && finalLon != null) locationLabel.trim().ifEmpty { null } else null,
                )
                onSave(category, reset)
            },
            Modifier.fillMaxWidth(),
            selected = true,
            enabled = if (editingUncategorized) !busy else name.isNotBlank() && !busy,
        )
        if (editingUncategorized) {
            OrbitAction("新建领域", reset, Modifier.fillMaxWidth(), enabled = !busy)
        } else if (editing != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OrbitAction("新建另一个", reset, Modifier.weight(1f), enabled = !busy)
                OrbitAction("删除这个领域", { confirmDeleteId = editing.id }, Modifier.weight(1f), enabled = !busy)
            }
        }
        DriftText("分类可自定义。删除领域时，任务会保留并归入未分类。", size = 12, color = Fog)
    }
    if (deleted != null) {
        ConfirmChamber(
            title = "删除「${deleted.name}」？",
            body = "这个领域中的 ${tasks.count { it.categoryId == deleted.id }} 个任务将移入「未分类」。任务内容不会被删除。",
            confirm = "仅删除领域",
            busy = busy,
            onDismiss = { confirmDeleteId = null },
            onConfirm = { onDelete(deleted.id) { confirmDeleteId = null; reset() } },
            message = message,
            isError = isError,
        )
    }
}
