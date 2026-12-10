package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.AssistantToolDto
import com.gaiaframework.gaia.core.network.dto.CreateAssistantDto
import com.gaiaframework.gaia.core.network.dto.CreateConversationDto
import com.gaiaframework.gaia.core.network.dto.DeviceRuleEffectDto
import com.gaiaframework.gaia.core.network.dto.GoogleNativeIdentityLinkDto
import com.gaiaframework.gaia.core.network.dto.NativeIntegrationFlowDto
import com.gaiaframework.gaia.core.network.dto.RegisterPushEndpointDto
import com.gaiaframework.gaia.core.network.dto.SaveDeviceEventRuleDto
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class FeatureApiContractTest {
    private lateinit var server: MockWebServer
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun freshChatContract() =
        runBlocking {
            val live = System.getenv("GAIA_MEMORY_FIXTURE_API")
            val client =
                if (live == null) {
                    enqueue("""{"fresh":false}""")
                    enqueue("""{"fresh":true}""")
                    enqueue("""{"fresh":true}""")
                    enqueue("""{"fresh":false}""")
                    api<MemoryApi>()
                } else {
                    check(java.net.URI(live).host == "127.0.0.1")
                    val token = requireNotNull(System.getenv("GAIA_MEMORY_FIXTURE_TOKEN"))
                    Retrofit
                        .Builder()
                        .baseUrl(live.trimEnd('/') + "/")
                        .client(
                            OkHttpClient
                                .Builder()
                                .addInterceptor { chain ->
                                    chain.proceed(
                                        chain
                                            .request()
                                            .newBuilder()
                                            .header("Authorization", "Bearer $token")
                                            .build(),
                                    )
                                }.build(),
                        ).addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                        .build()
                        .create(MemoryApi::class.java)
                }
            val initial = client.chatDefault().fresh
            try {
                assertEquals(
                    !initial,
                    client
                        .setChatDefault(
                            com.gaiaframework.gaia.core.network.dto
                                .FreshChatDto(!initial),
                        ).fresh,
                )
                assertEquals(!initial, client.chatDefault().fresh)
            } finally {
                client.setChatDefault(
                    com.gaiaframework.gaia.core.network.dto
                        .FreshChatDto(initial),
                )
            }
            if (live == null) {
                assertEquals("/v1/memories/chat-default", server.takeRequest().path)
                assertEquals("""{"fresh":true}""", server.takeRequest().body.readUtf8())
            }
        }

    @Test fun organizeScopes() =
        runBlocking {
            val live = System.getenv("GAIA_MEMORY_FIXTURE_API")
            val project = System.getenv("GAIA_MEMORY_FIXTURE_PROJECT") ?: "c8a84dd8-b00a-4888-9f0c-49a34abb6bf9"
            val client =
                if (live == null) {
                    repeat(2) { enqueue("""{"queued":2}""") }
                    api<MemoryApi>()
                } else {
                    check(java.net.URI(live).host == "127.0.0.1")
                    val token = requireNotNull(System.getenv("GAIA_MEMORY_FIXTURE_TOKEN"))
                    Retrofit
                        .Builder()
                        .baseUrl(live.trimEnd('/') + "/")
                        .client(
                            OkHttpClient
                                .Builder()
                                .addInterceptor { chain ->
                                    chain.proceed(
                                        chain
                                            .request()
                                            .newBuilder()
                                            .header("Authorization", "Bearer $token")
                                            .build(),
                                    )
                                }.build(),
                        ).addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                        .build()
                        .create(MemoryApi::class.java)
                }
            for (scope in listOf(null, project)) {
                val body =
                    kotlinx.serialization.json.buildJsonObject {
                        put("projectId", scope?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull)
                    }
                assertTrue(client.organize(body).queued >= 0)
                if (live == null) {
                    val request = server.takeRequest()
                    assertEquals("/v1/memories/organize", request.path)
                    assertEquals("POST", request.method)
                    assertEquals(body, json.parseToJsonElement(request.body.readUtf8()))
                }
            }
        }

    @Test fun memoryLearningContract() =
        runBlocking {
            val live = System.getenv("GAIA_MEMORY_FIXTURE_API")
            val client =
                if (live == null) {
                    enqueue("""{"enabled":true,"available":true}""")
                    enqueue(
                        """{"memories":[{"id":"procedure","kind":"procedural","state":"verified","quote":"Fixed staging.","verification":"TLS passed.","conversationId":"c","messageId":"m","projectId":null,"observedAt":1,"pinned":false,"basis":"owner_statement","actions":[]}]}""",
                    )
                    enqueue("""{"id":"procedure"}""")
                    api<MemoryApi>()
                } else {
                    check(java.net.URI(live).host == "127.0.0.1")
                    val token = requireNotNull(System.getenv("GAIA_MEMORY_FIXTURE_TOKEN"))
                    Retrofit
                        .Builder()
                        .baseUrl(live.trimEnd('/') + "/")
                        .client(
                            OkHttpClient
                                .Builder()
                                .addInterceptor { chain ->
                                    chain.proceed(
                                        chain
                                            .request()
                                            .newBuilder()
                                            .header("Authorization", "Bearer $token")
                                            .build(),
                                    )
                                }.build(),
                        ).addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                        .build()
                        .create(MemoryApi::class.java)
                }
            assertTrue(client.learningPreference().enabled)
            val item = client.learnedMemories().memories.first { it.kind == "procedural" && it.supersededAt == null }
            assertTrue(item.verification.isNotBlank())
            val result =
                client.changeLearned(
                    item.id,
                    com.gaiaframework.gaia.core.network.dto
                        .LearnedChangeDto(pinned = false),
                )
            assertEquals(item.id, result.id)
            if (live == null) {
                assertEquals("/v1/memories/learning", server.takeRequest().path)
                assertEquals("/v1/memories/learned", server.takeRequest().path)
                val edit = server.takeRequest()
                assertEquals("PATCH", edit.method)
                assertEquals("""{"pinned":false}""", edit.body.readUtf8())
            } else {
                assertFalse(
                    client
                        .learnedMemories()
                        .memories
                        .first { it.id == item.id }
                        .pinned,
                )
            }
        }

    @Test fun `assistant list preserves unset and empty tool policies`() =
        runBlocking {
            enqueue(
                """{"assistants":[{"id":"a","name":"A","tools":null},
                    {"id":"b","name":"B","tools":[],"voiceDelegationMode":"responses"},{"id":"c","name":"C"}]}""",
            )
            val assistants = api<AssistantApi>().assistants().assistants
            assertEquals(null, assistants[0].tools)
            assertEquals(emptyList<AssistantToolDto>(), assistants[1].tools)
            assertEquals("responses", assistants[1].voiceDelegationMode)
            assertEquals(null, assistants[2].tools)
        }

    @Test fun `personal voice routes preserve samples optional name and owned voice identity`() =
        runBlocking {
            val voices = api<PersonalVoiceApi>()
            enqueue("""{"available":true,"provider":"elevenlabs"}""")
            assertTrue(voices.capabilities().available)
            assertEquals("/v1/voices/cloning", server.takeRequest().path)
            val voice =
                """{"id":"a/b","userId":"user","externalVoiceId":"v",
                    "provider":"elevenlabs","name":"sample","createdAt":"2026-01-01"}"""
            enqueue("""{"voices":[$voice]}""")
            assertEquals(
                "a/b",
                voices
                    .ownedVoices()
                    .voices
                    .single()
                    .id,
            )
            assertEquals("/v1/voices/mine", server.takeRequest().path)
            enqueue(voice)
            val samples =
                listOf("first.wav", "second.wav").map {
                    MultipartBody.Part.createFormData("files", it, it.toRequestBody("audio/wav".toMediaType()))
                }
            assertEquals("sample", voices.createVoice("Voice".toRequestBody(), samples).name)
            val create = server.takeRequest()
            assertEquals("/v1/voices/clone", create.path)
            val body = create.body.readUtf8()
            assertTrue(body.contains("""name="files"; filename="first.wav""""))
            assertTrue(body.contains("""name="files"; filename="second.wav""""))
            assertFalse(body.contains("""name="name""""))
            server.enqueue(MockResponse().setResponseCode(204))
            voices.deleteVoice("a/b")
            val deleted = server.takeRequest()
            assertEquals("DELETE", deleted.method)
            assertEquals("/v1/voices/a%2Fb", deleted.path)
        }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @Test fun `library pagination carries opaque filters and profile edits use the authenticated profile route`() =
        runBlocking {
            enqueue("""{"items":[],"nextCursor":"opaque/+"}""")
            val page = api<MediaApi>().mediaPage("two words", "document", "previous/+", sort = "oldest")
            assertEquals("opaque/+", page.nextCursor)
            val request = requireNotNull(server.takeRequest().requestUrl)
            assertEquals("two words", request.queryParameter("query"))
            assertEquals("document", request.queryParameter("type"))
            assertEquals("previous/+", request.queryParameter("cursor"))
            assertEquals("48", request.queryParameter("limit"))
            assertEquals("oldest", request.queryParameter("sort"))
            enqueue("""{"id":"account","name":"Updated"}""")
            assertEquals("Updated", api<AccountApi>().updateProfileName(mapOf("name" to "Updated")).name)
            val edit = server.takeRequest()
            assertEquals("PATCH", edit.method)
            assertEquals("/v1/users/me/profile", edit.path)
            assertEquals(
                "Updated",
                json
                    .parseToJsonElement(edit.body.readUtf8())
                    .jsonObject["name"]
                    ?.jsonPrimitive
                    ?.content,
            )
        }

    @Test fun `library removal uses membership endpoint and permanent deletion uses item endpoint`() =
        runBlocking {
            val media = api<MediaApi>()
            enqueue(
                """{"id":"test","type":"image","mimeType":"image/png","fileName":"example.png","signedUrl":"",
            "signedUrlExpiresAt":"","fileSize":1,"origin":"generated","status":"ready","createdAt":"","updatedAt":""}""",
            )
            media.removeFromLibrary("test")
            server.enqueue(MockResponse().setResponseCode(204))
            media.deleteMedia("test")
            assertEquals(
                listOf("/v1/media/test/library", "/v1/media/test"),
                List(2) {
                    val request = server.takeRequest()
                    assertEquals("DELETE", request.method)
                    request.path
                },
            )
        }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `account deletes send verification headers without request bodies`() =
        runBlocking {
            val account = api<AccountAccessApi>()
            server.enqueue(MockResponse().setResponseCode(204))
            account.unlinkIdentity("identity", "verification-proof")
            server.enqueue(MockResponse().setResponseCode(204))
            account.disableTotp("verification-proof")

            for (path in listOf("/v1/users/me/identities/identity", "/v1/auth/totp")) {
                val request = server.takeRequest()
                assertEquals("DELETE", request.method)
                assertEquals(path, request.path)
                assertEquals(0L, request.bodySize)
                assertEquals("verification-proof", request.getHeader("X-Passkey-Verification-Token"))
                assertEquals(null, request.getHeader("Content-Type"))
            }

            server.enqueue(MockResponse().setResponseCode(204))
            account.disableTotp(null)
            assertEquals(null, server.takeRequest().getHeader("X-Passkey-Verification-Token"))
        }

    @Test
    fun `calendar contracts retain explicit account scope opaque page tokens and preferred calendar`() =
        runBlocking {
            val google = api<GoogleIntegrationApi>()
            val microsoft = api<MicrosoftIntegrationApi>()
            for (provider in listOf("google", "microsoft")) {
                enqueue(
                    """{"calendars":[{"id":"calendar-one","name":"Team","timeZone":"America/New_York",
                "primary":false,"canWrite":false}],"preferredCalendarId":"calendar-one","nextPageToken":"opaque/a"}""",
                )
                val page =
                    if (provider == "google") {
                        google.calendars("account-one", "opaque/a")
                    } else {
                        microsoft.calendars("account-one", "opaque/a")
                    }
                assertEquals("calendar-one", page.preferredCalendarId)
                assertFalse(page.calendars.single().canWrite)
                assertEquals("opaque/a", page.nextPageToken)
                val listRequest = server.takeRequest()
                assertEquals("/v1/integrations/$provider/accounts/account-one/calendars?pageToken=opaque%2Fa", listRequest.path)
                enqueue("""{"calendarId":"calendar-one"}""")
                val selected =
                    com.gaiaframework.gaia.core.network.dto
                        .IntegrationDefaultCalendarDto("calendar-one")
                if (provider == "google") {
                    google.defaultCalendar("account-one", selected)
                } else {
                    microsoft.defaultCalendar("account-one", selected)
                }
                val saved = server.takeRequest()
                assertEquals("PUT", saved.method)
                assertEquals("/v1/integrations/$provider/accounts/account-one/default-calendar", saved.path)
                assertEquals(
                    "calendar-one",
                    json
                        .parseToJsonElement(saved.body.readUtf8())
                        .jsonObject["calendarId"]
                        ?.jsonPrimitive
                        ?.content,
                )
            }
        }

    @Test
    fun `google integrations use independent consent and account service routes`() =
        runBlocking {
            val google = api<GoogleIntegrationApi>()
            enqueue("""{"txnId":"txn-1","url":"https://accounts.google.com/authorize"}""")
            google.start(
                com.gaiaframework.gaia.core.network.dto.GoogleIntegrationStartDto(
                    listOf("gmail.read"),
                    "https://chat.example.test/integrations/native/android/callback",
                    "account-1",
                ),
            )
            val start = server.takeRequest()
            assertEquals("/v1/integrations/google/oauth/start", start.path)
            val body = json.parseToJsonElement(start.body.readUtf8()).jsonObject
            assertEquals("[\"gmail.read\"]", body["capabilities"].toString())
            assertEquals("account-1", body["providerAccountId"]?.jsonPrimitive?.content)
            enqueue("""{"txnId":"txn-1","provider":"google","status":"connected","providerAccountId":"account-1"}""")
            assertEquals("connected", google.transaction("txn-1").status)
            assertEquals("/v1/integrations/google/oauth/transactions/txn-1", server.takeRequest().path)
            enqueue(
                """
                {"accounts":[{"providerAccountId":"account-1","providerAccountUsername":"user@example.test"}],
                "defaults":{"drive":"account-1"}}
                """.trimIndent(),
            )
            val accounts = google.accounts()
            assertTrue(
                accounts.accounts
                    .single()
                    .grantedCapabilities
                    .isEmpty(),
            )
            assertEquals("account-1", accounts.defaults["drive"])
            server.takeRequest()
            enqueue("""{"success":true}""")
            google.default(
                "gmail",
                com.gaiaframework.gaia.core.network.dto
                    .GoogleIntegrationDefaultDto("account-1"),
            )
            assertEquals("/v1/integrations/google/defaults/gmail", server.takeRequest().path)
            enqueue("""{"account":{}}""")
            google.capabilities(
                "account-1",
                com.gaiaframework.gaia.core.network.dto
                    .GoogleIntegrationCapabilitiesDto(emptyList()),
            )
            assertEquals("PATCH", server.takeRequest().method)
            enqueue("""{"success":true}""")
            google.disconnect("account-1")
            assertEquals("DELETE", server.takeRequest().method)
        }

    @Test
    fun `microsoft integrations use independent consent and account service routes`() =
        runBlocking {
            val microsoft = api<MicrosoftIntegrationApi>()
            enqueue("""{"txnId":"txn-1","url":"https://accounts.microsoft.com/authorize"}""")
            microsoft.start(
                com.gaiaframework.gaia.core.network.dto.MicrosoftIntegrationStartDto(
                    listOf("outlook.read"),
                    "https://chat.example.test/integrations/native/android/callback",
                    "account-1",
                ),
            )
            val start = server.takeRequest()
            assertEquals("/v1/integrations/microsoft/oauth/start", start.path)
            val body = json.parseToJsonElement(start.body.readUtf8()).jsonObject
            assertEquals("[\"outlook.read\"]", body["capabilities"].toString())
            assertEquals("account-1", body["providerAccountId"]?.jsonPrimitive?.content)
            enqueue("""{"txnId":"txn-1","provider":"microsoft","status":"connected","providerAccountId":"account-1"}""")
            assertEquals("connected", microsoft.transaction("txn-1").status)
            assertEquals("/v1/integrations/microsoft/oauth/transactions/txn-1", server.takeRequest().path)
            enqueue(
                """
                {"accounts":[{"providerAccountId":"account-1","providerAccountUsername":"user@example.test"}],
                "defaults":{"onedrive":"account-1"}}
                """.trimIndent(),
            )
            val accounts = microsoft.accounts()
            assertTrue(
                accounts.accounts
                    .single()
                    .grantedCapabilities
                    .isEmpty(),
            )
            assertEquals("account-1", accounts.defaults["onedrive"])
            server.takeRequest()
            enqueue("""{"success":true}""")
            microsoft.default(
                "outlook",
                com.gaiaframework.gaia.core.network.dto
                    .MicrosoftIntegrationDefaultDto("account-1"),
            )
            assertEquals("/v1/integrations/microsoft/defaults/outlook", server.takeRequest().path)
            enqueue("""{"account":{}}""")
            microsoft.capabilities(
                "account-1",
                com.gaiaframework.gaia.core.network.dto
                    .MicrosoftIntegrationCapabilitiesDto(emptyList()),
            )
            assertEquals("PATCH", server.takeRequest().method)
            enqueue("""{"success":true}""")
            microsoft.disconnect("account-1")
            assertEquals("DELETE", server.takeRequest().method)
        }

    @Test
    fun `conversation timestamps accept server epoch and ISO encodings`() =
        runBlocking {
            enqueue(
                """
                {"id":"c1","title":"Android acceptance","model":"openai/gpt-5.4",
                "createdAt":1787597434741,"lastActivityAt":"2026-08-24T18:50:35Z"}
                """.trimIndent(),
            )

            val conversation =
                api<GaiaApi>().createConversation(
                    CreateConversationDto(title = "Android acceptance", model = "openai/gpt-5.4"),
                )

            assertEquals("2026-08-24T18:50:34.741Z", conversation.createdAt)
            assertEquals("2026-08-24T18:50:35Z", conversation.lastActivityAt)
            assertEquals("/v1/conversations", server.takeRequest().path)
        }

    @Test
    fun `assistant prompt and media families decode typed envelopes with unknown fields`() =
        runBlocking {
            enqueue(
                """
                {"assistants":[{"id":"a1","name":"Helper","tools":[{"name":"web"}],"future":true}]}
                """.trimIndent(),
            )
            enqueue(
                """
                {"prompts":[{"id":"p1","name":"Brief","content":[{"type":"text","text":"Hi"}]}]}
                """.trimIndent(),
            )
            enqueue(
                """
                {"items":[{"id":"m1","type":"image","mimeType":"image/png","fileName":"image.png",
                "signedUrl":"https://media.example/image.png","signedUrlExpiresAt":"2999-01-01T00:00:00Z",
                "fileSize":12,"origin":"generated","status":"ready","createdAt":"2026-01-01T00:00:00Z",
                "updatedAt":"2026-01-01T00:00:00Z"}],"nextCursor":null,"future":true}
                """.trimIndent(),
            )

            val assistant = api<AssistantApi>().assistants().assistants.single()
            val prompt = api<PromptApi>().prompts().prompts.single()
            val media = api<MediaApi>().mediaPage().items.single()

            assertEquals(
                "web",
                assistant.tools
                    .orEmpty()
                    .single()
                    .name,
            )
            assertEquals("p1", prompt.id)
            assertEquals("https://media.example/image.png", media.signedUrl)
        }

    @Test
    fun `notification and integration families decode stable typed contracts`() =
        runBlocking {
            enqueue(
                """
                {"notifications":[{"id":"n1","type":"conversation_response.completed","title":"Done",
                "preview":"Ready","read":false,"archived":false,"priority":"normal",
                "createdAt":"2026-01-01T00:00:00Z","action":{"type":"open_conversation","targetId":"c1",
                "data":{"runId":"r1"}}}],"unreadCount":1}
                """.trimIndent(),
            )
            enqueue("""{"categories":{"conversation_responses":{"toast":true,"push":true}}}""")
            enqueue(
                """
                {"integrations":[{"provider":"github","name":"GitHub","enabled":true,
                "supportsAppInstallFlow":true}]}
                """.trimIndent(),
            )
            enqueue(
                """
                {"integrations":[{"provider":"github","providerAccountId":"42",
                "providerAccountUsername":"octocat","scopes":["repo"],"isPrimary":true,"authType":"oauth",
                "metadata":{"reconnectRequired":false}}]}
                """.trimIndent(),
            )

            val notificationApi = api<NotificationApi>()
            val notification = notificationApi.notifications(false).notifications.single()
            val preferences = notificationApi.notificationPreferences()
            val integrationApi = api<IntegrationApi>()
            val available = integrationApi.availableIntegrations().integrations.single()
            val connected = integrationApi.integrations().integrations.single()

            assertEquals("r1", notification.action?.data?.runId)
            assertTrue(preferences.categories.getValue("conversation_responses").push)
            assertTrue(available.supportsAppInstallFlow)
            assertEquals("octocat", connected.providerAccountUsername)
        }

    @Test
    fun `FCM registration always sends the empty subscription record required by older servers`() =
        runBlocking {
            enqueue("""{"id":"endpoint-1","provider":"fcm","deviceType":"android","status":"active"}""")

            api<NotificationApi>().registerPushEndpoint(
                RegisterPushEndpointDto(
                    provider = "fcm",
                    deviceType = "android",
                    deviceId = "device-1",
                    address = "registration-token-private-value",
                    subscription = emptyMap(),
                ),
            )

            val request = server.takeRequest()
            val body = json.parseToJsonElement(request.body.readUtf8()).jsonObject
            assertEquals("/v1/notifications/push/endpoints", request.path)
            assertTrue("subscription" in body)
            assertTrue(body.getValue("subscription").jsonObject.isEmpty())
        }

    @Test
    fun `device and memory families retain only explicitly polymorphic payload fields`() =
        runBlocking {
            enqueue(
                """
                {"devices":[{"id":"d1","label":"Desk","status":"online","supportedActions":["shell"],
                "health":{"status":"healthy","activeConnectionCount":1}}]}
                """.trimIndent(),
            )
            enqueue(
                """
                {"rules":[{"id":"rule1","name":"Alert","enabled":true,"eventType":"motion",
                "condition":{"operator":"payload_equals","path":"payload.state","value":"open"},
                "cooldownSeconds":300,"failureBackoffSeconds":60,"hourlyAttemptLimit":12,
                "effects":[{"id":"effect1","type":"notify","enabled":true,"required":true,
                "delivery":"notification_only"}],"attemptCount":0,"triggerCount":0}]}
                """.trimIndent(),
            )
            enqueue(
                """
                {"events":[{"id":"e1","deviceId":"d1","eventType":"motion",
                "payload":{"confidence":0.9},"occurredAt":"2026-01-01T00:00:00Z"}]}
                """.trimIndent(),
            )
            enqueue(
                """{"memories":[{"id":"mem1","content":"Remember this","updatedAt":"2026-01-01T00:00:00Z"}],"total":1,"nextCursor":null}""",
            )

            val deviceApi = api<ConnectedDeviceApi>()
            val device = deviceApi.devices().devices.single()
            val rule = deviceApi.eventRules(null, null, null, 50, 0).rules.single()
            val event = deviceApi.deviceEvents(emptyMap()).events.single()
            val memory = api<MemoryApi>().memories(null, cursor = null).memories.single()

            assertEquals("healthy", device.health?.status)
            assertEquals("notify", rule.effects.single().type)
            assertEquals(
                "0.9",
                event.payload
                    ?.jsonObject
                    ?.get("confidence")
                    ?.jsonPrimitive
                    ?.content,
            )
            assertEquals("Remember this", memory.content)
        }

    @Test
    fun `account realtime and speech families expose authoritative typed fields`() =
        runBlocking {
            enqueue(
                """
                {"methods":{"email":{"enabled":true},"passkey":{"enabled":true},
                "microsoft":{"enabled":true,"authority":"https://login.microsoftonline.com/organizations",
                "organizationalAccounts":true,"personalAccounts":false},"apple":{"enabled":true},
                "google":{"enabled":true}},"features":{"accountEmailChange":{"enabled":true}}}
                """.trimIndent(),
            )
            enqueue(
                """
                {"id":"u1","email":"user@example.com","name":"User",
                "identities":[{"id":"i1","provider":"google","providerDisplayName":"User",
                "email":"user@example.com"}],"authenticators":[]}
                """.trimIndent(),
            )
            enqueue(
                """
                {"sessions":[{"id":"s1","clientId":"gaia-android","clientLabel":"GAIA for Android",
                "scopes":["openid"],"assuranceLevel":"standard","authenticationProvider":"google",
                "createdAt":"2026-01-01T00:00:00Z","lastUsedAt":"2026-01-01T00:00:00Z",
                "expiresAt":"2026-02-01T00:00:00Z","current":true}]}
                """.trimIndent(),
            )
            enqueue(
                """
                {"providers":[{"name":"openai","enabled":true,"defaultModel":"realtime",
                "models":[{"id":"realtime","displayName":"Realtime"}],"defaultVoice":"alloy",
                "voices":[{"id":"alloy","displayName":"Alloy","type":"built_in"}]}]}
                """.trimIndent(),
            )
            enqueue(
                """{"platforms":[{"name":"openai","voices":[{"id":"alloy","name":"Alloy","language":"en-US"}]}]}""",
            )

            val accountApi = api<AccountApi>()
            val capabilities = accountApi.authCapabilities()
            val profile = accountApi.profile()
            val session = accountApi.sessions().sessions.single()
            val provider = api<RealtimeApi>().realtimeProviders().providers.single()
            val voice =
                api<SpeechApi>()
                    .voices()
                    .platforms
                    .single()
                    .voices
                    .single()

            assertTrue(capabilities.methods.microsoft.enabled)
            assertTrue(capabilities.features.accountEmailChange.enabled)
            assertEquals("google", profile.identities.single().provider)
            assertEquals("google", session.authenticationProvider)
            assertEquals("alloy", provider.defaultVoice)
            assertEquals("Realtime", provider.models.single().displayName)
            assertEquals("built_in", provider.voices.single().type)
            assertEquals("en-US", voice.language)
        }

    @Test
    fun `native Google identity completion uses the provider endpoint and bounded body`() =
        runBlocking {
            enqueue("""{"linked":true,"provider":"google"}""")

            val google =
                api<GoogleIdentityApi>().completeGoogleIdentityLink(
                    GoogleNativeIdentityLinkDto(linkToken = "link-token", credential = "google-id-token"),
                )

            assertTrue(google.linked)
            val googleRequest = server.takeRequest()
            assertEquals("/v1/auth/google/native-link/complete", googleRequest.path)
            assertEquals(
                setOf("credential", "linkToken"),
                json.parseToJsonElement(googleRequest.body.readUtf8()).jsonObject.keys,
            )
        }

    @Test
    fun `typed mutation requests serialize exact stable fields without broad JSON maps`() =
        runBlocking {
            enqueue("""{"id":"a1","name":"Helper","description":"","model":"gpt","instructions":"","tools":[{"name":"web"}]}""")
            enqueue("""{"txnId":"txn1"}""")
            enqueue(
                """
                {"rule":{"id":"r1","name":"Rule","enabled":true,"eventType":"motion",
                "cooldownSeconds":300,"failureBackoffSeconds":60,"hourlyAttemptLimit":12,
                "effects":[{"type":"notify","enabled":true,"required":true}],"attemptCount":0,
                "triggerCount":0}}
                """.trimIndent(),
            )

            api<AssistantApi>().createAssistant(CreateAssistantDto("Helper", "", "gpt", "", listOf(AssistantToolDto("web"))))
            api<IntegrationApi>().startIntegrationOAuth(NativeIntegrationFlowDto("challenge", "https://example.com/callback"))
            api<ConnectedDeviceApi>().createEventRule(
                SaveDeviceEventRuleDto(
                    name = "Rule",
                    enabled = true,
                    eventType = "motion",
                    cooldownSeconds = 300,
                    failureBackoffSeconds = 60,
                    hourlyAttemptLimit = 12,
                    effects = listOf(DeviceRuleEffectDto(type = "notify")),
                ),
            )

            val assistantBody = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
            val integrationBody = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
            val ruleBody = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
            assertEquals("Helper", assistantBody.getValue("name").jsonPrimitive.content)
            assertEquals("challenge", integrationBody.getValue("challenge").jsonPrimitive.content)
            assertTrue(ruleBody.containsKey("effects"))
            assertFalse(ruleBody.containsKey("action"))
        }

    @Test
    fun `missing required stable fields fail decoding instead of creating invalid models`() {
        enqueue("""{"assistants":[{"name":"Missing id"}]}""")
        val failure = runCatching { runBlocking { api<AssistantApi>().assistants() } }.exceptionOrNull()
        assertTrue(failure != null)
    }

    private fun enqueue(body: String) {
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(body))
    }

    private inline fun <reified T> api(): T =
        Retrofit
            .Builder()
            .baseUrl(server.url("/v1/"))
            .client(OkHttpClient())
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(T::class.java)
}
