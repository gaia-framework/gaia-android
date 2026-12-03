package com.gaiaframework.gaia.core.data.features

import okhttp3.HttpUrl

internal object ImageDeliveryUrlPolicy {
    fun isSafe(
        url: HttpUrl,
        allowLoopbackHttp: Boolean = false,
    ): Boolean =
        url.username.isEmpty() &&
            url.password.isEmpty() &&
            (url.isHttps || (allowLoopbackHttp && url.host in setOf("127.0.0.1", "localhost", "10.0.2.2")))
}
