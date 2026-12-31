package com.gaiaframework.gaia.core.data.di

import com.gaiaframework.gaia.core.data.features.NetworkDeskRepository
import com.gaiaframework.gaia.core.domain.features.DeskRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
fun interface DeskModule {
    @Binds
    fun repository(implementation: NetworkDeskRepository): DeskRepository
}
