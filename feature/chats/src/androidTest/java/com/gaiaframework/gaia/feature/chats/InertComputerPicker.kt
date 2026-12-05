package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.computers.ComputerRepository
import java.lang.reflect.Proxy

internal fun inertComputerPicker() = ComputerPickerViewModel(unexpectedComputerRepository())

/** A fixture can delegate unrelated operations here so unexpected backend calls fail the test. */
internal fun unexpectedComputerRepository(): ComputerRepository =
    Proxy.newProxyInstance(ComputerRepository::class.java.classLoader, arrayOf(ComputerRepository::class.java)) { _, method, _ ->
        error("Unexpected Computer operation ${method.name}")
    } as ComputerRepository
