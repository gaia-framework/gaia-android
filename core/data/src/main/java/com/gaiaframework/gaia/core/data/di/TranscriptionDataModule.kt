package com.gaiaframework.gaia.core.data.di

import com.gaiaframework.gaia.core.data.features.NetworkTranscriptionRepository
import com.gaiaframework.gaia.core.domain.features.TranscriptionRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
fun interface TranscriptionDataModule {
    @Binds @Singleton
    fun bindTranscriptionRepository(implementation: NetworkTranscriptionRepository): TranscriptionRepository
}
