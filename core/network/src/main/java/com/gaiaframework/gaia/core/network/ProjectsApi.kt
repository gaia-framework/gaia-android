package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.AssistantListDto
import com.gaiaframework.gaia.core.network.dto.ConversationDto
import com.gaiaframework.gaia.core.network.dto.ConversationListDto
import com.gaiaframework.gaia.core.network.dto.ModelCatalogDto
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

@Serializable
data class ProjectDto(
    val id: String,
    val name: String,
    val revision: Int,
    val memoryMode: String = "default",
    val instructions: String = "",
    val pinned: Boolean = false,
    val defaultAssistantId: String? = null,
)

@Serializable data class ProjectMemoryDto(val id: String, val content: String)

@Serializable
data class ProjectDocumentDto(
    val id: String,
    val sourceName: String?,
    val status: String,
    val originalAvailable: Boolean = false,
)

@Serializable
data class ProjectMemoryPage(val memories: List<ProjectMemoryDto>, val nextCursor: String? = null)

@Serializable
data class ProjectDocumentPage(val items: List<ProjectDocumentDto>, val hasMore: Boolean)

interface ProjectsApi {
    @GET("projects") suspend fun list(): List<ProjectDto>

    @POST("projects") suspend fun create(@Body body: JsonObject): ProjectDto

    @PATCH("projects/{id}")
    suspend fun patch(@Path("id") id: String, @Body body: JsonObject): ProjectDto

    @DELETE("projects/{id}") suspend fun delete(@Path("id") id: String)

    @GET("conversations") suspend fun chats(): ConversationListDto

    @POST("conversations") suspend fun chat(@Body body: JsonObject): ConversationDto

    @GET("assistants") suspend fun assistants(): AssistantListDto

    @GET("models?type=llm") suspend fun models(): ModelCatalogDto

    @PUT("projects/conversations/{id}")
    suspend fun move(@Path("id") id: String, @Body body: JsonObject)

    @GET("memories")
    suspend fun memories(
        @Query("projectId") project: String,
        @Query("cursor") cursor: String?,
        @Query("limit") limit: Int = 100,
    ): ProjectMemoryPage

    @GET("embeddings/documents")
    suspend fun documents(
        @Query("projectId") project: String,
        @Query("offset") offset: Int,
    ): ProjectDocumentPage

    @PUT("memories/{id}/project")
    suspend fun moveMemory(@Path("id") id: String, @Body body: JsonObject)

    @PUT("embeddings/documents/{id}/project")
    suspend fun moveDocument(@Path("id") id: String, @Body body: JsonObject)

    @DELETE("memories/{id}") suspend fun deleteMemory(@Path("id") id: String)

    @DELETE("embeddings/documents/{id}") suspend fun deleteDocument(@Path("id") id: String)

    @POST("embeddings/documents/{id}/retry") suspend fun retry(@Path("id") id: String)

    @retrofit2.http.Streaming
    @GET("embeddings/documents/{id}/content")
    suspend fun original(@Path("id") id: String): okhttp3.ResponseBody

    @Multipart
    @POST("embeddings/documents")
    suspend fun upload(@Part file: MultipartBody.Part, @Part("projectId") project: RequestBody)

    @POST("memories") suspend fun remember(@Body body: JsonObject)
}
