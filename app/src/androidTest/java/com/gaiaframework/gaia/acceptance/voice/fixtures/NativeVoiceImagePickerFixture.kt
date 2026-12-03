package com.gaiaframework.gaia

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/** Only the OS picker result is deterministic; production URI decoding/upload/composer stay real. */
internal class NativeVoiceImagePickerFixture(
    context: Context,
    codes: List<String> = listOf("LANTERN-926"),
) : ActivityResultRegistryOwner,
    AutoCloseable {
    private val directory = File(context.cacheDir, "media_exports/live-${UUID.randomUUID()}").also { check(it.mkdirs()) }
    private val files = codes.indices.map { File(directory, "verification-$it.png") }
    val exportFile = File(directory, "recordings.zip")
    private val uris =
        codes.mapIndexed { index, code ->
            val bitmap = Bitmap.createBitmap(800, 200, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            canvas.drawText(
                code,
                40f,
                120f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    textSize = 70f
                },
            )
            files[index].outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
            FileProvider.getUriForFile(context, "${context.packageName}.files", files[index])
        }
    override val activityResultRegistry =
        object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                if (contract is ActivityResultContracts.CreateDocument) {
                    check(exportFile.createNewFile())
                    dispatchResult(requestCode, FileProvider.getUriForFile(context, "${context.packageName}.files", exportFile))
                } else {
                    dispatchResult(requestCode, uris)
                }
            }
        }

    override fun close() {
        files.forEach { it.delete() }
        exportFile.delete()
        directory.delete()
    }
}
