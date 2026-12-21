package com.gaiaframework.gaia

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.gaiaframework.gaia.core.model.SavedImageReference
import com.gaiaframework.gaia.core.ui.LocalNavigationGuard
import com.gaiaframework.gaia.core.ui.LocalOpenToolSettings
import com.gaiaframework.gaia.core.ui.NavigationGuard
import com.gaiaframework.gaia.core.ui.NavigationRequest
import com.gaiaframework.gaia.feature.chats.ChatsAction
import com.gaiaframework.gaia.feature.chats.ChatsScreen
import com.gaiaframework.gaia.feature.chats.ChatsViewModel
import com.gaiaframework.gaia.feature.settings.SettingsScreen

@Composable
internal fun NativeImageDraftChat(
    id: String,
    image: SavedImageReference,
    close: () -> Unit,
) {
    val parent = checkNotNull(LocalViewModelStoreOwner.current) as HasDefaultViewModelProviderFactory
    val owner = remember(id) { ImageDraftOwner(parent) }
    DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
    val viewModel: ChatsViewModel = hiltViewModel(viewModelStoreOwner = owner, key = "image-draft:$id")
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) { NativeImageDraftContent(image, viewModel, close) }
}

@Composable
internal fun NativeImageDraftContent(
    image: SavedImageReference,
    viewModel: ChatsViewModel,
    close: () -> Unit,
) {
    var settingsVisible by remember(viewModel) { mutableStateOf(false) }
    LaunchedEffect(viewModel, image.mediaId) { viewModel.onAction(ChatsAction.BeginImageDraft(image)) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            Column(Modifier.fillMaxSize()) {
                TextButton(onClick = close) { Text("Close new chat") }
                CompositionLocalProvider(LocalOpenToolSettings provides { settingsVisible = true }) {
                    Box(Modifier.weight(1f)) {
                        ChatsScreen(initialRoute = "chat/new", viewModel = viewModel)
                    }
                }
            }
        }
    }
    if (settingsVisible) ImageDraftSettings { settingsVisible = false }
}

@Composable
private fun ImageDraftSettings(close: () -> Unit) {
    val currentClose by rememberUpdatedState(close)
    val navigation =
        remember {
            NavigationGuard { request ->
                check(request == NavigationRequest.Back)
                currentClose()
            }
        }
    Dialog(
        onDismissRequest = navigation::back,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            Column(Modifier.fillMaxSize()) {
                TextButton(onClick = navigation::back) { Text("Back to image chat") }
                CompositionLocalProvider(LocalNavigationGuard provides navigation) {
                    Box(Modifier.weight(1f)) { SettingsScreen() }
                }
            }
        }
    }
}

private class ImageDraftOwner(
    parent: HasDefaultViewModelProviderFactory,
) : ViewModelStoreOwner,
    HasDefaultViewModelProviderFactory by parent {
    override val viewModelStore = ViewModelStore()
}
