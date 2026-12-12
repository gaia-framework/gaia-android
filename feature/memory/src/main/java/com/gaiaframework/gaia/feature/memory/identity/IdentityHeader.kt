package com.gaiaframework.gaia.feature.memory.identity

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import com.gaiaframework.gaia.core.ui.LocalNavigationGuard
import com.gaiaframework.gaia.feature.memory.R

@Composable
internal fun IdentityHeader(name: String) {
    val navigation = LocalNavigationGuard.current
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    Row(verticalAlignment = Alignment.CenterVertically) {
        GaiaIconButton(stringResource(R.string.gaia_identity_navigate_up), Icons.AutoMirrored.Outlined.ArrowBack, {
            if (navigation != null) navigation.back() else dispatcher?.onBackPressed()
        })
        GaiaHeading("$name identity")
    }
    Text("Experiences and reflections that shape $name.", style = MaterialTheme.typography.bodyMedium)
}
