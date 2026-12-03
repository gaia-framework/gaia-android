package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.computers.ComputerRepository
import java.lang.reflect.Proxy

/** A Computer picker for test hosts without Hilt. It fails the test if the picker reaches the server. */
internal fun inertComputerPicker(): ComputerPickerViewModel =
    ComputerPickerViewModel(
        Proxy.newProxyInstance(ComputerRepository::class.java.classLoader, arrayOf(ComputerRepository::class.java)) { _, method, _ ->
            error("Unexpected Computer operation ${method.name}")
        } as ComputerRepository,
    )
