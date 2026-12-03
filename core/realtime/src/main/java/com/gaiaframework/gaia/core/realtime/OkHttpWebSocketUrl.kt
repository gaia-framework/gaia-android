package com.gaiaframework.gaia.core.realtime

import okhttp3.HttpUrl

/**
 * GAIA's WebSocket routes live at the API host root rather than below the versioned REST path.
 * OkHttp models those endpoints as HTTP(S) URLs and performs the protocol upgrade in
 * [okhttp3.OkHttpClient.newWebSocket], so rewriting an [HttpUrl] to ws(s) is also invalid.
 */
internal fun HttpUrl.newOkHttpWebSocketUrlBuilder(): HttpUrl.Builder =
    newBuilder()
        .encodedPath("/")
        .query(null)
        .fragment(null)
