package com.gaiaframework.gaia.feature.tasks

import com.gaiaframework.gaia.core.domain.features.WatcherRepository
import com.gaiaframework.gaia.core.model.Watcher
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class WatcherNotificationTest {
    @get:Rule val dispatcher = MainDispatcherRule()

    @Test
    fun creationRevealsTheNewWatcherOnceAfterTheListRefreshes() =
        runTest {
            val repository = mockk<WatcherRepository>()
            coEvery { repository.list() } returns emptyList()
            coEvery { repository.save(null, any()) } returns Unit
            val model = WatchersViewModel(repository, mockk(), mockk())
            advanceUntilIdle()

            model.edit(null)
            model.draft(WatcherDraft(name = "Stock", instruction = "Watch stock", source = "get_inventory_level"))
            model.save()
            advanceUntilIdle()
            assertEquals(1, model.state.value.creations)

            model.refresh()
            advanceUntilIdle()
            assertEquals(1, model.state.value.creations)
        }

    @Test
    fun notificationClosesTheSameWatchersEditorAndRecoversItsReceiptAfterReconnect() =
        runTest {
            val item = Watcher("pi:bench", "Bench", "Check readings", "active", JsonObject(emptyMap()), null, "ongoing", null, null)
            val repository = mockk<WatcherRepository>()
            coEvery { repository.list() } returns listOf(item)
            coEvery { repository.history(item.id) } returns emptyList()
            val model = WatchersViewModel(repository, mockk(), mockk())
            advanceUntilIdle()
            model.select(item)
            model.edit(item)
            coEvery { repository.list() } throws IOException("offline")
            model.openFromNotification(item.id)
            advanceUntilIdle()
            assertNull(model.state.value.selected)
            assertNull(model.state.value.editor)

            coEvery { repository.list() } returns listOf(item)
            model.refreshWhileVisible()
            advanceUntilIdle()
            assertEquals(
                item.id,
                model.state.value.selected
                    ?.id,
            )
            assertNull(model.state.value.error)
        }
}
