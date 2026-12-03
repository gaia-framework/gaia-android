package com.gaiaframework.gaia.core.model

class GaiaServiceException(
    val statusCode: Int,
    val errorCode: String?,
    message: String,
    val retryable: Boolean? = null,
) : RuntimeException(message)
