package com.gaiaframework.gaia.core.data.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class SpeechExportScope

/** Temporary sharing cleanup belongs to the application, not a screen or repository instance. */
@Module
@InstallIn(SingletonComponent::class)
object SpeechScopeModule {
    @Provides
    @Singleton
    @SpeechExportScope
    fun provideSpeechExportScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}
