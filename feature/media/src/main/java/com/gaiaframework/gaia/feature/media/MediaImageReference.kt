package com.gaiaframework.gaia.feature.media

import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.model.SavedImageReference

internal fun MediaItem.imageReference() = SavedImageReference(id, previewUrl, name, mimeType, fileSize, urlExpiresAt)
