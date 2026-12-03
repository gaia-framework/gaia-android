package com.gaiaframework.gaia.core.realtime.live

import javax.inject.Inject

class LiveVoiceMediaFactory
    @Inject
    constructor(
        val pcm: LiveVoiceAudioFactory,
        val rooms: LiveKitVoiceAudioFactory?,
    )
