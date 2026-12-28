package com.gaiaframework.code

/** Keep task creation and voice delegation on the same wire contract. */
internal fun requireDelegation(
    mode: String?,
    edits: Boolean,
    workspace: String?,
) {
    require(mode == null || mode == "standard" || mode == "team")
    require(!edits || mode != null)
    require(workspace == null || edits && (workspace == "isolated" || workspace == "shared"))
}
