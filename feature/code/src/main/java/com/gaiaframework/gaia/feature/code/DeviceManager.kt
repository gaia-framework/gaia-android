package com.gaiaframework.gaia.feature.code

import com.gaiaframework.code.CodeDevices
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.PairedDevice
import com.gaiaframework.gaia.core.domain.features.AccountRepository

/** Lives only inside the current Assistant login and shares its authenticated transport. */
internal class DeviceManager(
    private val devices: CodeDevices?,
    private val accounts: AccountRepository?,
    private val canPair: () -> Boolean,
) {
    val server = devices?.server

    suspend fun account() = accounts?.profile()?.email

    suspend fun duration(): Int? = devices?.policy()?.takeIf { it.enabled }?.idleDays

    suspend fun perform(action: DeviceAction): List<PairedDevice> {
        if (!canPair()) throw CodeFailure(403)
        val client = devices ?: throw CodeFailure(404)
        return when (action) {
            DeviceAction.Load -> client.list()
            is DeviceAction.Remove -> client.remove(action.device)
            is DeviceAction.Approve -> client.approve(action.device, action.untilRemoved)
        }
    }
}
