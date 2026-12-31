package com.gaiaframework.gaia.core.realtime.transcription

import com.gaiaframework.gaia.core.domain.features.LiveTranscriptionFactory
import com.gaiaframework.gaia.core.domain.features.TranscriptionAudioInput
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
interface TranscriptionModule {
    @Binds fun audio(input: AndroidTranscriptionAudioInput): TranscriptionAudioInput

    @Binds fun live(factory: NetworkLiveTranscriptionFactory): LiveTranscriptionFactory
}
