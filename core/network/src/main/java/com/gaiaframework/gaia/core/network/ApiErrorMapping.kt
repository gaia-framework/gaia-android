package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.model.GaiaServiceException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import retrofit2.HttpException

suspend inline fun <T> mappedApiCall(crossinline request: suspend () -> T): T =
    try {
        request()
    } catch (error: HttpException) {
        throw error.toGaiaServiceException()
    }

fun HttpException.toGaiaServiceException(): GaiaServiceException {
    val payload =
        response()?.errorBody()?.string()?.let { body ->
            runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        }
    val code = (payload?.get("code") as? JsonPrimitive)?.contentOrNull
    val message =
        listOf("error", "message")
            .firstNotNullOfOrNull { key -> (payload?.get(key) as? JsonPrimitive)?.contentOrNull }
            ?: "GAIA returned HTTP ${code()}."
    val retryable =
        (payload?.get("retryable") as? JsonPrimitive)?.booleanOrNull
            ?: ((payload?.get("details") as? JsonObject)?.get("retryable") as? JsonPrimitive)?.booleanOrNull
    return GaiaServiceException(statusCode = code(), errorCode = code, message = message, retryable = retryable)
}
