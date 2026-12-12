@file:Suppress("FunctionNaming")

package com.gaiaframework.gaia.feature.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaMark
import com.gaiaframework.gaia.core.designsystem.GaiaPageTheme

@Composable
fun SignInScreen(
    onSignIn: () -> Unit,
    errorMessage: String? = null,
    modifier: Modifier = Modifier,
    primaryLabel: String? = null,
    server: SignInServer? = null,
) {
    GaiaPageTheme {
        SignInContent(onSignIn, errorMessage, modifier, primaryLabel, server)
    }
}

@Composable
private fun SignInContent(
    onSignIn: () -> Unit,
    errorMessage: String?,
    modifier: Modifier,
    primaryLabel: String?,
    server: SignInServer?,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier =
            modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(28.dp),
    ) {
        GaiaMark(Modifier.size(88.dp))
        Spacer(Modifier.height(20.dp))
        Text(
            stringResource(R.string.gaia_auth_gaia),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.displaySmall,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            stringResource(R.string.gaia_auth_sign_in_description),
            modifier = Modifier.widthIn(max = 360.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(28.dp))
        server?.label?.let {
            Text(it, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
        }
        Button(onClick = onSignIn, modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth().heightIn(min = 52.dp)) {
            Text(primaryLabel ?: stringResource(R.string.gaia_auth_sign_in_to_gaia))
        }
        server?.change?.let { TextButton(onClick = it) { Text("Change server") } }
        errorMessage?.let {
            Spacer(Modifier.height(16.dp))
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 360.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}
