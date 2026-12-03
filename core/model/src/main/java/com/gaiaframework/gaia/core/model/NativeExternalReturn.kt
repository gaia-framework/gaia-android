package com.gaiaframework.gaia.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
enum class NativeExternalFlow {
    ACCOUNT_ACCESS,
    INTEGRATION,
}

@Serializable
enum class NativeExternalStatus {
    SUCCESS,
    ERROR,
}

@Serializable
data class NativeExternalReturn(
    val generation: Long,
    val flow: NativeExternalFlow,
    val provider: String,
    val status: NativeExternalStatus,
    val errorMessage: String? = null,
    val errorCode: String? = null,
    @Transient val integrationTxnId: String? = null,
    @Transient val hostedAttemptId: Long? = null,
    val alreadyLinked: Boolean = false,
)
