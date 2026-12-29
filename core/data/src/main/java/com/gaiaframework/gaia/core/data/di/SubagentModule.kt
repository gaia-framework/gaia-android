package com.gaiaframework.gaia.core.data.di

import com.gaiaframework.gaia.core.data.chat.NetworkAgentTeamRepository
import com.gaiaframework.gaia.core.data.chat.NetworkSubagentRepository
import com.gaiaframework.gaia.core.domain.chat.AgentTeamRepository
import com.gaiaframework.gaia.core.domain.chat.SubagentRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
interface SubagentModule {
    @Binds
    @Singleton
    fun bindTeams(implementation: NetworkAgentTeamRepository): AgentTeamRepository

    @Binds
    @Singleton
    fun bindSubagentRepository(implementation: NetworkSubagentRepository): SubagentRepository
}
