package com.gaiaframework.gaia

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

internal fun captureVisual(name: String) {
    if (InstrumentationRegistry.getArguments().getString("captureParity") != "true") return
    val test = InstrumentationRegistry.getInstrumentation()
    val image = requireNotNull(test.uiAutomation.takeScreenshot())
    try {
        val output = File(test.targetContext.cacheDir, "parity-$name.png")
        output.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    } finally {
        image.recycle()
    }
}
