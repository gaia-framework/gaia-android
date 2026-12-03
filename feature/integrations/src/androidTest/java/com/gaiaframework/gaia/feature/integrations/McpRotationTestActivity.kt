package com.gaiaframework.gaia.feature.integrations

import android.os.Bundle
import android.os.Parcel
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory

class McpRotationTestActivity : ComponentActivity() {
    internal val repository = McpFixtureRepository()
    internal val model: McpViewModel by viewModels {
        viewModelFactory { initializer { McpViewModel(repository) } }
    }
    internal var savedBytes: ByteArray? = null
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { McpScreen(onBack = ::finish, viewModel = model) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("test-control", "rotation-state-control")
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(outState)
            savedBytes = parcel.marshall()
        } finally {
            parcel.recycle()
        }
    }
}
