package com.gaiaframework.gaia

import androidx.navigation3.runtime.NavKey
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.SavedImageReference
import com.gaiaframework.gaia.core.ui.NavigationGuard
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GaiaNavigationTest {
    @Test
    fun deskCannotOpenAnotherChatBehindAnImageDraft() {
        var destination: GaiaRoute? = null
        val navigation = NavigationGuard { destination = (it as GaiaNavigationRequest.Destination).route }
        val draft = "draft" to SavedImageReference("image", "https://example.invalid/image")
        assertNull(navigation.deskChatAction(draft))
        assertNull(destination)
        requireNotNull(navigation.deskChatAction(null))("Mail starter")
        assertEquals("Mail starter", (destination as GaiaRoute.Chat).deskPrompt)
    }

    @Test
    fun deskMemoryChoiceCannotBeRestoredOrSuppliedByLinks() {
        val route = GaiaRoute.Chat("chat/new", 42, deskPrompt = "Help me with my email")
        val saved = Json.encodeToString(GaiaRoute.Chat.serializer(), route)
        assertEquals(GaiaRoute.Chat("chat/new", 42), Json.decodeFromString(GaiaRoute.Chat.serializer(), saved))
        val link = nativeActionRoute("chat/new?prompt=Hello&deskPrompt=mail&fresh=false") as GaiaRoute.Chat
        assertNull(link.deskPrompt)
    }

    @Test
    fun activityPreservesExactInsightScopeWithoutAddingAnExternalLink() {
        val request = "activity-insights/work/atlas/item/note"
        val detail = GaiaRoute.Insights(id = "note", projectId = "work", assistantId = "atlas")
        assertEquals(detail, nativeActionRoute(request))
        assertEquals(detail.copy(id = null), nativeActionRoute("activity-insights/work/atlas/home"))
        assertEquals(GaiaRoute.Insights(settings = true), nativeActionRoute("activity-insights///settings"))
        assertEquals(GaiaRoute.More, nativeActionRoute("activity-insights/work/atlas/item/a%2Fb"))
        assertEquals(GaiaRoute.More, nativeGaiaRoute(request))
    }

    @Test
    fun identityNavigationPreservesActorAndProject() {
        assertEquals(GaiaRoute.Identity(), nativeActionRoute(identityPath(null, null)))
        assertEquals(GaiaRoute.Identity("atlas"), nativeActionRoute(identityPath("atlas", null)))
        assertEquals(GaiaRoute.Identity(null, "project"), nativeActionRoute(identityPath(null, "project")))
        assertEquals(GaiaRoute.Identity("atlas", "project"), nativeActionRoute(identityPath("atlas", "project")))
        assertEquals(GaiaRoute.More, nativeGaiaRoute("identity/atlas/project/extra/segment"))
    }

    @Test
    fun repeatedWorkflowNotificationsRefreshTheSameExecution() {
        val first = nativeDeepLinkRoute("workflow-executions/run-7", 3)
        val repeated = nativeDeepLinkRoute("workflow-executions/run-7", 4)
        assertEquals(GaiaRoute.Workflows("run-7", 3), first)
        assertEquals(GaiaRoute.Workflows("run-7", 4), repeated)
        assertEquals(GaiaRoute.More, nativeGaiaRoute("workflow-executions/run-7/another"))
    }

    @Test
    fun workflowExecutionLinksRemainInsideTheirTrustedOrigin() {
        val path = "workflow-executions/b0a7ce08-a93a-4dee-9de2-b88adc4b22e2"
        val origin = "https://chat.example.test"
        val expected = GaiaRoute.Workflows(path.substringAfter('/'))
        assertEquals(expected, nativeGaiaRoute(path))
        assertEquals(expected, trustedGaiaWebRoute("$origin/$path", origin))
        assertNull(trustedGaiaWebRoute("https://other.example.test/$path", origin))
        assertEquals(GaiaRoute.More, nativeGaiaRoute("$path/elsewhere"))
    }

    @Test fun confirmedBackAtRootUsesHostFallbackAndDetailBackOnlyPops() {
        var rootBacks = 0
        val stack: MutableList<NavKey> = mutableListOf(GaiaRoute.Settings)
        stack.popDestination { rootBacks++ }
        assertEquals(1, rootBacks)
        assertEquals(listOf(GaiaRoute.Settings), stack)
        stack.add(GaiaRoute.Account())
        stack.popDestination { rootBacks++ }
        assertEquals(1, rootBacks)
        assertEquals(listOf(GaiaRoute.Settings), stack)
    }

    @Test
    fun explicitNewChatActionsGetFreshGenerationsWhileSavedDestinationsStayStable() {
        val request = "chat/new?assistantId=assistant"
        assertEquals(GaiaRoute.Chat(request, 1), nativeActionRoute(request, 1))
        assertEquals(GaiaRoute.Chat(request, 2), nativeActionRoute(request, 2))
        assertEquals(nativeActionRoute("chat/saved", 1), nativeActionRoute("chat/saved", 2))
    }

    @Test
    fun popDestinationKeepsRoot() {
        val backStack: MutableList<NavKey> = mutableListOf(GaiaRoute.Home)

        backStack.popDestination()

        assertEquals(listOf(GaiaRoute.Home), backStack)
    }

    @Test
    fun navigateToReusesExistingDestination() {
        val backStack: MutableList<NavKey> =
            mutableListOf(GaiaRoute.More, GaiaRoute.Settings, GaiaRoute.Account())

        backStack.navigateTo(GaiaRoute.Settings)

        assertEquals(listOf(GaiaRoute.More, GaiaRoute.Settings), backStack)
    }

    @Test
    fun replacingTopLevelDestinationClearsDetails() {
        val backStack: MutableList<NavKey> = mutableListOf(GaiaRoute.Chats, GaiaRoute.Chat("chat/42"))

        backStack.replaceWith(GaiaRoute.Voice)

        assertEquals(listOf(GaiaRoute.Voice), backStack)
    }

    @Test
    fun repeatedCompanionRestoresReopenTheChatWithoutStackingDuplicates() {
        val stack: MutableList<NavKey> = mutableListOf(GaiaRoute.Chats)
        stack.restoreChat("chat/42", generation = 1)
        stack.restoreChat("chat/42", generation = 2)
        assertEquals(listOf(GaiaRoute.Chats, GaiaRoute.Chat("chat/42", 2)), stack)
        stack.add(GaiaRoute.Settings)
        stack.restoreChat("chat/42", generation = 3)
        assertEquals(listOf(GaiaRoute.Chats, GaiaRoute.Chat("chat/42", 3)), stack)
        stack.restoreChat("chat/43", generation = 4)
        assertEquals(listOf(GaiaRoute.Chats, GaiaRoute.Chat("chat/42", 3), GaiaRoute.Chat("chat/43", 4)), stack)
    }

    @Test
    fun repeatedChatDeepLinksRetainTheirRequestGeneration() {
        val first = nativeDeepLinkRoute("chat/camera", generation = 1)
        val second = nativeDeepLinkRoute("chat/camera", generation = 2)

        assertEquals(GaiaRoute.Chat("chat/camera", 1), first)
        assertEquals(GaiaRoute.Chat("chat/camera", 2), second)
    }

    @Test
    fun repeatedWatcherNotificationsReopenTheRequestedReceipt() {
        val id = "inventory.pi:bench"
        val route = "watchers?watcher=$id"

        assertEquals(GaiaRoute.Watchers(id, 1), nativeDeepLinkRoute(route, generation = 1))
        assertEquals(GaiaRoute.Watchers(id, 2), nativeDeepLinkRoute(route, generation = 2))
        assertEquals(GaiaRoute.Watchers(), nativeDeepLinkRoute("watchers", generation = 3))
    }

    @Test
    fun initialDeepLinkIsNotAppliedTwiceButAReplacementIsApplied() {
        assertEquals(false, shouldApplyDeepLink(initialGeneration = 41, requestGeneration = 41))
        assertEquals(true, shouldApplyDeepLink(initialGeneration = 41, requestGeneration = 42))
        assertEquals(true, shouldApplyDeepLink(initialGeneration = null, requestGeneration = 1))
    }

    @Test
    fun everyProductDestinationResolvesToNativeRoute() {
        val expected =
            mapOf(
                "home" to GaiaRoute.Home,
                "chats" to GaiaRoute.Chats,
                "voice" to GaiaRoute.Voice,
                "create" to GaiaRoute.Create,
                "assistants" to GaiaRoute.Assistants,
                "prompts" to GaiaRoute.Prompts,
                "speech" to GaiaRoute.Speech,
                "media" to GaiaRoute.Media,
                "notifications" to GaiaRoute.Notifications,
                "integrations" to GaiaRoute.Integrations(),
                "devices" to GaiaRoute.Devices,
                "memory" to GaiaRoute.Memory,
                "account" to GaiaRoute.Account(),
                "settings" to GaiaRoute.Settings,
            )

        expected.forEach { (request, route) -> assertEquals(request, route, nativeGaiaRoute(request)) }
    }

    @Test
    fun trustedGaiaWebFeatureLinksRemainInsideNativeComposeNavigation() {
        val base = "https://chat.gaiaframework.com/"

        assertEquals(GaiaRoute.Watchers("watch-42"), trustedGaiaWebRoute("${base}watchers?watcher=watch-42", base))
        assertEquals(GaiaRoute.Memory, trustedGaiaWebRoute("${base}memory", base))
        assertEquals(GaiaRoute.Memory, trustedGaiaWebRoute("$base#settings/memory", base))
        assertEquals(GaiaRoute.Account(), trustedGaiaWebRoute("$base#settings/linked-accounts", base))
        assertEquals(GaiaRoute.Integrations(), trustedGaiaWebRoute("$base#settings/integrations", base))
        assertEquals(GaiaRoute.Settings, trustedGaiaWebRoute("${base}settings?section=profile", base))
        assertEquals(GaiaRoute.Media, trustedGaiaWebRoute("${base}library?sort=newest", base))
        assertEquals(GaiaRoute.MediaItem("music-1"), trustedGaiaWebRoute(base + "library?music=music-1", base))
        assertEquals(GaiaRoute.MediaItem("v-123"), trustedGaiaWebRoute(base + "library?video=v-123", base))
        assertEquals(GaiaRoute.Voice, trustedGaiaWebRoute("${base}translation", base))
        assertEquals(
            GaiaRoute.Chat("chat/conversation-42?message=latest"),
            trustedGaiaWebRoute("${base}conversations/conversation-42?message=latest", base),
        )
    }

    @Test
    fun selfHostedChatLinksFollowTheSelectedWebsiteAndPort() {
        val selected = "https://gaia.example.test:8443/"

        val config =
            EnvironmentConfiguration(
                name = "selfHosted",
                apiBaseUrl = "https://api.example.test/api/v1/",
                webBaseUrl = selected,
                oauthClientId = "gaia-android",
                oauthCallbackUrl = "",
                accountAccessCallbackUrl = "",
                integrationCallbackUrl = "",
                confirmedIssuer = "https://api.example.test",
            )
        val server = AppServer(config, { null }) {}

        assertEquals("gaia.example.test:8443", server.label)
        assertEquals(GaiaRoute.Settings, server.chatRoute("${selected}settings"))
        assertEquals(GaiaRoute.Chat("chat/qa"), server.chatRoute("${selected}conversations/qa"))
        assertNull(server.chatRoute("https://gaia.example.test/settings"))
        assertNull(server.chatRoute("https://connect.gaiaframework.com/settings"))
    }

    @Test
    fun untrustedAndHostedOnlyWebLinksNeverMasqueradeAsNativeFeatureRoutes() {
        val base = "https://chat.gaiaframework.com/"

        assertNull(trustedGaiaWebRoute("https://evil.example/memory", base))
        assertNull(trustedGaiaWebRoute("http://chat.gaiaframework.com/memory", base))
        assertNull(trustedGaiaWebRoute("https://chat.gaiaframework.com:444/memory", base))
        assertNull(trustedGaiaWebRoute("https://chat.gaiaframework.com/login", base))
        assertNull(trustedGaiaWebRoute("https://chat.gaiaframework.com/memory#spoofed", base))
        assertNull(trustedGaiaWebRoute("$base#settings/not-a-real-section", base))
    }
}
