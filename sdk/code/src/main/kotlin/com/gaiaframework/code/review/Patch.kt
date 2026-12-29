package com.gaiaframework.code

enum class ReviewScope(
    val wireName: String,
    val title: String,
) {
    BRANCH("branch", "Branch"),
    LAST("last", "Last turn"),
    UNCOMMITTED("uncommitted", "Uncommitted"),
    UNSTAGED("unstaged", "Unstaged"),
    STAGED("staged", "Staged"),
    COMMITTED("committed", "Committed"),
}

data class PatchLine(
    val text: String,
    val old: Int? = null,
    val new: Int? = null,
)

data class FilePatch(
    val file: CodeFile?,
    val header: String,
    val lines: List<PatchLine>,
) {
    /** Omit an empty side of a unified diff. Keep blank cells aligned with all hunks and markers. */
    fun gutters(): List<String> =
        buildList {
            if (lines.any { it.old != null }) add(lines.joinToString("\n") { it.old?.toString().orEmpty() })
            if (lines.any { it.new != null }) add(lines.joinToString("\n") { it.new?.toString().orEmpty() })
        }

    /** The structured header identifies the file. Retain unknown headers and all real code lines. */
    fun displayLines(): List<PatchLine> = if (file != null || header == lines.inferredPath()) lines.filterNot(::redundantHeader) else lines
}

// Older snapshots sometimes omit files. Only shorten an unambiguous same-path patch.
// This label is for display only. Never infer a file identity for staging or comments.
private fun List<PatchLine>.inferredPath(): String? {
    val first = firstOrNull()?.text ?: return null
    val path = first.removePrefix("diff --git a/").substringBefore(" b/")
    if (path.isBlank() || first != "diff --git a/$path b/$path") return null
    val headers = takeWhile { !it.text.startsWith("@@") }.map { it.text }
    return path.takeIf { "--- a/$path" in headers && "+++ b/$path" in headers }
}

private const val FILE_BOUNDARY = "diff --git "
private val headerPrefixes = listOf(FILE_BOUNDARY, "index ", "--- ", "+++ ")

private fun redundantHeader(line: PatchLine): Boolean =
    line.old == null &&
        line.new == null &&
        headerPrefixes.any(line.text::startsWith)

private val hunk = Regex("^@@ -([0-9]+)(?:,[0-9]+)? \\+([0-9]+)(?:,[0-9]+)? @@.*")

/** Preserve every Git header, binary marker, omission and no-newline record. Only match known paths. */
fun CodeReview.patches(): List<FilePatch> {
    val remaining = files.toMutableList()
    val groups = mutableListOf<FilePatch>()
    val buffer = mutableListOf<PatchLine>()

    fun flush() {
        if (buffer.isEmpty()) return
        val header = buffer.first().text
        val file =
            remaining.singleOrNull { candidate ->
                header == "diff --git a/${candidate.previous ?: candidate.path} b/${candidate.path}"
            }
        remaining.remove(file)
        val fallback = if (header.startsWith(FILE_BOUNDARY)) header else "Patch"
        val title = file?.path ?: buffer.inferredPath() ?: fallback
        groups += FilePatch(file, title, buffer.toList())
        buffer.clear()
    }
    var before = 0
    var after = 0
    var inHunk = false
    diff.lineSequence().forEach { text ->
        if (text.startsWith(FILE_BOUNDARY)) {
            flush()
            inHunk = false
        }
        val match = hunk.matchEntire(text)
        if (match != null) {
            before = match.groupValues[1].toIntOrNull() ?: 0
            after = match.groupValues[2].toIntOrNull() ?: 0
            inHunk = true
        }
        buffer +=
            when {
                !inHunk -> PatchLine(text)
                text.startsWith('+') -> PatchLine(text, new = after++)
                text.startsWith('-') -> PatchLine(text, old = before++)
                text.startsWith(' ') -> PatchLine(text, before++, after++)
                else -> PatchLine(text)
            }
    }
    if (diff.isNotBlank()) flush()
    remaining.forEach { groups += FilePatch(it, it.path, emptyList()) }
    return groups
}
