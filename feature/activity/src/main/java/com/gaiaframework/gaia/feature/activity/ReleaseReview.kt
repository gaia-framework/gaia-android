package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily
import com.gaiaframework.gaia.core.model.activity.Assignment
import com.gaiaframework.gaia.core.model.activity.DelegatedPermission
import com.gaiaframework.gaia.core.model.activity.DelegationCapabilities
import java.util.UUID

private data class ReleaseAction(
    val title: String,
    val example: String,
    val effect: String,
)

private val actions =
    mapOf(
        "branch" to ReleaseAction("Create branch", "org/repo SHA release/1.2.3", "Creates a branch at the specified commit."),
        "apply-patch" to
            ReleaseAction(
                "Apply dependency patch",
                "org/repo PREPARED_ASSIGNMENT_UUID STEP_NUMBER gaia/topic",
                "Writes the reviewed files to a new branch. Inspect the diff before approving.",
            ),
        "draft-pr" to
            ReleaseAction(
                "Open draft PR",
                "org/repo headBranch baseBranch",
                "Creates a draft visible to repository readers.",
            ),
        "merge" to
            ReleaseAction(
                "Merge pull request",
                "org/repo#42 HEAD_SHA main BASE_SHA",
                "Updates the branch and may trigger builds.",
            ),
        "tag" to
            ReleaseAction(
                "Create release tag",
                "org/repo v1.2.3 @1",
                "Creates a tag on a verified commit. This may publish artifacts or trigger deployment.",
            ),
        "draft-release" to
            ReleaseAction(
                "Create draft release",
                "org/repo v1.2.3 @1",
                "Creates a GitHub draft for this tag. Publication requires a separate step.",
            ),
        "publish" to ReleaseAction("Publish release", "org/repo DRAFT_RELEASE_ID TAG SHA", "Publishes the draft for repository readers."),
        "dispatch" to
            ReleaseAction(
                "Run GitHub workflow",
                "org/repo WORKFLOW_ID TAG SHA",
                "Uses workflow defaults at the specified tag. This may publish artifacts or deploy.",
            ),
        "rerun" to ReleaseAction("Retry workflow", "org/repo RUN_ID ATTEMPT SHA", "A repeat run may repeat external changes."),
    )

internal val releaseVerbs get() = actions.keys

private val provenance =
    ReleaseAction(
        "Verify npm provenance",
        "org/repo @org/name@1.2.3 latest @1",
        "Checks the public npm release against the repository and commit.",
    )

private fun String.operation(): ReleaseAction? = if (this == "provenance") provenance else actions[this]

internal fun String.actionTitle(): String? = operation()?.title

internal fun Assignment.releasePermission() =
    when (item.status) {
        "proposed" -> DelegatedPermission.Release.description
        "review" -> "Approval applies only to the current change. Other changes still need separate approval."
        "paused" -> "Resuming will require separate approval for remaining changes."
        else -> "Review the recorded actions and their evidence below."
    }

private fun Assignment.patchRepo(index: Int): String? {
    val step = steps.getOrNull(index) ?: return null
    if (step.kind != "patch" || step.status != "verified" || step.patch.isNullOrBlank()) return null
    return patchRepository.find(step.label)?.groupValues?.get(1)
}

internal fun Assignment.patchDraft(
    index: Int,
    policy: DelegationCapabilities?,
): Draft? {
    if (item.status != "completed" || result.isNullOrBlank() || policy?.canApprove("apply-patch") != true) return null
    val repo = patchRepo(index) ?: return null
    val id = runCatching { UUID.fromString(item.sourceId) }.getOrNull() ?: return null
    val stepNumber = index + 1
    val branch = "gaia/deps-${id.toString().take(8)}-$stepNumber"
    return Draft(
        scope = item.scope,
        objective = "Apply reviewed dependency changes to $repo",
        permission = DelegatedPermission.Review,
        checks = "apply-patch $repo $id $stepNumber $branch",
    )
}

private val patchRepository = Regex("""^(?:after [0-9,]+: |after none: )?patch ([\w.-]+/[\w.-]+) """)

@Composable
internal fun ReleaseDetails(
    kind: String,
    exact: String,
) {
    val action = kind.operation() ?: return
    Supporting(action.effect)
    SelectionContainer { Text(exact, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
}

@Composable
internal fun ReleaseHelp(capabilities: DelegationCapabilities) {
    val available = actions.filterKeys(capabilities::canApprove)
    if (available.isEmpty()) return
    var show by remember { mutableStateOf(false) }
    TextButton({ show = !show }) { Text(if (show) "Hide release actions" else "Available release actions") }
    if (show) {
        ActivityCard {
            Supporting("Use a full commit ID or @1 for the merge in step 1. Use @3 for the draft created in step 3. Match the repository.")
            available.forEach { (verb, action) ->
                Text(action.title, style = MaterialTheme.typography.titleSmall)
                ReleaseDetails(verb, "$verb ${action.example}")
            }
        }
    }
}

@Composable
internal fun DependencyHelp(resolver: Boolean) {
    var help by remember { mutableStateOf(false) }
    Supporting("Patches pin direct dependency ranges to exact versions and may query the public npm registry.")
    TextButton({ help = !help }) { Text(if (help) "Hide patch examples" else "Prepare dependency changes") }
    if (help) {
        ActivityCard {
            Text("Private diff", style = MaterialTheme.typography.titleSmall)
            Supporting("Use a full commit ID. Preparing a patch does not write to the repository.")
            Text("patch org/app SHA @org/name@1.2.3")
            if (resolver) {
                Supporting("Specify the workspace directory and exact versions of the packages to update together.")
                Text("patch org/app SHA packages/web @org/name@1.2.3 other@2.0.0")
            } else {
                Supporting("This server supports one root npm dependency with no dependencies of its own.")
            }
        }
    }
}
