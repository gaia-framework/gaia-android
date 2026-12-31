package com.gaiaframework.gaia.core.notifications

import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationCoordinator
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
interface NotificationModule {
    @Binds
    @Singleton
    fun bindPushRegistrationRepository(implementation: NetworkPushRegistrationRepository): PushRegistrationRepository

    @Binds
    @Singleton
    fun bindPushRegistrationCoordinator(implementation: FcmRegistrationCoordinator): PushRegistrationCoordinator
}
