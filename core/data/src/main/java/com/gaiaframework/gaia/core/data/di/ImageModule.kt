package com.gaiaframework.gaia.core.data.di

import com.gaiaframework.gaia.core.data.features.NetworkImageCatalogRepository
import com.gaiaframework.gaia.core.data.features.NetworkImageMediaRepository
import com.gaiaframework.gaia.core.data.features.NetworkMediaCreationRepository
import com.gaiaframework.gaia.core.domain.features.ImageCatalogRepository
import com.gaiaframework.gaia.core.domain.features.ImageMediaRepository
import com.gaiaframework.gaia.core.domain.features.MediaCreationRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ImageModule {
    @Binds
    abstract fun creation(implementation: NetworkMediaCreationRepository): MediaCreationRepository

    @Binds @Singleton
    abstract fun catalog(implementation: NetworkImageCatalogRepository): ImageCatalogRepository

    @Binds @Singleton
    abstract fun media(implementation: NetworkImageMediaRepository): ImageMediaRepository
}
