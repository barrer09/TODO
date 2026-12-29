package com.drift.todo.data

import com.drift.todo.domain.Category
import com.drift.todo.domain.LocationBinding
import com.drift.todo.domain.LocationRules
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import com.drift.todo.domain.TaskRules
import com.drift.todo.domain.TimeKind
import com.drift.todo.domain.TimeRules
import com.drift.todo.domain.UncategorizedTerritory

/**
 * A whole-library snapshot: exactly what a Drift export file carries.
 *
 * [exportedAt] is informational only. Importing never rewrites anything to it — "newer wins"
 * always compares the tasks' own `updatedAt`, because that is what the user actually edited.
 */
data class DriftBackup(
    val exportedAt: Long,
    val includeLocations: Boolean,
    val categories: List<Category>,
    val tasks: List<TaskItem>,
    val uncategorizedLocation: LocationBinding? = null,
)

/** What an import changed, and what it left alone. Shown to the user after an import. */
data class ImportReport(
    val categoriesAdded: Int = 0,
    val categoriesUpdated: Int = 0,
    val categoriesLinked: Int = 0,
    val tasksAdded: Int = 0,
    val tasksUpdated: Int = 0,
    val tasksSkipped: Int = 0,
    val skippedTaskTitles: List<String> = emptyList(),
) {
    fun summary(): String = buildString {
        append("导入完成：任务新增 $tasksAdded 件、更新 $tasksUpdated 件、跳过 $tasksSkipped 件；")
        append("分类新增 $categoriesAdded 个、更新 $categoriesUpdated 个、沿用同名 $categoriesLinked 个。")
        if (skippedTaskTitles.isNotEmpty()) {
            append(" 跳过的任务：")
            append(skippedTaskTitles.take(MAX_TITLES_LISTED).joinToString("、"))
            if (skippedTaskTitles.size > MAX_TITLES_LISTED) append(" 等 ${skippedTaskTitles.size} 件")
        }
    }

    private companion object {
        const val MAX_TITLES_LISTED = 6
    }
}

/** The file could not be read as a Drift export. [message] is safe to show to the user. */
class BackupFormatException(message: String) : IllegalArgumentException(message)

/**
 * Reads and writes the Drift export format — a plain, human-readable `.json` file.
 *
 * The format is deliberately dumb: one object with `format`, `schemaVersion`, `exportedAt`,
 * `includeLocations`, optional `uncategorizedLocation` (present only when `includeLocations` is
 * true and a location is bound), `categories` and `tasks`. It is not encrypted and never claims
 * to be; excluding locations means leaving all location fields (including `uncategorizedLocation`)
 * out entirely.
 *
 * Schema compatibility:
 * - v1: initial format (no `isFog`, no `uncategorizedLocation`).
 * - v2: adds `isFog` on tasks.
 * - v3: adds optional top-level `uncategorizedLocation`.
 * Older v1/v2 backups decode cleanly with defaults (`isFog = false`, `uncategorizedLocation = null`)
 * and re-encode as [SCHEMA_VERSION]; files with a newer version are rejected.
 */
object DriftBackupCodec {
    const val FORMAT = "drift.export"
    const val SCHEMA_VERSION = 3

    private const val MAX_CATEGORIES = 5_000
    private const val MAX_TASKS = 100_000

    fun encode(backup: DriftBackup): String = buildString {
        append("{\n")
        append("  \"format\": ").append(jsonString(FORMAT)).append(",\n")
        append("  \"schemaVersion\": ").append(SCHEMA_VERSION).append(",\n")
        append("  \"exportedAt\": ").append(backup.exportedAt).append(",\n")
        append("  \"includeLocations\": ").append(backup.includeLocations).append(",\n")
        if (backup.includeLocations && backup.uncategorizedLocation != null) {
            append("  \"uncategorizedLocation\": ").append(locationBindingJson(backup.uncategorizedLocation)).append(",\n")
        }
        append("  \"categories\": [")
        backup.categories.forEachIndexed { index, category ->
            if (index > 0) append(',')
            append("\n    ")
            append(categoryJson(category, backup.includeLocations))
        }
        append(if (backup.categories.isEmpty()) "],\n" else "\n  ],\n")
        append("  \"tasks\": [")
        backup.tasks.forEachIndexed { index, task ->
            if (index > 0) append(',')
            append("\n    ")
            append(taskJson(task))
        }
        append(if (backup.tasks.isEmpty()) "]\n" else "\n  ]\n")
        append("}\n")
    }

