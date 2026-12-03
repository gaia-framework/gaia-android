package com.gaiaframework.gaia.core.data.features

import java.io.File

/** Only temporary camera handoff files owned by the chat capture launcher, never user photos. */
internal fun cleanCameraCaptures(
    cache: File,
    all: Boolean,
    now: Long = System.currentTimeMillis(),
) {
    File(cache, "chat_capture")
        .listFiles()
        ?.filter {
            it.isFile && it.name.startsWith("gaia-camera-") && it.name.endsWith(".jpg")
        }?.forEach {
            if (all || now - it.lastModified() >= CAMERA_CAPTURE_LIFETIME) it.delete()
        }
}

private const val CAMERA_CAPTURE_LIFETIME = 10 * 60 * 1000L
