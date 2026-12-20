package com.gaiaframework.gaia.core.data.features

// The legacy defaults object cannot contain a contacts key.
internal fun Map<String, String>.withContactDefault(accountId: String?): Map<String, String> =
    if (accountId.isNullOrBlank()) this else this + ("contacts" to accountId)
