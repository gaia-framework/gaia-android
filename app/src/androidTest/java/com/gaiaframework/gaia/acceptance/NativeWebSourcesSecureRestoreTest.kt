package com.gaiaframework.gaia

import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.os.Process
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.data.chat.NetworkConversationRepository
import com.gaiaframework.gaia.core.data.security.AndroidKeystoreCipher
import com.gaiaframework.gaia.core.data.store.ProtoSecureSessionStore
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.StoredRefreshCredential
import com.gaiaframework.gaia.core.network.AssistantApi
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.auth.NetworkOAuthGateway
import com.gaiaframework.gaia.core.network.auth.OAuthApi
import com.gaiaframework.gaia.core.ui.MessageSourcesMenu
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Two separate host-orchestrated processes; restore never receives bridge access or credentials. */
class NativeWebSourcesSecureRestoreTest {
    @get:Rule val compose = createAndroidComposeRule<NativeWebSourcesFixtureActivity>()

    @Test
    fun encryptedRefreshAndSavedSourcesAcrossProcessDeath() {
        val arguments = InstrumentationRegistry.getArguments()
        val phase = arguments.getString("nativeWebSourcesSecurePhase")
        assumeTrue("Explicit disposable secure-session qualification only", phase in listOf("seed", "restore"))

        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        check(context.packageName == "com.gaiaframework.gaia.debug")

        val isolated = AcceptanceStoreContext(context)
        val marker = File(isolated.filesDir, "qualification.json")
        val base = checkNotNull(arguments.getString("nativeWebSourcesApi"))

        require(URI(base).host == "127.0.0.1" && URI(base).port == 55575 && URI(base).path == "/api/v1/")

        val conversationId = checkNotNull(arguments.getString("nativeWebSourcesConversation"))
        val messageId = checkNotNull(arguments.getString("nativeWebSourcesMessage"))
        val refreshRequests = AtomicInteger()
        val bare =
            OkHttpClient
                .Builder()
                .retryOnConnectionFailure(false)
                .callTimeout(20, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    if (chain.request().url.encodedPath == "/api/v1/oauth/token") refreshRequests.incrementAndGet()
                    chain.proceed(
                        chain
                            .request()
                            .newBuilder()
                            .header("Connection", "close")
                            .build(),
                    )
                }.build()
        var authenticated: OkHttpClient? = null

        try {
            runBlocking {
                val configuration =
                    EnvironmentConfiguration(
                        "isolated-acceptance",
                        base,
                        base,
                        "gaia-android",
                        "https://chat.gaiaframework.com/oauth/native/android/callback",
                        "",
                        "",
                    )
                val secureStore = ProtoSecureSessionStore(isolated, AndroidKeystoreCipher(), configuration)

                if (phase == "seed") {
                    val bridge = checkNotNull(arguments.getString("nativeWebSourcesBridge"))
                    require(URI(bridge).host == "127.0.0.1" && URI(bridge).port == 55576)
                    val seed =
                        withContext(Dispatchers.IO) {
                            bare.newCall(Request.Builder().url("$bridge/session").build()).execute().use { response ->
                                check(response.isSuccessful) { "Generated PKCE grant unavailable" }
                                JSONObject(response.body.string())
                            }
                        }

                    check(seed.getString("apiBaseUrl") == base && seed.getString("clientId") == "gaia-android")

                    secureStore.writeRefreshCredential(
                        StoredRefreshCredential(seed.getString("refreshToken"), Instant.now().epochSecond + 3600),
                    )
                } else {
                    check(!arguments.containsKey("nativeWebSourcesBridge")) { "Restore must not receive bridge access" }
                    val previous = JSONObject(marker.readText())
                    assertEquals(arguments.getString("nativeWebSourcesPreviousPid")?.toInt(), previous.getInt("pid"))
                    assertNotEquals("Must run in a new OS process", previous.getInt("pid"), Process.myPid())
                    assertEquals(conversationId, previous.getString("conversationId"))
                    assertEquals(messageId, previous.getString("messageId"))
                }

                val before = checkNotNull(secureStore.readRefreshCredential()) { "Persisted encrypted refresh credential is required" }
                val json = Json { ignoreUnknownKeys = true }

                fun retrofit(client: OkHttpClient) =
                    Retrofit
                        .Builder()
                        .baseUrl(base)
                        .client(client)
                        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                        .build()

                val sessions = SessionManager(configuration, NetworkOAuthGateway(retrofit(bare).create(OAuthApi::class.java)), secureStore)

                sessions.restore()

                assertTrue("Persisted credential must refresh successfully", sessions.state.value is AuthSessionState.SignedIn)
                assertEquals("Exactly one real refresh, no retry or code exchange", 1, refreshRequests.get())
                val after = checkNotNull(secureStore.readRefreshCredential())
                assertTrue("Refresh must rotate the persisted credential", before.refreshToken != after.refreshToken)
                assertTrue(after.absoluteExpiresAtEpochSeconds > Instant.now().epochSecond)
                val stored = File(isolated.filesDir, "datastore/gaia_state.pb").readBytes().toString(Charsets.ISO_8859_1)
                assertFalse("Refresh credential must be encrypted at rest", stored.contains(after.refreshToken))
                assertFalse("Access token must remain memory only", stored.contains(checkNotNull(sessions.accessToken())))

                val client =
                    bare
                        .newBuilder()
                        .addInterceptor { chain ->
                            val token = runBlocking { sessions.accessToken() }
                            chain.proceed(
                                chain
                                    .request()
                                    .newBuilder()
                                    .header("Authorization", "Bearer $token")
                                    .build(),
                            )
                        }.build()
                authenticated = client
                val transport = retrofit(client)
                val conversations =
                    NetworkConversationRepository(
                        transport.create(GaiaApi::class.java),
                        transport.create(AssistantApi::class.java),
                    )
                val message = conversations.messages(conversationId).single { it.id == messageId }
                val sources = checkNotNull(message.webSources)
                assertEquals(1, sources.version)
                assertTrue(sources.entries.isNotEmpty())
                assertTrue(sources.entries.any { it.citedInAnswer })

                val sourceHash = sha256(sources.toString())
                val sessionId = (sessions.state.value as AuthSessionState.SignedIn).authorizationSessionId

                assertTrue("A real authorization session identity is required", sessionId.isNotBlank())

                if (phase == "seed") {
                    // Only bounded qualification metadata; no token, answer or source content cache.
                    marker.writeText(
                        JSONObject()
                            .put("pid", Process.myPid())
                            .put("conversationId", conversationId)
                            .put("messageId", messageId)
                            .put("sourceHash", sourceHash)
                            .put("sessionId", sessionId)
                            .toString(),
                    )
                } else {
                    val previous = JSONObject(marker.readText())
                    assertEquals("Same complete source metadata after OS death", previous.getString("sourceHash"), sourceHash)
                    assertEquals("Same authorization session, not fresh login", previous.getString("sessionId"), sessionId)
                }

                NativeWebSourcesFixtureActivity.content = { MaterialTheme { MessageSourcesMenu(sources) } }
            }

            compose.onNodeWithTag("web-sources-shortcut").performClick()
            compose.onAllNodesWithText("Cited in answer").onFirst().assertIsDisplayed()
            instrumentation.sendStatus(
                2,
                Bundle().apply {
                    putString("nativeSecurePhase", phase)
                    putInt("nativeSecurePid", Process.myPid())
                    putBoolean("nativeSecureRefreshRotated", true)
                    putBoolean("nativeSecureSourcesDisplayed", true)
                },
            )

            if (arguments.getString("nativeWebSourcesAwaitForceStop") == "true") {
                check(phase == "seed") { "Only the seed process may wait for host termination" }

                // Readiness was reported only after every seed assertion and actual sheet input.
                // The host stops the bridge, verifies this PID, then terminates this process.
                Thread.sleep(45_000)
                error("Host did not force-stop the dedicated seed process within 45 seconds")
            }
        } finally {
            NativeWebSourcesFixtureActivity.content = null
            authenticated?.dispatcher?.cancelAll()
            authenticated?.connectionPool?.evictAll()
            bare.dispatcher.cancelAll()
            bare.connectionPool.evictAll()
        }
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Exact production adapter/cipher, separated from the default app DataStore and its active instance. */
    private class AcceptanceStoreContext(
        base: Context,
    ) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this

        override fun getFilesDir(): File = File(baseContext.filesDir, "native-web-sources-secure-acceptance").apply { mkdirs() }
    }
}
