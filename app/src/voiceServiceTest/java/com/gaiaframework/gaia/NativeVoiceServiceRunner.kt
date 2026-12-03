package com.gaiaframework.gaia

import android.app.Application
import android.content.Context
import androidx.test.runner.AndroidJUnitRunner
import androidx.work.testing.WorkManagerTestInitHelper
import dagger.hilt.android.testing.HiltTestApplication

/** Enabled only by the explicit gaiaVoiceServiceAcceptance Gradle property. */
class NativeVoiceServiceRunner : AndroidJUnitRunner() {
    override fun newApplication(
        cl: ClassLoader?,
        name: String?,
        context: Context?,
    ): Application = super.newApplication(cl, HiltTestApplication::class.java.name, context)

    override fun callApplicationOnCreate(app: Application) {
        // Give this fixture a test database before retained jobs can start a service.
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        super.callApplicationOnCreate(app)
    }
}
