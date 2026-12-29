package com.drift.todo.data

import com.drift.todo.domain.Category
import com.drift.todo.domain.LocationBinding
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import com.drift.todo.domain.TimeKind
import com.drift.todo.domain.UncategorizedTerritory
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DriftBackupCodecTest {
    private val zone: ZoneId = ZoneId.systemDefault()
    private val day = LocalDate.of(2025, 3, 14).toEpochDay()

    private fun timed(id: String, title: String = id, kind: TimeKind = TimeKind.PLAN): TaskItem {
        val instant = LocalDate.of(2025, 3, 14).atTime(18, 30).atZone(zone).toInstant().toEpochMilli()
        return TaskItem(
            id = id,
            title = title,
            notes = "带着会议本",
            categoryId = "work",
            priority = Priority.HIGH,
            dueAt = instant,
            createdAt = 10,
            updatedAt = 20,
            completedAt = 30,
            dueDay = day,
            isAllDay = false,
            timeKind = kind,
        )
    }

    private fun sampleBackup(includeLocations: Boolean = true): DriftBackup = DriftBackup(
        exportedAt = 1_767_000_000_000,
        includeLocations = includeLocations,
        categories = listOf(
            Category(
                id = "work",
                name = "工作",
                color = 0xFF8587FFL,
                symbol = "◈",
                sortOrder = 0,
                latitude = 31.2304,
                longitude = 121.4737,
                locationLabel = "上海市黄浦区",
            ),
            Category(id = "life", name = "生活", color = 0xFFFF987CL, symbol = "○", sortOrder = 1),
        ),
        tasks = listOf(
            timed("weekly", title = "写周报", kind = TimeKind.DEADLINE),
            TaskItem(
                id = "checkup",
                title = "体检",
                notes = "",
                categoryId = "life",
                priority = Priority.NORMAL,
                createdAt = 40,
                updatedAt = 50,
                dueDay = day + 1,
                isAllDay = true,
                timeKind = TimeKind.APPOINTMENT,
            ),
            // A task the user put into the fog must survive a back-up round trip.
            TaskItem(id = "someday", title = "整理书架", createdAt = 60, updatedAt = 70, isFog = true),
        ),
    )

    @Test
    fun encodeThenDecode_roundTripsEveryField() {
        val original = sampleBackup()

        val decoded = DriftBackupCodec.decode(DriftBackupCodec.encode(original))

        assertEquals(original, decoded)
        assertEquals(1_767_000_000_000, decoded.exportedAt)
        assertTrue(decoded.includeLocations)
        assertEquals(31.2304, decoded.categories.first().latitude!!, 0.0)
        assertEquals("上海市黄浦区", decoded.categories.first().locationLabel)
        assertEquals(Priority.HIGH, decoded.tasks.first().priority)
        assertEquals(TimeKind.DEADLINE, decoded.tasks.first().timeKind)
        assertTrue(decoded.tasks[1].isAllDay)
        assertNull(decoded.tasks[1].dueAt)
        assertNull(decoded.tasks[2].dueDay)
        assertTrue(decoded.tasks[2].isFog)
        assertFalse(decoded.tasks[0].isFog)
    }

    @Test
    fun encodeThenDecode_isStableWhenEncodedAgain() {
        val original = sampleBackup()

        val once = DriftBackupCodec.encode(original)
        val twice = DriftBackupCodec.encode(DriftBackupCodec.decode(once))

        assertEquals(once, twice)
    }

    @Test
    fun excludingLocations_leavesNoLocationFieldOrValueInTheFile() {
        val original = sampleBackup(includeLocations = false)
        val text = DriftBackupCodec.encode(original)

        assertFalse(text.contains("latitude"))
        assertFalse(text.contains("longitude"))
        assertFalse(text.contains("locationLabel"))
        assertFalse(text.contains("31.2304"))
        assertFalse(text.contains("121.4737"))
        assertFalse(text.contains("上海市黄浦区"))

        val decoded = DriftBackupCodec.decode(text)
        assertEquals(
            original.copy(categories = original.categories.map { it.copy(latitude = null, longitude = null, locationLabel = null) }),
            decoded,
        )
        assertTrue(decoded.categories.all { it.latitude == null && it.longitude == null && it.locationLabel == null })
    }

    @Test
    fun whenLocationsAreExcluded_theDocumentHasOnlyItsDocumentedFields() {
        val text = DriftBackupCodec.encode(
            sampleBackup(includeLocations = false).copy(
                uncategorizedLocation = LocationBinding(31.2304, 121.4737, "家里"),
            ),
        )

        val keys = Regex("\"([A-Za-z]+)\"\\s*:").findAll(text).map { it.groupValues[1] }.toSet()

        assertEquals(
            setOf(
                "format", "schemaVersion", "exportedAt", "includeLocations", "categories", "tasks",
                "id", "name", "color", "symbol", "sortOrder",
                "title", "notes", "categoryId", "priority", "dueAt", "createdAt", "updatedAt",
                "completedAt", "dueDay", "isAllDay", "timeKind", "isFog",
            ),
            keys,
        )
    }

    @Test
    fun encoding_keepsQuotesBackslashesNewlinesAndUnicodeIntact() {
        val tricky = "他说「\"你好\"」\n第二行\\反斜杠\t表格"
        val original = DriftBackup(
            exportedAt = 0,
            includeLocations = false,
            categories = emptyList(),
            tasks = listOf(TaskItem(id = "t", title = tricky, notes = tricky, createdAt = 0, updatedAt = 0)),
        )

        val decoded = DriftBackupCodec.decode(DriftBackupCodec.encode(original))

        assertEquals(original, decoded)
    }

    @Test
    fun decode_acceptsAnEmptyLibrary() {
        val text = "{\"format\":\"drift.export\",\"schemaVersion\":1,\"exportedAt\":0," +
            "\"includeLocations\":false,\"categories\":[],\"tasks\":[]}"

        val decoded = DriftBackupCodec.decode(text)

        assertEquals(DriftBackup(0, false, emptyList(), emptyList()), decoded)
    }

    @Test
    fun decode_rejectsATextThatIsNotJson() {
        assertRejects("不认识的 JSON 字符") { DriftBackupCodec.decode("这不是 JSON") }
        assertRejects("对象的键必须是字符串") { DriftBackupCodec.decode("{") }
        assertRejects("多余内容") { DriftBackupCodec.decode("{} {}") }
    }

    @Test
    fun decode_rejectsAnotherApplicationsFileEvenIfItIsValidJson() {
        assertRejects("不是漂移的备份文件") {
            DriftBackupCodec.decode("{\"format\":\"other.app\",\"schemaVersion\":1,\"exportedAt\":0,\"includeLocations\":false,\"categories\":[],\"tasks\":[]}")
        }
        assertRejects("不是漂移的备份文件") { DriftBackupCodec.decode("{\"hello\":\"world\"}") }
    }

    @Test
    fun decode_rejectsABackupFromANewerAppVersion() {
        val newerVersion = DriftBackupCodec.SCHEMA_VERSION + 1
        val newer = "{\"format\":\"drift.export\",\"schemaVersion\":$newerVersion,\"exportedAt\":0," +
            "\"includeLocations\":false,\"categories\":[],\"tasks\":[]}"

        assertRejects("升级") { DriftBackupCodec.decode(newer) }
    }

    @Test
    fun decode_rejectsMissingRequiredFields() {
        assertRejects("tasks") {
            DriftBackupCodec.decode("{\"format\":\"drift.export\",\"schemaVersion\":1,\"exportedAt\":0,\"includeLocations\":false,\"categories\":[]}")
        }
        assertRejects("title") {
            DriftBackupCodec.decode(
                "{\"format\":\"drift.export\",\"schemaVersion\":1,\"exportedAt\":0,\"includeLocations\":false," +
                    "\"categories\":[],\"tasks\":[{\"id\":\"t\",\"dueAt\":null,\"createdAt\":0,\"updatedAt\":0," +
                    "\"priority\":\"NORMAL\",\"isAllDay\":false,\"timeKind\":\"PLAN\"}]}",
            )
        }
    }

    @Test
    fun decode_rejectsUnknownEnumsAndDuplicateIds() {
        val badPriority = "{\"format\":\"drift.export\",\"schemaVersion\":1,\"exportedAt\":0,\"includeLocations\":false," +
            "\"categories\":[],\"tasks\":[{\"id\":\"t\",\"title\":\"x\",\"priority\":\"URGENT\"," +
            "\"createdAt\":0,\"updatedAt\":0,\"isAllDay\":false,\"timeKind\":\"PLAN\"}]}"
        assertRejects("优先级") { DriftBackupCodec.decode(badPriority) }

        val duplicate = "{\"format\":\"drift.export\",\"schemaVersion\":1,\"exportedAt\":0,\"includeLocations\":false," +
            "\"categories\":[{\"id\":\"c\",\"name\":\"甲\",\"color\":1,\"symbol\":\"○\",\"sortOrder\":0}," +
            "{\"id\":\"c\",\"name\":\"乙\",\"color\":2,\"symbol\":\"△\",\"sortOrder\":1}],\"tasks\":[]}"
        assertRejects("编号相同") { DriftBackupCodec.decode(duplicate) }
    }

    @Test
    fun decode_rejectsHalfACoordinate() {
        val text = "{\"format\":\"drift.export\",\"schemaVersion\":1,\"exportedAt\":0,\"includeLocations\":true," +
            "\"categories\":[{\"id\":\"c\",\"name\":\"甲\",\"color\":1,\"symbol\":\"○\",\"sortOrder\":0," +
            "\"latitude\":31.2,\"longitude\":null,\"locationLabel\":null}],\"tasks\":[]}"

        assertRejects("坐标") { DriftBackupCodec.decode(text) }
    }

    @Test
    fun decode_aSchemaOneBackup_hasNoFogYet() {
        // Backups written before the fog existed carry no `isFog` key. They still import.
        val text = "{\"format\":\"drift.export\",\"schemaVersion\":1,\"exportedAt\":0,\"includeLocations\":false," +
            "\"categories\":[],\"tasks\":[{\"id\":\"t\",\"title\":\"x\",\"priority\":\"NORMAL\"," +
            "\"createdAt\":0,\"updatedAt\":0,\"isAllDay\":false,\"timeKind\":\"PLAN\"}]}"

        val decoded = DriftBackupCodec.decode(text)

        assertFalse(decoded.tasks.single().isFog)
        assertRejects("isFog") {
            DriftBackupCodec.decode(text.replace("\"timeKind\":\"PLAN\"", "\"timeKind\":\"PLAN\",\"isFog\":1"))
        }
        // …and re-encoding the same library now writes the documented schema.
        assertTrue(DriftBackupCodec.encode(decoded).contains("\"schemaVersion\": ${DriftBackupCodec.SCHEMA_VERSION}"))
    }

    @Test
    fun decode_aSchemaTwoBackup_hasNoUncategorizedLocationYet() {
        val text = "{\"format\":\"drift.export\",\"schemaVersion\":2,\"exportedAt\":0,\"includeLocations\":true," +
            "\"categories\":[],\"tasks\":[{\"id\":\"t\",\"title\":\"x\",\"priority\":\"NORMAL\"," +
            "\"createdAt\":0,\"updatedAt\":0,\"isAllDay\":false,\"timeKind\":\"PLAN\",\"isFog\":true}]}"

        val decoded = DriftBackupCodec.decode(text)

        assertNull(decoded.uncategorizedLocation)
        assertTrue(decoded.tasks.single().isFog)
        assertTrue(DriftBackupCodec.encode(decoded).contains("\"schemaVersion\": ${DriftBackupCodec.SCHEMA_VERSION}"))
    }

    @Test
    fun decode_rejectsReservedUncategorizedCategoryId() {
        val text = "{\"format\":\"drift.export\",\"schemaVersion\":${DriftBackupCodec.SCHEMA_VERSION},\"exportedAt\":0," +
            "\"includeLocations\":false,\"categories\":[{\"id\":\"${UncategorizedTerritory.KEY}\",\"name\":\"冲突分类\"," +
            "\"color\":1,\"symbol\":\"○\",\"sortOrder\":0}],\"tasks\":[]}"

        assertRejects("保留编号") { DriftBackupCodec.decode(text) }
    }

    @Test
    fun reportSummary_namesTheSkippedCountAndTitles() {
        val report = ImportReport(
            categoriesLinked = 1,
            tasksAdded = 3,
            tasksUpdated = 1,
            tasksSkipped = 9,
            skippedTaskTitles = listOf("写周报", "体检", "缴房租", "买牛奶", "给母亲打电话", "整理书架", "交电费"),
        )

        val summary = report.summary()

        assertTrue(summary.contains("任务新增 3 件"))
        assertTrue(summary.contains("更新 1 件"))
        assertTrue(summary.contains("跳过 9 件"))
        assertTrue(summary.contains("分类新增 0 个、更新 0 个、沿用同名 1 个"))
        assertTrue(summary.contains("写周报、体检、缴房租"))
        assertTrue(summary.contains("等 7 件"))
    }

    @Test
    fun decode_rejectsOutOfRangeDatesFloatsAndInvalidNumbers() {
        val v = DriftBackupCodec.SCHEMA_VERSION
        val extremeDueDay = "{\"format\":\"drift.export\",\"schemaVersion\":$v,\"exportedAt\":0,\"includeLocations\":false," +
            "\"categories\":[],\"tasks\":[{\"id\":\"t\",\"title\":\"越界\",\"priority\":\"NORMAL\"," +
            "\"createdAt\":0,\"updatedAt\":0,\"dueDay\":999999999999,\"isAllDay\":true,\"timeKind\":\"DEADLINE\"}]}"
        assertRejects("dueDay") { DriftBackupCodec.decode(extremeDueDay) }

        val wrappedSchema = "{\"format\":\"drift.export\",\"schemaVersion\":4294967298,\"exportedAt\":0," +
            "\"includeLocations\":false,\"categories\":[],\"tasks\":[]}"
        assertRejects("整数范围") { DriftBackupCodec.decode(wrappedSchema) }

        val floatSchema = "{\"format\":\"drift.export\",\"schemaVersion\":2.9,\"exportedAt\":0," +
            "\"includeLocations\":false,\"categories\":[],\"tasks\":[]}"
        assertRejects("整数") { DriftBackupCodec.decode(floatSchema) }

        val infinityUpdated = "{\"format\":\"drift.export\",\"schemaVersion\":$v,\"exportedAt\":0,\"includeLocations\":false," +
            "\"categories\":[],\"tasks\":[{\"id\":\"t\",\"title\":\"x\",\"priority\":\"NORMAL\"," +
            "\"createdAt\":0,\"updatedAt\":1e999,\"isAllDay\":false,\"timeKind\":\"PLAN\"}]}"
        assertRejects("超出了范围") { DriftBackupCodec.decode(infinityUpdated) }

        val badUnicode = "{\"format\":\"drift.export\",\"schemaVersion\":$v,\"exportedAt\":0,\"includeLocations\":false," +
            "\"categories\":[],\"tasks\":[{\"id\":\"t\",\"title\":\"\\u+001\",\"priority\":\"NORMAL\"," +
            "\"createdAt\":0,\"updatedAt\":0,\"isAllDay\":false,\"timeKind\":\"PLAN\"}]}"
        assertRejects("转义") { DriftBackupCodec.decode(badUnicode) }
    }

    @Test
    fun decode_normalizesCategoryLocationLabelAndDropsOrphanLabelWithoutCoords() {
        val text = "{\"format\":\"drift.export\",\"schemaVersion\":${DriftBackupCodec.SCHEMA_VERSION},\"exportedAt\":0,\"includeLocations\":true," +
            "\"categories\":[" +
            "{\"id\":\"c1\",\"name\":\"甲\",\"color\":1,\"symbol\":\"○\",\"sortOrder\":0,\"latitude\":31.2,\"longitude\":121.4,\"locationLabel\":\"  张江  \"}," +
            "{\"id\":\"c2\",\"name\":\"乙\",\"color\":2,\"symbol\":\"△\",\"sortOrder\":1,\"latitude\":null,\"longitude\":null,\"locationLabel\":\"孤立标签\"}" +
            "],\"tasks\":[]}"

        val decoded = DriftBackupCodec.decode(text)
        assertEquals("张江", decoded.categories[0].locationLabel)
        assertNull(decoded.categories[1].locationLabel)
    }

    @Test
    fun decode_rejectsTwoCategoriesWithTheSameNormalizedName() {
        val text = "{\"format\":\"drift.export\",\"schemaVersion\":${DriftBackupCodec.SCHEMA_VERSION},\"exportedAt\":0,\"includeLocations\":false," +
            "\"categories\":[" +
            "{\"id\":\"c1\",\"name\":\"Work\",\"color\":1,\"symbol\":\"o\",\"sortOrder\":0}," +
            "{\"id\":\"c2\",\"name\":\" work \",\"color\":2,\"symbol\":\"o\",\"sortOrder\":1}" +
            "],\"tasks\":[]}"
        assertRejects("同名") { DriftBackupCodec.decode(text) }
    }

    @Test
    fun encodeThenDecode_roundTripsUncategorizedLocationOnlyWhenLocationsIncluded() {
        val uncat = LocationBinding(latitude = 31.2304, longitude = 121.4737, locationLabel = "  家里  ")
        val withLocations = sampleBackup(includeLocations = true).copy(uncategorizedLocation = uncat)
        val encodedWith = DriftBackupCodec.encode(withLocations)
        assertTrue(encodedWith.contains("\"schemaVersion\": ${DriftBackupCodec.SCHEMA_VERSION}"))
        assertTrue(encodedWith.contains("\"uncategorizedLocation\""))
        val decodedWith = DriftBackupCodec.decode(encodedWith)
        assertEquals("家里", decodedWith.uncategorizedLocation?.locationLabel)
        assertEquals(31.2304, decodedWith.uncategorizedLocation!!.latitude, 0.0)
        assertEquals(121.4737, decodedWith.uncategorizedLocation!!.longitude, 0.0)

        val withoutLocations = sampleBackup(includeLocations = false).copy(uncategorizedLocation = uncat)
        val encodedWithout = DriftBackupCodec.encode(withoutLocations)
        assertFalse(encodedWithout.contains("uncategorizedLocation"))
        assertFalse(encodedWithout.contains("31.2304"))
        assertFalse(encodedWithout.contains("家里"))
        assertNull(DriftBackupCodec.decode(encodedWithout).uncategorizedLocation)
    }

    @Test
    fun decode_rejectsInvalidUncategorizedLocation() {
        val v = DriftBackupCodec.SCHEMA_VERSION
        val missingLon = "{\"format\":\"drift.export\",\"schemaVersion\":$v,\"exportedAt\":0,\"includeLocations\":true," +
            "\"uncategorizedLocation\":{\"latitude\":31.2,\"longitude\":null,\"locationLabel\":\"家\"}," +
            "\"categories\":[],\"tasks\":[]}"
        assertRejects("longitude") { DriftBackupCodec.decode(missingLon) }

        val outOfRangeLat = "{\"format\":\"drift.export\",\"schemaVersion\":$v,\"exportedAt\":0,\"includeLocations\":true," +
            "\"uncategorizedLocation\":{\"latitude\":95.0,\"longitude\":121.4}," +
            "\"categories\":[],\"tasks\":[]}"
        assertRejects("纬度") { DriftBackupCodec.decode(outOfRangeLat) }

        val notAnObject = "{\"format\":\"drift.export\",\"schemaVersion\":$v,\"exportedAt\":0,\"includeLocations\":true," +
            "\"uncategorizedLocation\":\"bad\"," +
            "\"categories\":[],\"tasks\":[]}"
        assertRejects("不是 JSON 对象") { DriftBackupCodec.decode(notAnObject) }
    }

    private fun assertRejects(fragment: String, block: () -> Unit) {
        try {
            block()
            fail("Expected BackupFormatException mentioning $fragment")
        } catch (error: BackupFormatException) {
            assertTrue("message was: ${error.message}", error.message.orEmpty().contains(fragment))
        }
    }
}
