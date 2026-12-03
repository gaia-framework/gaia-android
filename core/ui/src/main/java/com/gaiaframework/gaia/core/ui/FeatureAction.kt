package com.gaiaframework.gaia.core.ui

data class FeatureAction(
    val title: String,
    val supporting: String,
    val route: String = title,
)
