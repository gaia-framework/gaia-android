package com.gaiaframework.gaia

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Development Debug only. Reinstalls the test-owned screen after real configuration recreation. */
class NativeWebSourcesFixtureActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent { content?.invoke() }
    }

    companion object {
        var content: (@Composable () -> Unit)? by mutableStateOf(null)
    }
}
