package com.gaiaframework.gaia.core.domain.notifications

import kotlinx.coroutines.flow.StateFlow

interface PushRegistrationRepository {
    suspend fun registerFcm(token: String, deviceId: String)

    suspend fun unregisterFcm(deviceId: String)
}

interface PushRegistrationCoordinator {
    val state: StateFlow<PushRegistrationState>

    fun start()

    suspend fun sync()

    suspend fun onNewToken(token: String)
}

data class PushRegistrationState(
    val status: PushRegistrationStatus = PushRegistrationStatus.IDLE,
    val message: String? = null,
)

enum class PushRegistrationStatus {
    IDLE,
    SYNCING,
    REGISTERED,
    DISABLED,
    UNAVAILABLE,
    ERROR,
}
