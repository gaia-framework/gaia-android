import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.CodeTransport

/** Synthetic login only. The sample has no production credentials or Android dependencies. */
private class Fixture {
    private var generation = 0
    private var version = 0

    fun signIn(): CodeClient {
        val owner = ++generation
        return CodeClient(
            CodeTransport { path, body ->
                if (owner != generation) return@CodeTransport CodeReply(403, "")
                when (path) {
                    "code/capabilities" -> CodeReply(200, """{"enabled":true,"version":1,"canCreate":true}""")
                    "code/sessions" -> {
                        check(body?.contains("calendar") == true && version == 0)
                        version++
                        snapshot()
                    }
                    "code/sessions/demo/turns" -> {
                        check(body?.contains("Rerun") == true && version == 1)
                        version++
                        snapshot()
                    }
                    "code/sessions/demo" -> snapshot()
                    else -> error("Unexpected path")
                }
            },
        )
    }

    private fun snapshot() = CodeReply(
        200,
        """{"id":"demo","title":"Timezone","repository":"Calendar","branch":"develop",
        "host":"Pilot","model":"fixture","state":"review","version":$version,"updatedAt":"2026-12-23T00:00:00Z"}""",
    )
}

suspend fun main() {
    val fixture = Fixture()
    val first = fixture.signIn()
    check(first.capabilities().canCreate)
    val session = first.submit(CodeCommand.Start("calendar", "Fix timezone"))
    val second = fixture.signIn()
    check((runCatching { first.detail(session.id) }.exceptionOrNull() as CodeFailure).denied)
    val restored = second.detail(session.id)
    check(restored == session)
    check(second.submit(CodeCommand.Turn(restored, "Rerun tests")).version == 2L)
    println("Code SDK passed synthetic login, create, account invalidation, reconnect and turn.")
}
