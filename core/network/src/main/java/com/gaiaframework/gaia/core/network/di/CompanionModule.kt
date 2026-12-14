package com.gaiaframework.gaia.core.network.di

import com.gaiaframework.gaia.core.network.CompanionApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import retrofit2.Retrofit

@Module
@InstallIn(SingletonComponent::class)
object CompanionModule {
    @Provides
    fun companionApi(retrofit: Retrofit): CompanionApi = retrofit.create(CompanionApi::class.java)
}
