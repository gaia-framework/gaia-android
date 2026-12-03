package com.gaiaframework.gaia.core.data.di

import com.gaiaframework.gaia.core.data.features.NetworkMicrosoftIntegrationRepository
import com.gaiaframework.gaia.core.domain.features.MicrosoftIntegrationRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class MicrosoftIntegrationModule {
    @Binds @Singleton
    abstract fun repository(implementation: NetworkMicrosoftIntegrationRepository): MicrosoftIntegrationRepository
}
