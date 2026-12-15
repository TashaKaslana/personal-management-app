package com.example.personal_management_app.data.remote

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

interface FeedbackApi {
    @POST("feedbacks")
    suspend fun createFeedback(
        @Body request: CreateFeedbackRequest,
    ): Response<ApiResponse<FeedbackDto>>

    @GET("feedbacks/me")
    suspend fun getMyFeedbacks(): Response<ApiResponse<List<FeedbackDto>>>

    @GET("feedbacks/user/{userId}")
    suspend fun getFeedbacksByUserId(
        @Path("userId") userId: String,
    ): Response<ApiResponse<List<FeedbackDto>>>

    @GET("feedbacks/{id}")
    suspend fun getFeedbackById(
        @Path("id") id: String,
    ): Response<ApiResponse<FeedbackDto>>
}
