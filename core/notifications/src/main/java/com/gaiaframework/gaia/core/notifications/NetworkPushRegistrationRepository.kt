package com.gaiaframework.gaia.core.notifications

import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationRepository
import com.gaiaframework.gaia.core.network.NotificationApi
import com.gaiaframework.gaia.core.network.dto.RegisterPushEndpointDto
import com.gaiaframework.gaia.core.network.dto.UnregisterPushEndpointDto
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkPushRegistrationRepository @Inject constructor(
    private val api: NotificationApi,
) : PushRegistrationRepository {
    override suspend fun registerFcm(token: String, deviceId: String) {
        api.registerPushEndpoint(
            RegisterPushEndpointDto(
                provider = "fcm",
                deviceType = "android",
                deviceId = deviceId,
                address = token,
                subscription = emptyMap(),
                metadata = mapOf("client" to "gaia-android"),
            ),
        )
    }

    override suspend fun unregisterFcm(deviceId: String) {
        api.unregisterPushEndpoint(
            UnregisterPushEndpointDto(provider = "fcm", deviceId = deviceId),
        )
    }
}
