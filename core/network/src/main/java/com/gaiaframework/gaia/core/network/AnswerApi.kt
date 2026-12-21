package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.AnswerSelectionsDto
import com.gaiaframework.gaia.core.network.dto.ReviewPageDto
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

private const val STATE_PATH = "conversations/{conversation}/messages/{message}/interactive-state/{invocation}"

interface AnswerApi {
    @GET(STATE_PATH)
    suspend fun loadSelections(
        @Path("conversation") conversation: String,
        @Path("message") message: String,
        @Path("invocation") invocation: String,
    ): AnswerSelectionsDto

    @PUT(STATE_PATH)
    suspend fun saveSelections(
        @Path("conversation") conversation: String,
        @Path("message") message: String,
        @Path("invocation") invocation: String,
        @Body selections: AnswerSelectionsDto,
    ): AnswerSelectionsDto

    @GET("me/activity?section=now")
    suspend fun activeReviews(
        @Query("cursor") cursor: String?,
    ): ReviewPageDto
}
