package com.gaiaframework.gaia.core.realtime

import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class UserEventModule {
    @Binds
    @Singleton
    abstract fun bindUserEventRepository(implementation: UserEventSocket): UserEventRepository
}
