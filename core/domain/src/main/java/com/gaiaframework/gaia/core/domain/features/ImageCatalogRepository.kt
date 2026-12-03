package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.ImageCatalog

interface ImageCatalogRepository {
    suspend fun discover(): ImageCatalog
}

object UnavailableImageCatalog : ImageCatalogRepository {
    override suspend fun discover(): ImageCatalog = ImageCatalog(discoveryFailed = true)
}
