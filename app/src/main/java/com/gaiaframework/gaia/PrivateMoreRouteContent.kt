package com.gaiaframework.gaia

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.gaiaframework.gaia.feature.account.ApiKeysScreen
import com.gaiaframework.gaia.feature.account.ApiKeysViewModel
import com.gaiaframework.gaia.feature.computers.ComputersScreen
import com.gaiaframework.gaia.feature.projects.ProjectsScreen
import com.gaiaframework.gaia.feature.projects.ProjectsViewModel
import com.gaiaframework.gaia.feature.settings.SettingsScreen
import com.gaiaframework.gaia.feature.tasks.TasksScreen
import com.gaiaframework.gaia.feature.tasks.TasksViewModel
import com.gaiaframework.gaia.feature.tasks.WatchersScreen

@Composable
private fun NativeApiKeysScreen() {
    val vm: ApiKeysViewModel = hiltViewModel(key = "api-keys:${LocalPrivateFeatureScope.current}")
    ApiKeysScreen(viewModel = vm)
}

@Composable
internal fun PrivateMoreRouteContent(
    route: GaiaRoute,
    openRoute: (String) -> Unit,
) {
    when (route) {
        GaiaRoute.Projects ->
            SessionContent { owner ->
                val vm: ProjectsViewModel = hiltViewModel(viewModelStoreOwner = owner)
                ProjectsScreen(vm, openRoute, projectFilePicker(vm), projectFileSaver(vm))
            }
        is GaiaRoute.Watchers ->
            SessionContent { owner ->
                key(route.requestGeneration) {
                    WatchersScreen(hiltViewModel(viewModelStoreOwner = owner), openRoute, route.id)
                }
            }
        GaiaRoute.Tasks ->
            SessionContent { owner ->
                val vm: TasksViewModel = hiltViewModel(viewModelStoreOwner = owner)
                TasksScreen(openRoute, vm)
            }
        GaiaRoute.Computers -> SessionContent { owner -> ComputersScreen(hiltViewModel(viewModelStoreOwner = owner), openRoute) }
        is GaiaRoute.ComputerDesktop -> key(route.workspaceId) { ComputerDesktopScreen(route.workspaceId) }
        GaiaRoute.ApiKeys -> NativeApiKeysScreen()
        is GaiaRoute.Cameras -> NativeCamerasScreen(route.deviceId, openRoute)
        else -> SettingsScreen()
    }
}
