package com.gaiaframework.gaia.core.ui

/** A catalog entry. IDs, rather than labels, are returned to the owning feature. */
data class GaiaChoice(
    val id: String,
    val title: String,
    val detail: String = "",
)
