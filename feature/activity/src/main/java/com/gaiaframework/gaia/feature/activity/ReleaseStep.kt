package com.gaiaframework.gaia.feature.activity

import com.gaiaframework.gaia.core.model.activity.DelegatedPermission
import com.gaiaframework.gaia.core.model.activity.DelegationCapabilities

private const val DRAFT_RELEASE = "draft-release"

internal enum class ReleaseField(
    val label: String,
    val hint: String,
) {
    Repository("GitHub repository", "owner/repo"),
    PullRequest("Pull request number", "42"),
    Head("PR head commit", "40-character SHA"),
    Branch("Branch", "main"),
    Base("Base commit", "40-character SHA"),
    Tag("Git tag", "v1.2.3"),
    Commit("Commit or merge step", "40-character SHA or @1"),
    Workflow("Workflow ID", "123456"),
    Release("Draft ID or draft step", "123456 or @3"),
    Check("Check name", "Build"),
    Package("Exact npm package", "@org/name@1.2.3"),
    Distribution("npm distribution tag", "latest"),
}

internal class ReleaseStep(
    val kind: String,
    val title: String,
    vararg fields: ReleaseField,
) {
    val inputs = listOf(ReleaseField.Repository) + fields

    fun line(values: Map<ReleaseField, String>): String {
        val fields = inputs.map { values[it].orEmpty().trim() }
        val target = if (kind == "merge") "${fields[0]}#${fields[1]}" else fields.first()
        val args = fields.drop(if (kind == "merge") 2 else 1)
        return "$kind $target ${args.joinToString(" ")}"
    }

    private fun bindingIssue(
        values: Map<ReleaseField, String>,
        steps: List<String>,
    ): String? {
        val head = values[ReleaseField.Commit]?.trim().orEmpty()
        val linked = head.startsWith("@")
        if (kind in setOf("tag", DRAFT_RELEASE) && !linked) return "Choose a merge step from this repository."
        if (kind == "publish" && linked != values[ReleaseField.Release]?.trim()?.startsWith("@")) {
            return "Use a draft step with a merge step, or a draft ID with a commit SHA."
        }
        if (linked && kind in setOf(DRAFT_RELEASE, "dispatch", "publish")) {
            val tag = "tag ${values[ReleaseField.Repository]?.trim()} ${values[ReleaseField.Tag]?.trim()} $head"
            if (steps.none { it.removeBeforeAction() == tag }) return "Add a matching release tag step first."
        }
        return null
    }

    fun error(
        values: Map<ReleaseField, String>,
        steps: List<String>,
    ): String? {
        val invalid = inputs.firstOrNull { !it.valid(values, steps) }
        if (invalid != null) return "Check ${invalid.label.lowercase()}. Expected ${invalid.hint}."
        bindingIssue(values, steps)?.let { return it }
        val label = line(values)
        return when {
            label.length > 240 -> "Shorten the step to 240 characters."
            label in steps -> "This step is already in the plan."
            else -> null
        }
    }
}

internal fun DelegationCapabilities.releaseSteps(permission: DelegatedPermission): List<ReleaseStep> {
    val writes = permission == DelegatedPermission.Release || permission == DelegatedPermission.Review
    return releaseSteps.filter { it.kind !in releaseVerbs || writes && canApprove(it.kind) }
}

private val releaseSteps =
    listOf(
        ReleaseStep(
            "merge",
            "Merge pull request",
            ReleaseField.PullRequest,
            ReleaseField.Head,
            ReleaseField.Branch,
            ReleaseField.Base,
        ),
        ReleaseStep("tag", "Create release tag", ReleaseField.Tag, ReleaseField.Commit),
        ReleaseStep(DRAFT_RELEASE, "Create draft release", ReleaseField.Tag, ReleaseField.Commit),
        ReleaseStep("dispatch", "Run GitHub workflow", ReleaseField.Workflow, ReleaseField.Tag, ReleaseField.Commit),
        ReleaseStep("publish", "Publish release", ReleaseField.Release, ReleaseField.Tag, ReleaseField.Commit),
        ReleaseStep("provenance", "Verify npm provenance", ReleaseField.Package, ReleaseField.Distribution, ReleaseField.Commit),
        ReleaseStep("build", "Check build", ReleaseField.Commit, ReleaseField.Check),
        ReleaseStep("sync", "Check branch sync", ReleaseField.Commit, ReleaseField.Branch),
        ReleaseStep("published", "Check published release", ReleaseField.Tag, ReleaseField.Commit),
    )

private val commit = Regex("[a-f0-9]{40}")
private val positive = Regex("[1-9][0-9]{0,14}")
private val repository = Regex("[A-Za-z0-9_-]{1,100}/[A-Za-z0-9_][A-Za-z0-9_.-]{0,99}")
private val refName = Regex("[A-Za-z0-9_][A-Za-z0-9_.-]{0,79}")
private val coordinate = Regex("""(?:@[a-z0-9._-]+/)?[a-z0-9._-]+@[0-9]+\.[0-9]+\.[0-9]+(?:-[A-Za-z0-9.-]+)?""")

private fun Char.invalidInCheck() = isISOControl() || this == '\uFEFF' || isWhitespace() && this != ' '

private fun String.validCheckName() = isNotBlank() && this == trim() && "  " !in this

internal fun String.isPinnedBuildCheck(): Boolean {
    if (length > 240 || any { it.invalidInCheck() }) return false
    val parts = split(' ', limit = 4)
    if (parts.size != 4 || parts[0] != "build") return false
    if (!repository.matches(parts[1]) || ".." in parts[1] || !commit.matches(parts[2])) return false
    return parts[3].validCheckName()
}

private fun ReleaseField.valid(
    values: Map<ReleaseField, String>,
    steps: List<String>,
): Boolean {
    val value = values[this].orEmpty().trim()
    if (!value.singleLine()) return false
    return when (this) {
        ReleaseField.Commit -> commit.matches(value) || value in references(steps, values)
        ReleaseField.Release -> positive.matches(value) || value in references(steps, values)
        ReleaseField.Check -> "  " !in value
        else -> ".." !in value && matches(value)
    }
}

private fun String.singleLine() = isNotBlank() && none(Char::isISOControl)

private fun ReleaseField.matches(value: String) =
    when (this) {
        ReleaseField.Repository -> repository.matches(value)
        ReleaseField.Distribution -> Regex("[a-z][a-z0-9._-]{0,39}").matches(value)
        ReleaseField.Head, ReleaseField.Base -> commit.matches(value)
        ReleaseField.PullRequest, ReleaseField.Workflow -> positive.matches(value)
        ReleaseField.Package -> coordinate.matches(value)
        ReleaseField.Branch -> value.split('/').all(refName::matches)
        else -> refName.matches(value)
    }

internal fun ReleaseField.references(
    steps: List<String>,
    values: Map<ReleaseField, String>,
): List<String> {
    val repo = values[ReleaseField.Repository]?.trim()
    val tag = values[ReleaseField.Tag]?.trim()
    val sha = values[ReleaseField.Commit]?.trim()
    return steps.mapIndexedNotNull { index, step ->
        val text = step.removeBeforeAction()
        val matches =
            when (this) {
                ReleaseField.Commit -> text.startsWith("merge $repo#")
                ReleaseField.Release -> text == "draft-release $repo $tag $sha"
                else -> false
            }
        if (matches) "@${index + 1}" else null
    }
}

private fun String.removeBeforeAction(): String = if (startsWith("after ")) substringAfter(": ") else this
