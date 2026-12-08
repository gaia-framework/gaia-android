package com.gaiaframework.gaia

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkConnectedDeviceRepository
import com.gaiaframework.gaia.core.data.features.NetworkImageCatalogRepository
import com.gaiaframework.gaia.core.data.features.NetworkWatcherRepository
import com.gaiaframework.gaia.core.data.features.NetworkWorkflowRepository
import com.gaiaframework.gaia.core.network.ConnectedDeviceApi
import com.gaiaframework.gaia.core.network.ImageCatalogApi
import com.gaiaframework.gaia.core.network.WatcherApi
import com.gaiaframework.gaia.core.network.WorkflowApi
import com.gaiaframework.gaia.feature.tasks.WatchersScreen
import com.gaiaframework.gaia.feature.tasks.WatchersViewModel
import com.gaiaframework.gaia.feature.tasks.WorkflowsScreen
import com.gaiaframework.gaia.feature.tasks.WorkflowsViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test

class WorkflowWatcherOriginAcceptanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun originatingCheckLoadsItsRetainedReceipt() {
        val args = InstrumentationRegistry.getArguments()
        val bridge = args.getString("workflowBridge")
        val executionId = args.getString("workflowWatcherExecution")
        assumeNotNull(bridge, executionId)
        val connection = runBlocking { NativeAcceptanceConnection.create(requireNotNull(bridge)) }
        try {
            val repo = NetworkWorkflowRepository(connection.retrofit.create(WorkflowApi::class.java))
            val execution = runBlocking { repo.execution(requireNotNull(executionId)) }
            val origin = requireNotNull(execution.binding)
            val checkId = requireNotNull(origin.watcherCheckId)
            val watcherRepo = NetworkWatcherRepository(connection.retrofit.create(WatcherApi::class.java))
            val check = runBlocking { watcherRepo.check(origin.sourceId, checkId) }
            assertEquals(checkId, check.id)
            val workflows = compose.runOnUiThread { WorkflowsViewModel(repo, connection.runRepository()) }
            val watchers =
                compose.runOnUiThread {
                    WatchersViewModel(
                        watcherRepo,
                        NetworkImageCatalogRepository(connection.retrofit.create(ImageCatalogApi::class.java)),
                        NetworkConnectedDeviceRepository(connection.retrofit.create(ConnectedDeviceApi::class.java)),
                    )
                }
            compose.setContent {
                var route by remember { mutableStateOf<GaiaRoute>(GaiaRoute.Workflows(execution.id)) }
                val open: (String) -> Unit = { route = nativeGaiaRoute(it) }
                MaterialTheme {
                    val destination = route
                    if (destination is GaiaRoute.Watchers) {
                        WatchersScreen(watchers, open, destination.id, destination.checkId)
                    } else {
                        WorkflowsScreen(workflows, execution.id, open, {}, {})
                    }
                }
            }
            compose.waitUntil(60_000) {
                workflows.state.value.run
                    ?.id == execution.id
            }
            compose.onNodeWithText("Open originating Watcher check").performScrollTo().performClick()
            compose.waitUntil(30_000) {
                compose
                    .onAllNodes(
                        androidx.compose.ui.test
                            .hasText(checkId),
                    ).fetchSemanticsNodes()
                    .isNotEmpty()
            }
            val evidence = requireNotNull(check.summary)
            compose.waitUntil(30_000) {
                compose
                    .onAllNodes(
                        androidx.compose.ui.test
                            .hasText(evidence),
                    ).fetchSemanticsNodes()
                    .isNotEmpty()
            }
            captureWorkflowEvidence("workflowOriginScreenshot")
            compose.onNodeWithText("Open Watcher history").performClick()
            compose.waitUntil(30_000) {
                watchers.state.value.selected
                    ?.id == origin.sourceId
            }
        } finally {
            connection.close()
        }
    }
}
