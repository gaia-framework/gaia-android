package com.gaiaframework.gaia

import android.app.Activity
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkProjectsRepository
import com.gaiaframework.gaia.core.domain.features.ProjectsRepository
import com.gaiaframework.gaia.core.model.ProjectDraft
import com.gaiaframework.gaia.feature.projects.ProjectSection
import com.gaiaframework.gaia.feature.projects.ProjectsScreen
import com.gaiaframework.gaia.feature.projects.ProjectsViewModel
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class ProjectPickerAcceptanceTest {
    @Test
    fun pendingFilesSurviveRecreationAndStayWithTheirProjectAndSession() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bridge = InstrumentationRegistry.getArguments().getString("gaiaProjectsBridge")
        assumeTrue(!bridge.isNullOrBlank())
        val connection = NativeAcceptanceConnection.create(requireNotNull(bridge))
        val repository = NetworkProjectsRepository(connection.projectApi())
        val name = UUID.randomUUID().toString()
        val first = repository.save(null, ProjectDraft("Picker A $name", "", "default", null))
        val second = repository.save(null, ProjectDraft("Picker B $name", "", "default", null))
        val context = instrumentation.targetContext
        val directory = File(context.cacheDir, "media_exports").apply { mkdirs() }
        val original = File.createTempFile("picker", ".txt", directory)
        val output = File.createTempFile("export", ".txt", directory)
        val bytes = "Native project picker".toByteArray()
        original.writeBytes(bytes)

        val downloadStarted = CompletableDeferred<Unit>()
        val releaseDownload = CompletableDeferred<Unit>()
        val delayedDownload = object : ProjectsRepository by repository {
            override suspend fun original(id: String): ByteArray {
                downloadStarted.complete(Unit)
                releaseDownload.await()
                return repository.original(id)
            }
        }
        val exports = AtomicInteger()
        var code = 0
        val registry =
            object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?,
                ) {
                    if (contract is ActivityResultContracts.CreateDocument) {
                        assertEquals("export.txt", input)
                        exports.incrementAndGet()
                    }
                    code = requestCode
                }
            }
        val launcherOwner =
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry = registry
            }

        fun deliver(file: File) {
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
            instrumentation.runOnMainSync {
                assertTrue(registry.dispatchResult(code, Activity.RESULT_OK, Intent().setData(uri)))
            }
        }

        suspend fun until(condition: () -> Boolean) =
            withTimeout(15_000) { while (!condition()) delay(25) }

        try {
            ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                lateinit var vm: ProjectsViewModel
                lateinit var pick: (String) -> Unit

                fun attach() {
                    scenario.onActivity { activity ->
                        val owner =
                            ViewModelProvider(
                                activity,
                                viewModelFactory {
                                    initializer { PrivateFeatureSessionStore(connection.sessions) }
                                },
                            )[PrivateFeatureSessionStore::class.java]
                        val scope = privateFeatureScope(connection.sessions.state.value)
                        val retained = requireNotNull(owner.owner(activity, scope))
                        vm =
                            ViewModelProvider(
                                retained,
                                viewModelFactory { initializer { ProjectsViewModel(delayedDownload) } },
                            )[ProjectsViewModel::class.java]
                        activity.setContent {
                            CompositionLocalProvider(
                                LocalActivityResultRegistryOwner provides launcherOwner
                            ) {
                                val picker = projectFilePicker(vm)
                                val saver = projectFileSaver(vm)
                                SideEffect { pick = picker }
                                ProjectsScreen(vm, {}, picker, saver)
                            }
                        }
                    }
                    instrumentation.waitForIdleSync()
                }
                attach()
                until { vm.state.value.projects.any { it.id == second.id } && !vm.state.value.busy }
                val originalModel = vm
                instrumentation.runOnMainSync {
                    pick(first.id)
                    vm.select(second.id)
                }
                until { vm.state.value.current?.id == second.id && !vm.state.value.busy }
                assertSame(ProjectSection.CHATS, vm.state.value.section)
                instrumentation.runOnMainSync { vm.selectSection(ProjectSection.KNOWLEDGE) }
                until { vm.state.value.section == ProjectSection.KNOWLEDGE && !vm.state.value.busy }
                scenario.recreate()
                attach()
                assertSame(originalModel, vm)
                assertSame(ProjectSection.KNOWLEDGE, vm.state.value.section)
                deliver(original)
                withTimeout(15_000) { while (repository.documents(first.id).isEmpty()) delay(50) }
                assertTrue(vm.state.value.documents.isEmpty())
                assertTrue(repository.documents(second.id).isEmpty())

                val document = repository.documents(first.id).single()
                instrumentation.runOnMainSync { vm.downloadOriginal(document.id, "export.txt") }
                until { downloadStarted.isCompleted }
                scenario.recreate()
                attach()
                releaseDownload.complete(Unit)
                until { exports.get() == 1 }
                scenario.recreate()
                attach()
                deliver(output)
                until { output.readBytes().contentEquals(bytes) }
                assertEquals(1, exports.get())

                instrumentation.runOnMainSync { pick(second.id) }
                connection.sessions.cancelAuthorization()
                until { vm.pendingUploadProject == null && vm.state.value.projects.isEmpty() }
                assertNull(vm.pendingExport)
                assertFalse(
                    runCatching { repository.list() }
                        .onFailure { assertTrue(it is IOException) }
                        .isSuccess
                )
            }
        } finally {
            original.delete()
            output.delete()
            connection.close()
        }
    }
}
