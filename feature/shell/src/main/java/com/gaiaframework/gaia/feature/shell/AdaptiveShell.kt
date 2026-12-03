@file:Suppress("FunctionNaming")

package com.gaiaframework.gaia.feature.shell

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldValue
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun AdaptiveShell(
    current: TopLevelDestination,
    onDestination: (TopLevelDestination) -> Unit,
    modifier: Modifier = Modifier,
    hideBottomNavigation: Boolean = false,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val layout =
            if (maxWidth < 600.dp || maxHeight < 480.dp) {
                NavigationSuiteType.NavigationBar
            } else {
                NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfo())
            }
        DestinationScaffold(current, onDestination, layout, hideBottomNavigation, content)
    }
}

@Composable
private fun DestinationScaffold(
    current: TopLevelDestination,
    onDestination: (TopLevelDestination) -> Unit,
    layout: NavigationSuiteType,
    hideBottomNavigation: Boolean,
    content: @Composable () -> Unit,
) {
    val largeText = LocalDensity.current.fontScale > 1.3f
    val hidden = hideBottomNavigation && layout == NavigationSuiteType.NavigationBar
    val navigation =
        rememberNavigationSuiteScaffoldState(
            if (hidden) NavigationSuiteScaffoldValue.Hidden else NavigationSuiteScaffoldValue.Visible,
        )
    LaunchedEffect(hidden) {
        if (hidden) navigation.hide() else navigation.show()
    }
    NavigationSuiteScaffold(
        layoutType = layout,
        state = navigation,
        navigationSuiteItems = {
            TopLevelDestination.entries.forEach { destination ->
                item(
                    icon = { Icon(destination.icon(), contentDescription = null) },
                    label = {
                        Text(
                            stringResource(destination.labelResource),
                            modifier = if (largeText) Modifier else Modifier.widthIn(max = 64.dp),
                            textAlign = if (largeText) TextAlign.Start else TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = if (largeText) Int.MAX_VALUE else 1,
                            overflow = if (largeText) TextOverflow.Clip else TextOverflow.Ellipsis,
                        )
                    },
                    selected = destination == current,
                    onClick = { onDestination(destination) },
                )
            }
        },
        content = content,
    )
}

private fun TopLevelDestination.icon(): ImageVector =
    when (this) {
        TopLevelDestination.HOME -> Icons.Outlined.Home
        TopLevelDestination.CHATS -> Icons.Outlined.ChatBubbleOutline
        TopLevelDestination.VOICE -> Icons.Outlined.RecordVoiceOver
        TopLevelDestination.CREATE -> Icons.Outlined.AddCircleOutline
        TopLevelDestination.MORE -> Icons.Outlined.MoreHoriz
    }
