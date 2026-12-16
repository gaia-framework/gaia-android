package com.gaiaframework.gaia.feature.activity

import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.domain.features.ProjectsRepository
import com.gaiaframework.gaia.core.model.insights.InsightScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import javax.inject.Inject

class ActivityDestinations
    @Inject
    constructor(
        private val projects: ProjectsRepository,
        private val insights: InsightRepository,
    ) {
        internal suspend fun load(scope: InsightScope?) =
            coroutineScope {
                val projectList = async { runCatching { projects.list().associate { it.id to it.name } } }
                val assistants = async { runCatching { projects.assistants().associate { it.id to it.name } } }
                val goals = runCatching { scope?.let { insights.continuity(it).goals.filter { goal -> goal.state == "active" } }.orEmpty() }
                val availableProjects = projectList.await()
                val availableAssistants = assistants.await()
                ensureActive()
                Destinations(
                    availableProjects.getOrDefault(emptyMap()),
                    availableAssistants.getOrDefault(emptyMap()),
                    goals.getOrDefault(emptyList()),
                    incomplete = availableProjects.isFailure || availableAssistants.isFailure || goals.isFailure,
                )
            }
    }
