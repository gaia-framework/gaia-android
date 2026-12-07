package com.gaiaframework.gaia

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.gaiaframework.gaia.feature.tasks.WorkflowsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

private const val MAX_TEMPLATE_BYTES = 2 * 1024 * 1024

@Composable
internal fun workflowTemplatePicker(model: WorkflowsViewModel): () -> Unit {
    val resolver = LocalContext.current.applicationContext.contentResolver
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                model.readTemplateFile {
                    withContext(Dispatchers.IO) {
                        requireNotNull(resolver.openInputStream(uri)).use { stream ->
                            val bytes = ByteArrayOutputStream()
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val count = stream.read(buffer)
                                if (count < 0) break
                                require(bytes.size() + count <= MAX_TEMPLATE_BYTES) { "Choose a template under 2 MiB." }
                                bytes.write(buffer, 0, count)
                            }
                            bytes.toByteArray().decodeToString()
                        }
                    }
                }
            }
        }
    return { launcher.launch(arrayOf("application/json", "text/plain")) }
}

@Composable
internal fun workflowTemplateSaver(model: WorkflowsViewModel): (String) -> Unit {
    val resolver = LocalContext.current.applicationContext.contentResolver
    var pending by remember { mutableStateOf<String?>(null) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val template = pending
            pending = null
            if (uri != null) {
                model.writeTemplateFile {
                    val json = requireNotNull(template) { "Choose Save JSON file again." }
                    withContext(Dispatchers.IO) {
                        requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(json.encodeToByteArray()) }
                    }
                }
            }
        }
    return { template ->
        pending = template
        launcher.launch("workflow-template.json")
    }
}