    /**
     * Parses and validates an export file. Throws [BackupFormatException] with a
     * human-readable reason for anything that is not a Drift export we understand.
     */
    fun decode(text: String): DriftBackup {
        val root = BackupJsonReader(text).readDocument() as? Map<*, *>
            ?: throw BackupFormatException("备份文件的顶层不是一个 JSON 对象。")
        val doc = root.stringKeys()
        val format = doc["format"] as? String
        if (format != FORMAT) throw BackupFormatException("这不是漂移的备份文件（format 应为 $FORMAT）。")
        val version = doc.exactInt("schemaVersion", "备份文件")
            ?: throw BackupFormatException("备份文件缺少 schemaVersion。")
        if (version < 1) throw BackupFormatException("无法识别的 schemaVersion：$version。")
        if (version > SCHEMA_VERSION) {
            throw BackupFormatException("备份来自更新版本的漂移（schemaVersion $version），请先升级应用。")
        }
        val exportedAt = doc.exactLong("exportedAt", "备份文件")
            ?: throw BackupFormatException("备份文件缺少 exportedAt。")
        val includeLocations = doc["includeLocations"] as? Boolean
            ?: throw BackupFormatException("备份文件缺少 includeLocations。")
        val rawCategories = doc["categories"] as? List<*>
            ?: throw BackupFormatException("备份文件缺少 categories 列表。")
        val rawTasks = doc["tasks"] as? List<*>
            ?: throw BackupFormatException("备份文件缺少 tasks 列表。")
        if (rawCategories.size > MAX_CATEGORIES) throw BackupFormatException("分类太多，无法导入。")
        if (rawTasks.size > MAX_TASKS) throw BackupFormatException("任务太多，无法导入。")

        val categories = rawCategories.mapIndexed { index, raw -> decodeCategory(raw, index, includeLocations) }
        val categoryIds = HashSet<String>()
        categories.forEach { category ->
            if (!categoryIds.add(category.id)) {
                throw BackupFormatException("备份里有两个编号相同的分类：${category.id}。")
            }
        }
        val categoryNames = HashSet<String>()
        categories.forEach { category ->
            if (!categoryNames.add(category.name.trim().lowercase(java.util.Locale.ROOT))) {
                throw BackupFormatException("备份里有两个同名的分类：${category.name}。")
            }
        }
        val tasks = rawTasks.mapIndexed { index, raw -> decodeTask(raw, index) }
        val taskIds = HashSet<String>()
        tasks.forEach { task ->
            if (!taskIds.add(task.id)) {
                throw BackupFormatException("备份里有两件编号相同的任务：${task.id}。")
            }
        }
        val uncategorizedLocation = if (includeLocations) {
            doc["uncategorizedLocation"]?.let { decodeLocationBinding(it, "随手记位置") }
        } else {
            null
        }
        return DriftBackup(
            exportedAt = exportedAt,
            includeLocations = includeLocations,
            categories = categories,
            tasks = tasks,
            uncategorizedLocation = uncategorizedLocation,
        )
    }

    private fun decodeCategory(raw: Any?, index: Int, includeLocations: Boolean): Category {
        val where = "第 ${index + 1} 个分类"
        val obj = raw?.asObject() ?: throw BackupFormatException("$where 不是 JSON 对象。")
        val id = obj.requiredString("id", where)
        if (id.isBlank()) throw BackupFormatException("$where 缺少编号。")
        if (id == UncategorizedTerritory.KEY) {
            throw BackupFormatException("$where 使用了系统保留编号：$id。")
        }
        val name = try {
            TaskRules.validateCategoryName(obj.requiredString("name", where))
        } catch (error: IllegalArgumentException) {
            throw BackupFormatException("$where 的名称不合法：${error.message}")
        }
        val color = obj.exactLong("color", where) ?: throw BackupFormatException("$where 缺少 color。")
        val symbol = obj.requiredString("symbol", where)
        val sortOrder = obj.exactInt("sortOrder", where) ?: throw BackupFormatException("$where 缺少 sortOrder。")

        val latitude = if (includeLocations) obj.finiteDouble("latitude", where) else null
        val longitude = if (includeLocations) obj.finiteDouble("longitude", where) else null
        val rawLocationLabel = if (includeLocations) obj.optionalString("locationLabel", where) else null
        if ((latitude == null) != (longitude == null)) throw BackupFormatException("$where 只带了一半坐标。")
        val locationLabel = if (latitude != null && longitude != null) {
            if (!latitude.isFinite() || latitude < -90.0 || latitude > 90.0) {
                throw BackupFormatException("$where 的纬度不合法。")
            }
            if (!longitude.isFinite() || longitude < -180.0 || longitude > 180.0) {
                throw BackupFormatException("$where 的经度不合法。")
            }
            try {
                LocationRules.normalizeLocationLabel(rawLocationLabel)
            } catch (error: IllegalArgumentException) {
                throw BackupFormatException("$where 的位置名称不合法：${error.message}")
            }
        } else {
            null
        }
        return Category(
            id = id,
            name = name,
            color = color,
            symbol = symbol,
            sortOrder = sortOrder,
            latitude = latitude,
            longitude = longitude,
            locationLabel = locationLabel,
        )
    }

