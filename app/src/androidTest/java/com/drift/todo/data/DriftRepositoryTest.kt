package com.drift.todo.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.drift.todo.domain.Category
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DriftRepositoryTest {
    private lateinit var db: DriftDatabase
    private lateinit var repository: DriftRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, DriftDatabase::class.java).build()
        repository = DriftRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun initializeSeedsDefaultsOnlyOnce_andDeletedCategoriesStayDeleted() = runTest {
        repository.initialize()
        val initial = repository.categories.first()
        assertEquals(setOf("工作", "生活", "学习"), initial.map(Category::name).toSet())
        val byName = initial.associateBy(Category::name)
        assertEquals(listOf(0, 1, 2), listOf("工作", "生活", "学习").map { byName.getValue(it).sortOrder })
        assertEquals(
            setOf(0xFF8587FFL, 0xFFFF987CL, 0xFF67DDC3L),
            initial.map(Category::color).toSet(),
        )
        assertEquals(setOf("◈", "○", "△"), initial.map(Category::symbol).toSet())

        initial.forEach { repository.deleteCategory(it.id) }
        repository.initialize()

        assertTrue(repository.categories.first().isEmpty())
    }

    @Test
    fun saveCategoryTrimsName_andRejectsCaseInsensitiveDuplicates() = runTest {
        repository.saveCategory(category(name = "  Deep Work  "))
        val saved = repository.categories.first().single()
        assertEquals("Deep Work", saved.name)

        val duplicateError = runCatching {
            repository.saveCategory(category(name = "  deep WORK "))
        }.exceptionOrNull()
        assertTrue("Duplicate names must be rejected by validation", duplicateError is IllegalArgumentException)
        assertEquals("Category name must be unique (case-insensitive)", duplicateError?.message)
        assertEquals(listOf(saved), repository.categories.first())
    }

    @Test
    fun deletingCategoryPreservesTasks_andForeignKeyClearsCategoryId() = runTest {
        repository.saveCategory(category(name = "Work"))
        val categoryId = repository.categories.first().single().id
        repository.saveTask(
            task(id = UUID.randomUUID().toString(), title = " Keep me ", categoryId = categoryId),
        )

        repository.deleteCategory(categoryId)

        val task = repository.tasks.first().single()
        assertEquals("Keep me", task.title)
        assertNull(task.categoryId)
    }

    @Test
    fun saveAndCompletionRoundTripStateAndTimestamps() = runTest {
        val id = UUID.randomUUID().toString()
        repository.saveTask(task(id = id, title = "Test", priority = Priority.HIGH))
        repository.setCompleted(id = id, completed = true, now = 1234L)
        val completed = repository.tasks.first().single()
        assertTrue(completed.isCompleted)
        assertEquals(1234L, completed.completedAt)
        assertEquals(1234L, completed.updatedAt)

        repository.setCompleted(id = id, completed = false, now = 2345L)
        val reopened = repository.tasks.first().single()
        assertNull(reopened.completedAt)
        assertEquals(2345L, reopened.updatedAt)

        repository.deleteTask(id)
        assertTrue(repository.tasks.first().isEmpty())
    }

    @Test
    fun saveCategoryRoundTripsAndClearsLocationFields() = runTest {
        val id = UUID.randomUUID().toString()
        repository.saveCategory(
            Category(
                id = id,
                name = "公司",
                color = 0xFF8587FFL,
                symbol = "◈",
                latitude = 31.2304,
                longitude = 121.4737,
                locationLabel = "  张江  ",
            ),
        )
        val saved = repository.categories.first().single()
        assertEquals(31.2304, saved.latitude!!, 0.0001)
        assertEquals(121.4737, saved.longitude!!, 0.0001)
        assertEquals("张江", saved.locationLabel)

        repository.saveCategory(saved.copy(latitude = null, longitude = null, locationLabel = "ignored"))
        val cleared = repository.categories.first().single()
        assertNull(cleared.latitude)
        assertNull(cleared.longitude)
        assertNull(cleared.locationLabel)
    }

    private fun category(name: String): Category = Category(
        id = UUID.randomUUID().toString(),
        name = name,
        color = 0xFF010203L,
        symbol = "*",
    )

    private fun task(
        id: String,
        title: String,
        categoryId: String? = null,
        priority: Priority = Priority.NORMAL,
    ): TaskItem = TaskItem(
        id = id,
        title = title,
        categoryId = categoryId,
        priority = priority,
        createdAt = 1L,
        updatedAt = 1L,
    )
}
