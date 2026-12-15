package com.example.personal_management_app.data.remote

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

interface MediaApi {
    @POST("media/presign-upload")
    suspend fun presignUpload(
        @Body request: PresignUploadRequest,
    ): Response<ApiResponse<PresignUploadResponse>>

    @POST("media/{id}/confirm")
    suspend fun confirmUpload(
        @Path("id") id: String,
    ): Response<ApiResponse<ConfirmMediaResponse>>

    @GET("media/{id}/presign-download")
    suspend fun presignDownload(
        @Path("id") id: String,
    ): Response<ApiResponse<PresignDownloadResponse>>

    @POST("media/presign-downloads")
    suspend fun presignDownloads(
        @Body request: BatchPresignDownloadRequest,
    ): Response<ApiResponse<BatchPresignDownloadResponse>>

    @DELETE("media/{id}")
    suspend fun deleteMedia(
        @Path("id") id: String,
    ): Response<ApiResponse<Unit>>
}