    private fun decodeTask(raw: Any?, index: Int): TaskItem {
        val where = "第 ${index + 1} 件任务"
        val obj = raw?.asObject() ?: throw BackupFormatException("$where 不是 JSON 对象。")
        val id = obj.requiredString("id", where)
        if (id.isBlank()) throw BackupFormatException("$where 缺少编号。")
        if (id == UncategorizedTerritory.KEY) {
            throw BackupFormatException("$where 使用了系统保留编号：$id。")
        }
        val title = try {
            TaskRules.validateTitle(obj.requiredString("title", where))
        } catch (error: IllegalArgumentException) {
            throw BackupFormatException("$where 的标题不合法：${error.message}")
        }
        val priorityName = obj.requiredString("priority", where)
        val priority = Priority.entries.firstOrNull { it.name == priorityName }
            ?: throw BackupFormatException("$where 的优先级无法识别：$priorityName。")
        val timeKindName = obj.requiredString("timeKind", where)
        val timeKind = TimeKind.entries.firstOrNull { it.name == timeKindName }
            ?: throw BackupFormatException("$where 的时间含义无法识别：$timeKindName。")

        val dueAt = obj.exactLong("dueAt", where)
        if (dueAt != null && !TimeRules.isValidInstant(dueAt)) {
            throw BackupFormatException("$where 的 dueAt 超出有效时间范围。")
        }
        val dueDay = obj.exactLong("dueDay", where)
        if (dueDay != null && !TimeRules.isValidEpochDay(dueDay)) {
            throw BackupFormatException("$where 的 dueDay 超出有效日期范围。")
        }
        val createdAt = obj.exactLong("createdAt", where) ?: throw BackupFormatException("$where 缺少 createdAt。")
        val updatedAt = obj.exactLong("updatedAt", where) ?: throw BackupFormatException("$where 缺少 updatedAt。")
        val completedAt = obj.exactLong("completedAt", where)

        val task = TaskItem(
            id = id,
            title = title,
            notes = obj.optionalString("notes", where) ?: "",
            categoryId = obj.optionalString("categoryId", where),
            priority = priority,
            dueAt = dueAt,
            createdAt = createdAt,
            updatedAt = updatedAt,
            completedAt = completedAt,
            dueDay = dueDay,
            isAllDay = obj["isAllDay"] as? Boolean ?: throw BackupFormatException("$where 缺少 isAllDay。"),
            timeKind = timeKind,
            isFog = when (val raw = obj["isFog"]) {
                null -> false // schemaVersion 1 files did not know about the fog yet
                is Boolean -> raw
                else -> throw BackupFormatException("$where 的 isFog 不是 true 或 false。")
            },
        )
        // The landing point is derived again in the local time zone, so a file exported in
        // another time zone still shows up on the right local day.
        return TimeRules.normalize(task)
    }

    private fun decodeLocationBinding(raw: Any, where: String): LocationBinding {
        val obj = raw.asObject() ?: throw BackupFormatException("$where 不是 JSON 对象。")
        val latitude = obj.finiteDouble("latitude", where)
            ?: throw BackupFormatException("$where 缺少 latitude。")
        val longitude = obj.finiteDouble("longitude", where)
            ?: throw BackupFormatException("$where 缺少 longitude。")
        if (!latitude.isFinite() || latitude < -90.0 || latitude > 90.0) {
            throw BackupFormatException("$where 的纬度不合法。")
        }
        if (!longitude.isFinite() || longitude < -180.0 || longitude > 180.0) {
            throw BackupFormatException("$where 的经度不合法。")
        }
        val locationLabel = try {
            LocationRules.normalizeLocationLabel(obj.optionalString("locationLabel", where))
        } catch (error: IllegalArgumentException) {
            throw BackupFormatException("$where 的位置名称不合法：${error.message}")
        }
        return LocationBinding(latitude = latitude, longitude = longitude, locationLabel = locationLabel)
    }

