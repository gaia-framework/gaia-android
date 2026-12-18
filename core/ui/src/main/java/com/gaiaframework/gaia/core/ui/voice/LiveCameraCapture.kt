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
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import com.gaiaframework.gaia.core.model.VoiceVideoFrame
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** One opt-in, foreground-only camera binding. This never runs in the microphone service. */
internal class LiveCameraCapture(
    context: Context,
    private val owner: LifecycleOwner,
    private val viewfinder: PreviewView,
    private val streamFps: Int?,
    private val onFrame: (VoiceVideoFrame) -> Unit,
    private val onFailure: () -> Unit,
) : AutoCloseable {
    private val main = ContextCompat.getMainExecutor(context)
    private val worker = Executors.newSingleThreadExecutor()
    private val provider = ProcessCameraProvider.getInstance(context)
    private val busy = AtomicBoolean()
    private var bound: ProcessCameraProvider? = null
    private var cameraState: androidx.lifecycle.LiveData<CameraState>? = null
    private val observer = Observer<CameraState> { if (it.error != null) fail() }
    private var preview: Preview? = null
    private var encoder: LiveCameraEncoder? = null
    private var rate = streamFps
    private val cadence = LiveCameraCadence()

    @Volatile private var closed = false

    private val resolution =
        ResolutionSelector
            .Builder()
            .setResolutionStrategy(
                ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER),
            ).build()

    private val analysis =
        ImageAnalysis
            .Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageRotationEnabled(streamFps != null)
            .setResolutionSelector(resolution)
            .build()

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
                        val finder = createPreview(cameras, selector, rotation)
                        preview = finder
                        finder.setSurfaceProvider(viewfinder.surfaceProvider)
                        analysis.setAnalyzer(worker, ::analyze)
                        cameraState = cameras.bindToLifecycle(owner, selector, finder, analysis).cameraInfo.cameraState
                        cameraState?.observe(owner, observer)
                    }.onFailure { fail() }
                }
            },
            main,
        )
    }

    private fun createPreview(
        cameras: ProcessCameraProvider,
        selector: CameraSelector,
        rotation: Int,
    ): Preview {
        val target = maxOf(streamFps ?: 30, 30)
        val range =
            cameras
                .getCameraInfo(selector)
                .supportedFrameRateRanges
                .filter { it.upper <= target }
                .maxWithOrNull(compareBy({ it.upper }, { it.lower }))
        val builder = Preview.Builder().setTargetRotation(rotation).setResolutionSelector(resolution)
        range?.let {
            builder.setTargetFrameRate(it)
            rate = streamFps?.coerceAtMost(it.upper)
        }
        return builder.build()
    }

    private fun canShare(): Boolean = !closed && owner.lifecycle.currentState == Lifecycle.State.RESUMED

    private fun analyze(image: ImageProxy) {
        image.use {
            val nowUs = SystemClock.elapsedRealtimeNanos() / 1_000
            if (closed || busy.get() || !cadence.ready(nowUs)) return
            val result = runCatching { nextFrame(it, nowUs) }
            if (result.isSuccess && result.getOrNull() == null) return
            busy.set(true)
            main.execute {
                busy.set(false)
                if (canShare()) result.fold({ frame -> frame?.let(onFrame) }, { fail() })
            }
        }
    }

    private fun nextFrame(
        image: ImageProxy,
        nowUs: Long,
    ): VoiceVideoFrame? {
        val fps = rate
        if (fps != null) {
            try {
                val active = encoder ?: LiveCameraEncoder(image.width, image.height, fps).also { encoder = it }
                cadence.accept(nowUs, active.fps)
                return active.encode(image, nowUs)
            } catch (_: Exception) {
                encoder?.close()
                encoder = null
                rate = null
            }
        }
        cadence.accept(nowUs, 1)
        return image.jpeg()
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
        // Other features may also use CameraX. Only detach our own use cases.
        preview?.let {
            it.setSurfaceProvider(null)
            bound?.unbind(it, analysis)
        }
        worker.execute { encoder?.close() }
        worker.shutdown()
    }
}

/** Keep fractional-frame jitter from halving the stream rate. Don't catch up after a stalled camera. */
internal class LiveCameraCadence {
    private var nextUs = 0L

    fun ready(nowUs: Long): Boolean = nowUs >= nextUs

    fun accept(
        nowUs: Long,
        fps: Int,
    ) {
        val period = 1_000_000L / fps
        nextUs = if (fps == 1) nowUs + period else maxOf(nextUs + period, nowUs + period - 5_000)
    }
}

/** Sample and rotate only the selected frame. Limit bandwidth to leave room for microphone audio. */
private fun ImageProxy.jpeg(): VoiceVideoFrame.Jpeg {
    val original = toBitmap()
    val scale = (640f / maxOf(width, height)).coerceAtMost(1f)
    val transform =
        Matrix().apply {
            postScale(scale, scale)
            postRotate(imageInfo.rotationDegrees.toFloat())
        }
    val bitmap = Bitmap.createBitmap(original, 0, 0, width, height, transform, true)
    if (bitmap !== original) original.recycle()

    try {
        val buffer = ByteArrayOutputStream()
        for (quality in listOf(64, 44, 28)) {
            buffer.reset()
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, buffer))
            if (buffer.size() <= 65_536) return VoiceVideoFrame.Jpeg(buffer.toByteArray())
        }
        error("Unable to prepare a bounded camera frame.")
    } finally {
        bitmap.recycle()
    }
}
