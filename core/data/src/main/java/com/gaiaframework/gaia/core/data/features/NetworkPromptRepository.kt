package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.PromptRepository
import com.gaiaframework.gaia.core.model.Prompt
import com.gaiaframework.gaia.core.network.PromptApi
import com.gaiaframework.gaia.core.network.dto.PromptDto
import com.gaiaframework.gaia.core.network.dto.SavePromptDto
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkPromptRepository @Inject constructor(private val api: PromptApi) : PromptRepository {
    override suspend fun prompts(): List<Prompt> = api.prompts().prompts.map(::mapPrompt)

    override suspend fun save(id: String?, name: String, description: String, template: String): Prompt {
        val body = SavePromptDto(name, description.takeIf(String::isNotBlank), PromptContentCodec.encode(template))
        val response = if (id == null) api.createPrompt(body) else api.updatePrompt(id, body)
        return mapPrompt(response.prompt)
    }

    override suspend fun delete(id: String) = api.deletePrompt(id)

    private fun mapPrompt(value: PromptDto): Prompt {
        val template = PromptContentCodec.decode(value.content)
        return Prompt(
            id = value.id,
            name = value.name,
            description = value.description,
            template = template,
            variables = PromptContentCodec.variables(template),
        )
    }
}
