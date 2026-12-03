package com.gaiaframework.gaia.feature.computers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.computers.Computer
import com.gaiaframework.gaia.core.model.computers.ComputerOffer
import com.gaiaframework.gaia.core.model.computers.ComputerResources
import java.net.URLEncoder

@Composable
internal fun SectionHeading(text: String) {
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
}

@Composable
internal fun ComputerCard(content: @Composable () -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
internal fun OfferCard(offer: ComputerOffer, action: String, enabled: Boolean, onClick: () -> Unit) {
    ComputerCard {
        Text(offer.name, style = MaterialTheme.typography.titleMedium)
        offer.location?.let { SupportingText(it) }
        ResourceDetails(offer.resources)
        offer.costEstimate?.let { SupportingText(it) }
        FilledTonalButton(onClick = onClick, enabled = enabled) { Text(action) }
    }
}

@Composable
internal fun DefaultLabel() {
    Text("Account default", color = MaterialTheme.colorScheme.primary)
}

@Composable
internal fun SupportingText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

internal fun actions(computer: Computer): List<String> = when (computer.status) {
    "starting" -> if (computer.canCancelStart) listOf("stop") else emptyList()
    "ready" -> listOf("drain", "stop")
    "draining" -> listOf("start", "stop")
    "stopped" -> if (computer.location != null) listOf("start") else listOf("start", "delete")
    else -> emptyList()
}

internal fun Computer.actionLabel(action: String): String =
    if (action == "stop" && canCancelStart) "Cancel start" else displayName(action)

@Composable
internal fun ComputerDetails(computer: Computer) {
    val state = computer.displayState
    val label = when (state) {
        "offline" -> "Computer offline"
        "revoked" -> "Machine access revoked"
        "recovery_required" -> "Recovery required"
        else -> if (computer.capacityLimit == null) displayName(state) else "Waiting for capacity"
    }
    SupportingText(listOfNotNull(label, computer.location).joinToString(" · "))
    when (state) {
        "offline" -> SupportingText("Check that the VM and its GAIA agent are running, then refresh.")
        "revoked" -> SupportingText("Ask your operator about retained files or choose another Computer.")
        "recovery_required" -> SupportingText(
            "Give your operator the Computer ID and affected Run so they can check the agent and retained disk.",
        )
    }
    ResourceDetails(computer.resources)
}

@Composable
private fun ResourceDetails(resources: ComputerResources?) {
    if (resources == null) return

    val cpu = (resources.workspaceCpuMillis / 1000.0).toString().removeSuffix(".0")
    val memory = resources.workspaceMemoryBytes / (1024 * 1024)
    SupportingText("Per workspace · $cpu vCPU · $memory MiB RAM")

    val hardware = if (resources.vcpus != null && resources.memoryGiB != null) {
        "${resources.vcpus} vCPU · ${resources.memoryGiB.toString().removeSuffix(".0")} GiB RAM"
    } else {
        resources.vmSize
    }
    val storage = resources.diskSizeGiB?.let { "$it GiB retained disk" }
        ?: resources.workspaceStorageGiB?.let { "$it GiB workspace storage" }
    val machine = listOfNotNull(hardware, storage).joinToString(" · ")
    if (machine.isNotEmpty()) SupportingText(machine)
}

internal fun displayName(value: String): String = value.replace('_', ' ').replaceFirstChar { it.uppercase() }

internal fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
