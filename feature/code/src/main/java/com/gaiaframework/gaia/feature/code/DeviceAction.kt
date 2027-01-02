package com.gaiaframework.gaia.feature.code

import com.gaiaframework.code.PairedDevice

internal sealed interface DeviceAction {
    data object Load : DeviceAction

    class Approve(
        val device: PairedDevice,
        val untilRemoved: Boolean,
    ) : DeviceAction

    class Remove(
        val device: PairedDevice,
    ) : DeviceAction
}
