package com.gaiaframework.gaia.feature.memory.identity

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.gaiaframework.gaia.core.model.IdentityVoiceRoute

@Composable
internal fun IdentityVoiceSupport(routes: Map<String, IdentityVoiceRoute>?) {
    if (routes == null) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Hide voice connection details" else "Voice support by connection")
    }
    if (!expanded) return
    Text("These capabilities apply to eligible calls when the relevant identity settings are enabled.")
    val labels = mapOf("managed" to "Managed call", "gateway" to "Gateway call", "direct" to "Direct provider connection")
    labels.forEach { (key, name) ->
        routes[key]?.let { flags ->
            val features =
                listOfNotNull(
                    "uses the profile".takeIf { flags.profile },
                    "offers journal tools".takeIf { flags.selfMemoryTools },
                    "can learn from finalized speech".takeIf { flags.learnsFromFinalSpeech },
                )
            Text(name + " · " + features.joinToString().ifEmpty { "No adaptive identity support" })
        }
    }
}