    private fun locationBindingJson(location: LocationBinding): String = buildString {
        append('{')
        append("\"latitude\":").append(location.latitude)
        append(",\"longitude\":").append(location.longitude)
        append(",\"locationLabel\":").append(location.locationLabel?.let(::jsonString) ?: "null")
        append('}')
    }

    private fun categoryJson(category: Category, includeLocations: Boolean): String = buildString {
        append('{')
        append("\"id\":").append(jsonString(category.id))
        append(",\"name\":").append(jsonString(category.name))
        append(",\"color\":").append(category.color)
        append(",\"symbol\":").append(jsonString(category.symbol))
        append(",\"sortOrder\":").append(category.sortOrder)
        if (includeLocations) {
            append(",\"latitude\":").append(category.latitude?.toString() ?: "null")
            append(",\"longitude\":").append(category.longitude?.toString() ?: "null")
            append(",\"locationLabel\":").append(category.locationLabel?.let(::jsonString) ?: "null")
        }
        append('}')
    }

    private fun taskJson(task: TaskItem): String = buildString {
        append('{')
        append("\"id\":").append(jsonString(task.id))
        append(",\"title\":").append(jsonString(task.title))
        append(",\"notes\":").append(jsonString(task.notes))
        append(",\"categoryId\":").append(task.categoryId?.let(::jsonString) ?: "null")
        append(",\"priority\":").append(jsonString(task.priority.name))
        append(",\"dueAt\":").append(task.dueAt?.toString() ?: "null")
        append(",\"createdAt\":").append(task.createdAt)
        append(",\"updatedAt\":").append(task.updatedAt)
        append(",\"completedAt\":").append(task.completedAt?.toString() ?: "null")
        append(",\"dueDay\":").append(task.dueDay?.toString() ?: "null")
        append(",\"isAllDay\":").append(task.isAllDay)
        append(",\"timeKind\":").append(jsonString(task.timeKind.name))
        append(",\"isFog\":").append(task.isFog)
        append('}')
    }

    private fun jsonString(value: String): String = buildString(value.length + 2) {
        append('"')
        value.forEach { ch ->
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> if (ch < ' ') {
                    append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    append(ch)
                }
            }
        }
        append('"')
    }
}

private fun Any?.asObject(): Map<String, Any?>? = (this as? Map<*, *>)?.stringKeys()

private fun Map<*, *>.stringKeys(): Map<String, Any?> {
    if (entries.all { it.key is String }) {
        @Suppress("UNCHECKED_CAST")
        return this as Map<String, Any?>
    }
    throw BackupFormatException("JSON 对象的键必须是文字。")
}

private fun Map<String, Any?>.requiredString(key: String, where: String): String =
    this[key] as? String ?: throw BackupFormatException("$where 缺少文字字段 $key。")

private fun Map<String, Any?>.optionalString(key: String, where: String): String? = when (val value = this[key]) {
    null -> null
    is String -> value
    else -> throw BackupFormatException("$where 的 $key 不是文字。")
}

private fun Map<String, Any?>.exactLong(key: String, where: String): Long? = when (val value = this[key]) {
    null -> null
    is Long -> value
    else -> throw BackupFormatException("$where 的 $key 必须是整数。")
}

private fun Map<String, Any?>.exactInt(key: String, where: String): Int? = when (val value = this[key]) {
    null -> null
    is Long -> {
        if (value !in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) {
            throw BackupFormatException("$where 的 $key 超出了整数范围。")
        }
        value.toInt()
    }
    else -> throw BackupFormatException("$where 的 $key 必须是整数。")
}

private fun Map<String, Any?>.finiteDouble(key: String, where: String): Double? = when (val value = this[key]) {
    null -> null
    is Number -> {
        val d = value.toDouble()
        if (!d.isFinite()) throw BackupFormatException("$where 的 $key 不是有效数字。")
        d
    }
    else -> throw BackupFormatException("$where 的 $key 不是数字。")
}

/** A small strict reader for the JSON subset we write: objects, arrays, strings, numbers, literals. */
private class BackupJsonReader(private val source: String) {
    private var position = 0
    private var nodeCount = 0

    fun readDocument(): Any? {
        skipSpace()
        val value = readValue(depth = 0)
        skipSpace()
        if (position != source.length) fail("JSON 后面还有多余内容")
        return value
    }

