package com.gaiaframework.gaia.core.realtime

import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.realtime.live.AndroidLiveVoiceAudioFactory
import com.gaiaframework.gaia.core.realtime.live.LiveVoiceAudioFactory
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class VoiceModule {
    @Binds
    abstract fun audioFactory(factory: AndroidLiveVoiceAudioFactory): LiveVoiceAudioFactory

    @Binds
    abstract fun voiceSessions(controller: VoiceSessionController): VoiceSessions
}
