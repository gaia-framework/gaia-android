package com.gaiaframework.gaia.core.data.di

import com.gaiaframework.gaia.core.data.features.NetworkDeskRepository
import com.gaiaframework.gaia.core.domain.features.DeskRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class DeskModule {
    @Binds
    abstract fun repository(implementation: NetworkDeskRepository): DeskRepository
}
