package com.gaiaframework.gaia.core.ui.voice

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** One opt-in, foreground-only camera binding. This never runs in the microphone service. */
internal class LiveCameraCapture(
    context: Context,
    private val owner: LifecycleOwner,
    private val onFrame: (Bitmap, ByteArray) -> Unit,
    private val onFailure: () -> Unit,
) : AutoCloseable {
    private val main = ContextCompat.getMainExecutor(context)
    private val worker = Executors.newSingleThreadExecutor()
    private val provider = ProcessCameraProvider.getInstance(context)
    private val busy = AtomicBoolean()
    private var bound: ProcessCameraProvider? = null
    private var cameraState: androidx.lifecycle.LiveData<CameraState>? = null
    private val observer = Observer<CameraState> { if (it.error != null) fail() }
    private var nextFrameAt = 0L

    @Volatile private var closed = false

    private val analysis =
        ImageAnalysis
            .Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setResolutionSelector(
                ResolutionSelector
                    .Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER),
                    ).build(),
            ).build()

    fun start(
        front: Boolean,
        rotation: Int,
    ) {
        analysis.targetRotation = rotation
        provider.addListener(
            {
                if (canShare()) {
                    runCatching {
                        val cameras = provider.get()
                        bound = cameras
                        val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                        analysis.setAnalyzer(worker, ::analyze)
                        cameraState = cameras.bindToLifecycle(owner, selector, analysis).cameraInfo.cameraState
                        cameraState?.observe(owner, observer)
                    }.onFailure { fail() }
                }
            },
            main,
        )
    }

    private fun canShare(): Boolean = !closed && owner.lifecycle.currentState == Lifecycle.State.RESUMED

    private fun analyze(image: ImageProxy) {
        image.use {
            val now = SystemClock.elapsedRealtime()
            if (closed || now < nextFrameAt || !busy.compareAndSet(false, true)) return
            nextFrameAt = now + 1_000
            val result = runCatching { it.cameraFrame() }

            main.execute {
                busy.set(false)
                if (canShare()) result.fold({ (bitmap, jpeg) -> onFrame(bitmap, jpeg) }, { fail() })
            }
        }
    }

    private fun fail() {
        if (closed) return
        close()
        onFailure()
    }

    override fun close() {
        if (closed) return
        closed = true
        cameraState?.removeObserver(observer)
        analysis.clearAnalyzer()
        // Other features may also use CameraX. Only detach our own analysis use case.
        bound?.unbind(analysis)
        worker.shutdown()
    }
}

/** Sample and rotate only the selected frame. Limit bandwidth to leave room for microphone audio. */
private fun ImageProxy.cameraFrame(): Pair<Bitmap, ByteArray> {
    val original = toBitmap()
    val scale = (640f / maxOf(width, height)).coerceAtMost(1f)
    val transform =
        Matrix().apply {
            postScale(scale, scale)
            postRotate(imageInfo.rotationDegrees.toFloat())
        }
    val bitmap = Bitmap.createBitmap(original, 0, 0, width, height, transform, true)
    if (bitmap !== original) original.recycle()

    val buffer = ByteArrayOutputStream()
    for (quality in listOf(64, 44, 28)) {
        buffer.reset()
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, buffer))
        if (buffer.size() <= 65_536) return bitmap to buffer.toByteArray()
    }
    error("Unable to prepare a bounded camera frame.")
}
