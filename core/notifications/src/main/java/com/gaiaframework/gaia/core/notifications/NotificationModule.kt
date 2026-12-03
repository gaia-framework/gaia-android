package com.gaiaframework.gaia.core.notifications

import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationRepository
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationCoordinator
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class NotificationModule {
    @Binds
    @Singleton
    abstract fun bindPushRegistrationRepository(implementation: NetworkPushRegistrationRepository): PushRegistrationRepository

    @Binds
    @Singleton
    abstract fun bindPushRegistrationCoordinator(implementation: FcmRegistrationCoordinator): PushRegistrationCoordinator
}
