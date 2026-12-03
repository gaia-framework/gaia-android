package com.gaiaframework.gaia.core.data.di

import com.gaiaframework.gaia.core.data.features.NetworkAccountRemovalRepository
import com.gaiaframework.gaia.core.domain.features.AccountRemovalRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class AccountRemovalModule {
    @Binds
    abstract fun removal(implementation: NetworkAccountRemovalRepository): AccountRemovalRepository
}
