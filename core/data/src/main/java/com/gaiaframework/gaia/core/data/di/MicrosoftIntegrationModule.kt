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
fun interface MicrosoftIntegrationModule {
    @Binds @Singleton
    fun repository(implementation: NetworkMicrosoftIntegrationRepository): MicrosoftIntegrationRepository
}
