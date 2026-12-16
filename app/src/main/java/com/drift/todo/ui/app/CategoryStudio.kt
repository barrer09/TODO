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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.drift.todo.domain.Category
import com.drift.todo.domain.LocationRules
import com.drift.todo.domain.LocationSnapshot
import com.drift.todo.domain.TaskItem
import java.util.UUID

@Composable
internal fun CategoryStudio(
    categories: List<Category>,
    tasks: List<TaskItem>,
    busy: Boolean,
    message: String? = null,
    isError: Boolean = false,
    selectionEnabled: Boolean = true,
    currentLocation: LocationSnapshot? = null,
    locating: Boolean = false,
    onRequestLocation: ((LocationSnapshot) -> Unit) -> Unit = {},
    onSelect: (String?, Boolean) -> Unit,
    onSave: (Category, () -> Unit) -> Unit,
    onDelete: (String, () -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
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

    val editing = categories.firstOrNull { it.id == editingId }
    val deleted = categories.firstOrNull { it.id == confirmDeleteId }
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

    val applySnapshot: (LocationSnapshot) -> Unit = { snapshot ->
        latitude = snapshot.latitude
        longitude = snapshot.longitude
        latInput = snapshot.latitude.toString()
        lonInput = snapshot.longitude.toString()
        if (locationLabel.isBlank() && !snapshot.placeName.isNullOrBlank()) {
            locationLabel = snapshot.placeName
        }
        locationHint = null
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            onRequestLocation(applySnapshot)
        } else {
            locationHint = "未授予位置权限，无法读取当前位置。"
        }
    }

    val hasLocationPermission = {
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    Chamber("TERRITORY STUDIO / 领域工作室", { if (!busy) onDismiss() }) {
        OperationNotice(message, isError)
        DriftText("生活不止一种轨道。", size = 25)
        if (selectionEnabled) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OrbitAction("全部领域", { onSelect(null, false) }, Modifier.weight(1f), enabled = !busy)
                OrbitAction("○ 未分类", { onSelect(null, true) }, Modifier.weight(1f), enabled = !busy)
            }
        } else {
            DriftText("建立或修改领域后关闭此舱，在任务中选择所属领域。", size = 13, color = Fog)
        }
        categories.forEach { category ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (selectionEnabled) {
                        OrbitAction(
                            "${category.symbol} ${category.name} · ${tasks.count { it.categoryId == category.id }}",
                            { onSelect(category.id, false) },
                            Modifier.weight(1f),
                            enabled = !busy,
                            description = "查看${category.name}分类任务",
                        )
                    } else {
                        DriftText("${category.symbol} ${category.name}", Modifier.weight(1f), color = Color(category.color.toInt()))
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
        DriftText(if (editing != null) "重塑「${editing.name}」" else "＋ 建立新领域", size = 19, color = Lime)
        SignalInput(name, { if (it.length <= 24) name = it }, "领域名称，例如：健身", enabled = !busy)
        DriftText("选择领域色彩", size = 12, color = Fog)
        CategoryPalette.chunked(3).forEach { colors ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                colors.forEach { argb ->
                    OrbitAction(
                        label = if (argb == color) "● 已选" else "● ${listOf("紫", "珊瑚", "薄荷", "青柠", "藤紫", "蓝")[CategoryPalette.indexOf(argb)]}",
                        onClick = { color = argb },
                        modifier = Modifier.weight(1f),
                        selected = color == argb,
                        enabled = !busy,
                        containerColor = Color(argb.toInt()).copy(alpha = .18f),
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("◈", "○", "△", "◇").forEach { mark ->
                OrbitAction(mark, { symbol = mark }, Modifier.weight(1f), selected = mark == symbol, enabled = !busy, description = "选择领域符号$mark")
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
        locationHint?.let { DriftText(it, size = 12, color = Coral) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OrbitAction(
                label = if (locating) "定位中…" else "📍 使用当前位置",
                onClick = {
                    locationHint = null
                    if (hasLocationPermission()) {
                        onRequestLocation(applySnapshot)
                    } else {
                        permissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                            ),
                        )
                    }
                },
                modifier = Modifier.weight(1f),
                enabled = !busy && !locating,
            )
            OrbitAction(
                label = if (showManualCoords) "收起坐标" else "手动坐标",
                onClick = { showManualCoords = !showManualCoords },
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
                    enabled = !busy,
                    description = "清除领域定位",
                )
            }
        }
        if (showManualCoords) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SignalInput(
                    value = latInput,
                    onValueChange = { input ->
                        latInput = input
                        val parsedLat = input.trim().toDoubleOrNull()
                        val parsedLon = lonInput.trim().toDoubleOrNull()
                        if (parsedLat != null && parsedLon != null && LocationRules.isValidCoordinates(parsedLat, parsedLon)) {
                            latitude = parsedLat
                            longitude = parsedLon
                            locationHint = null
                        }
                    },
                    hint = "纬度 -90~90",
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                )
                SignalInput(
                    value = lonInput,
                    onValueChange = { input ->
                        lonInput = input
                        val parsedLat = latInput.trim().toDoubleOrNull()
                        val parsedLon = input.trim().toDoubleOrNull()
                        if (parsedLat != null && parsedLon != null && LocationRules.isValidCoordinates(parsedLat, parsedLon)) {
                            latitude = parsedLat
                            longitude = parsedLon
                            locationHint = null
                        }
                    },
                    hint = "经度 -180~180",
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                )
            }
        }
        if (latitude != null && longitude != null) {
            SignalInput(
                value = locationLabel,
                onValueChange = { if (it.length <= 48) locationLabel = it },
                hint = "位置名称（可选，如：公司 / 家）",
                enabled = !busy,
            )
        }

        OrbitAction(
            if (busy) "正在保存…" else if (editing != null) "保存领域" else "生成新领域 ↗",
            {
                var finalLat = latitude
                var finalLon = longitude
                if (showManualCoords && (latInput.isNotBlank() || lonInput.isNotBlank())) {
                    val parsedLat = latInput.trim().toDoubleOrNull()
                    val parsedLon = lonInput.trim().toDoubleOrNull()
                    if (parsedLat == null || parsedLon == null || !LocationRules.isValidCoordinates(parsedLat, parsedLon)) {
                        locationHint = "请输入有效坐标（纬度 -90~90，经度 -180~180）"
                        return@OrbitAction
                    }
                    finalLat = parsedLat
                    finalLon = parsedLon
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
            enabled = name.isNotBlank() && !busy,
        )
        if (editing != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OrbitAction("新建另一个", reset, Modifier.weight(1f), enabled = !busy)
                OrbitAction("删除这个领域", { confirmDeleteId = editing.id }, Modifier.weight(1f), enabled = !busy)
            }
        }
        DriftText("分类可自定义。删除领域时，任务会保留并归入未分类。", size = 12, color = Fog)
    }
    if (deleted != null) ConfirmChamber(
        "删除「${deleted.name}」？",
        "这个领域中的 ${tasks.count { it.categoryId == deleted.id }} 个任务将移入「未分类」。任务内容不会被删除。",
        "仅删除领域", busy, { confirmDeleteId = null },
        { onDelete(deleted.id) { confirmDeleteId = null; reset() } },
    )
}
