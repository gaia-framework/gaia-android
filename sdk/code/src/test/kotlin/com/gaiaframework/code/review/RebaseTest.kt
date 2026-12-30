package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RebaseTest {
    private val access =
        CodeCapabilities(
            enabled = true,
            version = 1,
            canReview = true,
            interactive = true,
            rebase = true,
            targets = listOf(CodeTarget("repo", "App", "topic", "Lab", interactive = true)),
        )
    private val task =
        CodeSession(
            "t",
            "Task",
            "App",
            "gaia/t",
            "Lab",
            "m",
            "review",
            4,
            "now",
            targetId = "repo",
            commitSha = "head",
            commitRevision = "tree",
            review = CodeReview("tree", "", base = "old"),
        )
    private val applied =
        task.copy(
            version = 5,
            commitSha = "replayed",
            commitRevision = "new-tree",
            review = CodeReview("new-tree", "", base = "new"),
        )

    private val conflict = RebaseConflict("a", "binary", listOf("a.png"))
    private val first = RebasePreview("head", "old", "new", 2, false, listOf(conflict))

    @Test fun previewKeepsEarlierChoicesAndApplyRequiresExplicitReadyPlan() =
        runTest {
            val bodies = mutableListOf<String>()
            val api =
                CodeClient { path, body ->
                    assertEquals("code/sessions/t/rebase", path)
                    if (body != null) bodies += body
                    val result =
                        when (bodies.size) {
                            0 -> Json.encodeToString(first)
                            1 -> Json.encodeToString(first.copy(conflicts = listOf(conflict.copy(id = "b", kind = "rename"))))
                            2 -> Json.encodeToString(first.copy(ready = true, conflicts = emptyList()))
                            else -> Json.encodeToString(applied)
                        }
                    CodeReply(200, result)
                }
            val original = api.rebase(task, access)
            assertTrue(runCatching { api.applyRebase(original, access) }.isFailure)
            assertTrue(runCatching { api.rebase(task, access, original) }.isFailure)
            assertTrue(bodies.isEmpty())
            val second = api.rebase(task, access, original.choose("a", RebaseSide.TASK))
            val ready = api.rebase(task, access, second.choose("b", RebaseSide.TARGET))
            assertEquals(2, bodies.size)
            assertEquals(5L, api.applyRebase(ready, access).version)
            val sent = bodies.map { Json.parseToJsonElement(it).jsonObject }
            assertEquals(listOf("false", "false", "true"), sent.map { it.getValue("apply").jsonPrimitive.content })
            assertEquals(
                "tree",
                sent
                    .last()
                    .getValue("revision")
                    .jsonPrimitive.content,
            )
            assertEquals(
                "4",
                sent
                    .last()
                    .getValue("version")
                    .jsonPrimitive.content,
            )
            assertEquals(
                "new",
                sent
                    .last()
                    .getValue("target")
                    .jsonPrimitive.content,
            )
            assertEquals(
                listOf("task", "target"),
                sent.last().getValue("choices").jsonArray.map {
                    it.jsonObject
                        .getValue("side")
                        .jsonPrimitive.content
                },
            )
        }

    @Test fun rejectsConflictsFromDifferentPlansOrAlreadyResolvedSteps() {
        val plan = RebasePlan(task, first).choose("a", RebaseSide.TASK)
        val next = first.copy(conflicts = listOf(conflict.copy(id = "b")))
        listOf(
            first,
            next.copy(commits = first.commits + 1),
            next.copy(ready = true),
            next.copy(conflicts = emptyList()),
        ).forEach { response ->
            assertTrue(runCatching { response.checked(task, plan) }.exceptionOrNull() is CodeFailure)
        }
        assertTrue(runCatching { first.copy(base = "other").checked(task) }.exceptionOrNull() is CodeFailure)
    }

    @Test fun applyRequiresTheReviewedTargetAndAnUnpublishedTask() =
        runTest {
            val plan = RebasePlan(task, first.copy(ready = true, conflicts = emptyList()))
            listOf(
                applied.copy(review = CodeReview("new-tree", "", base = "other")),
                applied.copy(pushed = "remote"),
                applied.copy(branch = "other"),
                applied.copy(commitRevision = "old"),
            ).forEach { response ->
                val client = CodeClient { _, _ -> CodeReply(200, Json.encodeToString(response)) }
                assertTrue(runCatching { client.applyRebase(plan, access) }.exceptionOrNull() is CodeFailure)
            }
        }

    @Test fun currentTargetNeedsNoBranchRewrite() =
        runTest {
            val current = first.copy(target = first.base, ready = true, conflicts = emptyList())
            var calls = 0
            val client =
                CodeClient { _, _ ->
                    calls++
                    CodeReply(200, Json.encodeToString(current))
                }
            val plan = client.rebase(task, access)
            assertTrue(plan.preview.upToDate)
            assertTrue(runCatching { client.applyRebase(plan, access) }.isFailure)
            assertEquals(1, calls)
        }

    @Test fun rejectsStaleTipsPublishedBranchesAndDirtyRevisions() =
        runTest {
            assertFalse(task.copy(pushed = "sha").canRebase(access))
            assertFalse(task.copy(pullRequest = "draft").canRebase(access))
            assertFalse(task.copy(branch = "manually-selected").canRebase(access))
            assertTrue(task.copy(branch = "feature/calendar").canRebase(access.copy(customBranches = true)))
            assertFalse(task.copy(branch = "topic").canRebase(access.copy(customBranches = true)))
            assertFalse(task.copy(commitRevision = "old").canRebase(access))
            assertFalse(task.canRebase(access.copy(rebase = false)))
            assertFalse(task.canRebase(access.copy(targets = listOf(access.targets.single().copy(local = true)))))
            val client =
                CodeClient { _, body ->
                    CodeReply(200, Json.encodeToString(if (body == null) first else first.copy(target = "moved")))
                }
            val plan = client.rebase(task, access).choose("a", RebaseSide.TARGET)
            assertTrue(runCatching { client.rebase(task, access, plan) }.exceptionOrNull() is CodeFailure)
        }
}
