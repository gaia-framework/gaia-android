package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.ImageCatalog
import com.gaiaframework.gaia.core.model.ToolFunction

interface ImageCatalogRepository {
    suspend fun discover(): ImageCatalog

    suspend fun functions(): List<ToolFunction> = discover().tools
}

object UnavailableImageCatalog : ImageCatalogRepository {
    override suspend fun discover(): ImageCatalog = ImageCatalog(discoveryFailed = true)
}
