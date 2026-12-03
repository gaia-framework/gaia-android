package com.gaiaframework.gaia.core.data.di

import com.gaiaframework.gaia.core.data.features.NetworkCameraRepository
import com.gaiaframework.gaia.core.domain.features.CameraRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class CameraDataModule {
    @Binds abstract fun camera(repository: NetworkCameraRepository): CameraRepository
}
