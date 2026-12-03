package com.gaiaframework.gaia.core.data.di

import com.gaiaframework.gaia.core.data.computers.NetworkComputerRepository
import com.gaiaframework.gaia.core.domain.computers.ComputerRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class ComputersModule {
    @Binds
    abstract fun bindComputerRepository(implementation: NetworkComputerRepository): ComputerRepository
}
