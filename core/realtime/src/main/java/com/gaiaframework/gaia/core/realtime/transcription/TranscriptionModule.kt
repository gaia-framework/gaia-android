package com.gaiaframework.gaia.core.realtime.transcription

import com.gaiaframework.gaia.core.domain.features.LiveTranscriptionFactory
import com.gaiaframework.gaia.core.domain.features.TranscriptionAudioInput
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class TranscriptionModule {
    @Binds abstract fun audio(input: AndroidTranscriptionAudioInput): TranscriptionAudioInput

    @Binds abstract fun live(factory: NetworkLiveTranscriptionFactory): LiveTranscriptionFactory
}
