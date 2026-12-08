package com.gaiaframework.gaia

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.gaiaframework.gaia.core.data.features.NetworkNotificationRepository
import com.gaiaframework.gaia.core.data.features.NetworkWorkflowRepository
import com.gaiaframework.gaia.core.network.NotificationApi
import com.gaiaframework.gaia.core.network.WorkflowApi
import com.gaiaframework.gaia.core.notifications.NotificationDeepLink
import com.gaiaframework.gaia.core.notifications.postGaiaNotification
import com.gaiaframework.gaia.feature.tasks.WorkflowsScreen
import com.gaiaframework.gaia.feature.tasks.WorkflowsViewModel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class WorkflowNotificationAcceptanceTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val offline = AtomicBoolean(false)
    private val selectedGeneration =
        java.util.concurrent.atomic
            .AtomicLong()

    @Test fun osNotificationOpensExactRunAfterBackgroundAndReconnection() {
        val bridge = InstrumentationRegistry.getArguments().getString("workflowBridge")
        assumeNotNull(bridge)
        val connection = runBlocking { NativeAcceptanceConnection.create(checkNotNull(bridge)) }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val id = UUID.randomUUID().toString()
        val activity = compose.activity
        val launcher = Intent(activity.intent)
        try {
            val api = connection.retrofit.create(WorkflowApi::class.java)
            val repository = NetworkWorkflowRepository(api)
            val run =
                runBlocking {
                    val graph =
                        Json
                            .parseToJsonElement(
                                """{"schemaVersion":1,"entry":"done","nodes":[{"id":"done","kind":"output","value":{"from":"input"}}],"edges":[]}""",
                            ).jsonObject
                    val workflow = repository.create("Android notification " + id.take(8), graph)
                    val version = repository.publish(workflow.id, workflow.revision, id + "-publish")
                    repository.start(workflow.id, version, JsonObject(emptyMap()), "native", id + "-start")
                }
            val model = installShell(connection)
            if (Build.VERSION.SDK_INT >= 33) {
                instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
            }
            val device = UiDevice.getInstance(instrumentation)
            device.pressHome()
            offline.set(true)
            val destination = NotificationDeepLink.resolve("/workflow-executions/" + run.id, id)
            tapNotification(context, device, id, "Workflow ready " + id.take(6), destination)
            compose.waitUntil(35_000) { model.state.value.retryReads }
            offline.set(false)
            compose.onNodeWithText("Reconnect to workflows").performScrollTo().performClick()
            compose.waitUntil(45_000) {
                model.state.value.run
                    ?.id == run.id &&
                    model.state.value.run
                        ?.status == "completed"
            }
            val generation = selectedGeneration.get()
            device.pressHome()
            tapNotification(context, device, id, "Workflow reopened " + id.take(6), destination)
            compose.waitUntil(35_000) { selectedGeneration.get() > generation && !model.state.value.busy }
            assertEquals(1, runBlocking { repository.executions(run.workflowId).size })
            assertEquals(
                run.id,
                model.state.value.run
                    ?.id,
            )
            validateMalformedLinks(context, device, id)
        } finally {
            // ActivityScenario identifies its activity by the launch Intent. MainActivity updates that
            // Intent on native notification taps, so restore the test rule's launcher before teardown.
            instrumentation.runOnMainSync { activity.intent = launcher }
            val handset = UiDevice.getInstance(instrumentation)
            handset.pressHome()
            context.startActivity(Intent(launcher).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            handset.waitForIdle()
            context.getSystemService(NotificationManager::class.java).cancel(id.hashCode())
            connection.close()
        }
    }

    private fun installShell(connection: NativeAcceptanceConnection): WorkflowsViewModel {
        val appClient =
            connection.client
                .newBuilder()
                .addNetworkInterceptor { chain ->
                    if (offline.get()) {
                        chain.connection()?.socket()?.close()
                        throw IOException("Test connection interrupted")
                    }
                    chain.proceed(chain.request())
                }.build()
        val retrofit =
            connection.retrofit
                .newBuilder()
                .client(appClient)
                .build()
        val model =
            compose.runOnUiThread {
                WorkflowsViewModel(NetworkWorkflowRepository(retrofit.create(WorkflowApi::class.java)), connection.runRepository())
            }
        compose.activityRule.scenario.onActivity { activity ->
            activity.sessions = connection.sessions
            activity.configuration = connection.configuration
            activity.notifications = NetworkNotificationRepository(connection.retrofit.create(NotificationApi::class.java))
            activity.setContent {
                MaterialTheme {
                    val current by activity.incomingLinks.collectAsState()
                    SignedInShell(current, activity::consumeDeepLink) { route, _, _ ->
                        when (route) {
                            is GaiaRoute.Workflows -> {
                                androidx.compose.runtime.SideEffect { selectedGeneration.set(route.requestGeneration) }
                                androidx.compose.runtime.key(
                                    route.requestGeneration,
                                ) { WorkflowsScreen(model, route.executionId, {}, {}, {}) }
                            }
                            GaiaRoute.Notifications -> Text("Notification inbox")
                            else -> Text("Signed-in test home")
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Signed-in test home").assertExists()
        return model
    }

    private fun tapNotification(
        context: Context,
        device: UiDevice,
        id: String,
        title: String,
        destination: Uri,
    ) {
        context.postGaiaNotification(id, title, "Open execution", destination)
        assertTrue(device.openNotification())
        val entry =
            requireNotNull(device.wait(Until.findObject(By.text(title)), 12_000)) { "Android did not display the workflow notification" }
        entry.click()
    }

    private fun validateMalformedLinks(
        context: Context,
        device: UiDevice,
        id: String,
    ) {
        for (href in listOf(
            "https://untrusted.example/workflow-executions/other",
            "/workflow-executions/ok/extra",
            "/workflow-executions/archived/conversations/review",
            "gaia://workflow-executions/%2E%2E",
        )) {
            assertNull(NotificationDeepLink.workflowExecutionId(Uri.parse(href)))
            assertNull(NotificationDeepLink.conversationId(href))
            assertEquals("notifications", NotificationDeepLink.resolve(href, id).host)
        }
        assertEquals(
            "own",
            NotificationDeepLink.workflowExecutionId(Uri.parse("https://gaia.example/workflow-executions/own"), "https://gaia.example"),
        )
        assertNull(
            NotificationDeepLink.workflowExecutionId(Uri.parse("https://gaia.example:444/workflow-executions/own"), "https://gaia.example"),
        )
        device.pressHome()
        tapNotification(context, device, id, "Workflow inbox " + id.take(6), NotificationDeepLink.resolve("/workflow-executions/a/b", id))
        compose.onNodeWithText("Notification inbox").assertExists()
    }
}