    private fun readValue(depth: Int): Any? {
        if (depth > MAX_DEPTH) fail("JSON 嵌套太深")
        if (++nodeCount > MAX_NODES) fail("JSON 元素数量过多")
        skipSpace()
        if (position >= source.length) fail("JSON 意外结束")
        return when (val ch = source[position]) {
            '{' -> readObject(depth)
            '[' -> readArray(depth)
            '"' -> readString()
            't' -> { expect("true"); true }
            'f' -> { expect("false"); false }
            'n' -> { expect("null"); null }
            else -> if (ch == '-' || ch in '0'..'9') readNumber() else fail("不认识的 JSON 字符 '$ch'")
        }
    }

    private fun readObject(depth: Int): Map<String, Any?> {
        position++
        val out = LinkedHashMap<String, Any?>()
        skipSpace()
        if (peek() == '}') {
            position++
            return out
        }
        while (true) {
            skipSpace()
            if (peek() != '"') fail("对象的键必须是字符串")
            val key = readString()
            skipSpace()
            expect(":")
            out[key] = readValue(depth + 1)
            skipSpace()
            when (nextChar()) {
                ',' -> Unit
                '}' -> return out
                else -> fail("JSON 对象里少了逗号或右花括号")
            }
        }
    }

    private fun readArray(depth: Int): List<Any?> {
        position++
        val out = ArrayList<Any?>()
        skipSpace()
        if (peek() == ']') {
            position++
            return out
        }
        while (true) {
            out += readValue(depth + 1)
            skipSpace()
            when (nextChar()) {
                ',' -> Unit
                ']' -> return out
                else -> fail("JSON 数组里少了逗号或右方括号")
            }
        }
    }

    private fun readString(): String {
        position++ // opening quote
        val out = StringBuilder()
        while (true) {
            if (position >= source.length) fail("字符串没有结束引号")
            val ch = source[position++]
            when {
                ch == '"' -> return out.toString()
                ch == '\\' -> {
                    if (position >= source.length) fail("转义符后面没有内容")
                    when (val escaped = source[position++]) {
                        '"' -> out.append('"')
                        '\\' -> out.append('\\')
                        '/' -> out.append('/')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            if (position + 4 > source.length) fail("不完整的 \\u 转义")
                            val hex = source.substring(position, position + 4)
                            if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                                fail("不完整的 \\u 转义")
                            }
                            val code = hex.toInt(16)
                            out.append(code.toChar())
                            position += 4
                        }
                        else -> fail("不认识的转义 \\$escaped")
                    }
                }
                ch < ' ' -> fail("字符串里有未转义的控制字符")
                else -> out.append(ch)
            }
        }
    }

    private fun readNumber(): Number {
        val start = position
        if (peek() == '-') position++
        val intStart = position
        while (position < source.length && source[position] in '0'..'9') position++
        if (position == intStart) fail("数字格式不对")
        var fractional = false
        if (peek() == '.') {
            fractional = true
            position++
            val fracStart = position
            while (position < source.length && source[position] in '0'..'9') position++
            if (position == fracStart) fail("数字格式不对")
        }
        if (peek() == 'e' || peek() == 'E') {
            fractional = true
            position++
            if (peek() == '+' || peek() == '-') position++
            val expStart = position
            while (position < source.length && source[position] in '0'..'9') position++
            if (position == expStart) fail("数字格式不对")
        }
        val literal = source.substring(start, position)
        return if (fractional) {
            val parsed = literal.toDoubleOrNull() ?: fail("数字格式不对：$literal")
            if (!parsed.isFinite()) fail("数字超出了范围：$literal")
            parsed
        } else {
            literal.toLongOrNull() ?: fail("数字超出了范围：$literal")
        }
    }

    private fun skipSpace() {
        while (position < source.length) {
            val ch = source[position]
            if (ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t') position++ else return
        }
    }

    private fun expect(literal: String) {
        if (!source.startsWith(literal, position)) fail("JSON 语法错误：期待 $literal")
        position += literal.length
    }

    private fun peek(): Char? = source.getOrNull(position)

    private fun nextChar(): Char = if (position < source.length) source[position++] else fail("JSON 意外结束")

    private fun fail(message: String): Nothing =
        throw BackupFormatException("$message（第 $position 个字符附近）")

    private companion object {
        const val MAX_DEPTH = 24
        const val MAX_NODES = 1_500_000
    }
}
