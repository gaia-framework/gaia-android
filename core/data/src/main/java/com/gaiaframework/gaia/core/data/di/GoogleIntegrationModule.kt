package com.gaiaframework.gaia.core.data.di

import com.gaiaframework.gaia.core.data.features.NetworkGoogleIntegrationRepository
import com.gaiaframework.gaia.core.domain.features.GoogleIntegrationRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class GoogleIntegrationModule {
    @Binds @Singleton
    abstract fun repository(implementation: NetworkGoogleIntegrationRepository): GoogleIntegrationRepository
}
