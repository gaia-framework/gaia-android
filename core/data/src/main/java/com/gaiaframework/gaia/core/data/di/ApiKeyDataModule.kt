package com.gaiaframework.gaia.core.data.di

import com.gaiaframework.gaia.core.data.features.NetworkApiKeyRepository
import com.gaiaframework.gaia.core.domain.features.ApiKeyRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ApiKeyDataModule {
    @Binds @Singleton
    abstract fun bindApiKeyRepository(implementation: NetworkApiKeyRepository): ApiKeyRepository
}
