package com.gaiaframework.gaia.feature.auth

data class SignInServer(val label: String, val change: (() -> Unit)?)
