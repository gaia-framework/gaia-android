package com.gaiaframework.gaia

import android.content.Context
import com.gaiaframework.gaia.core.data.features.insights.ActiveInsightServer
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Module
@InstallIn(SingletonComponent::class)
object InsightServerModule {
    @Provides
    fun activeServer(
        @ApplicationContext context: Context,
        configuration: EnvironmentConfiguration,
    ) = ActiveInsightServer {
        // Server setup runs in a separate process. A change takes effect before this process restarts.
        withContext(Dispatchers.IO) {
            val selected = SelectedServer.read(context) ?: return@withContext false
            selected.generation == configuration.serverGeneration && selected.api + "/" == configuration.apiBaseUrl
        }
    }
}
