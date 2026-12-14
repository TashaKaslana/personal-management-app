package com.example.personal_management_app.data.remote

import retrofit2.Response
import retrofit2.http.POST
import retrofit2.http.Path

interface NoteRealtimeApi {
    @POST("notes/{id}/realtime/token")
    suspend fun issueToken(
        @Path("id") id: String,
    ): Response<ApiResponse<AblyTokenRequestDto>>
}
