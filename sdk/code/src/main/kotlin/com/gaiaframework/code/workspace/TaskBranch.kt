package com.gaiaframework.code

private val branchPart = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")
private val objectId = Regex("[a-fA-F0-9]{40}|[a-fA-F0-9]{64}")
private val deviceName = Regex("aux|prn|con|nul|lpt[0-9]|com[0-9]", RegexOption.IGNORE_CASE)

/** The host additionally checks for collisions and repository-specific restrictions. */
fun validTaskBranch(
    name: String,
    base: String? = null,
): Boolean {
    if (name.length !in 1..128 || name.equals(base, ignoreCase = true) || name.equals("HEAD", ignoreCase = true)) return false
    if (name.startsWith("refs/", ignoreCase = true) || ".." in name || objectId.matches(name)) return false
    return name.split('/').all {
        branchPart.matches(it) &&
            !it.endsWith('.') &&
            !it.endsWith(".lock", ignoreCase = true) &&
            !deviceName.matches(it.substringBefore('.'))
    }
}
