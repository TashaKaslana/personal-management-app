package com.example.personal_management_app.data.remote

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface NotificationApi {
    @POST("notifications/devices")
    suspend fun registerDevice(
        @Body request: RegisterDeviceTokenRequest,
    ): Response<ApiResponse<Unit>>

    @DELETE("notifications/devices")
    suspend fun unregisterDevice(
        @Query("token") token: String,
    ): Response<ApiResponse<Unit>>

    @GET("notifications")
    suspend fun getNotifications(
        @Query("unreadOnly") unreadOnly: Boolean = false,
        @Query("category") category: String? = null,
        @Query("page") page: Int = 0,
        @Query("size") size: Int = 50,
    ): Response<ApiResponse<List<NotificationDto>>>

    @GET("notifications/unread-count")
    suspend fun getUnreadCount(): Response<ApiResponse<UnreadCountDto>>

    @PATCH("notifications/{id}/read")
    suspend fun markAsRead(
        @Path("id") id: String,
    ): Response<ApiResponse<NotificationDto>>

    @PATCH("notifications/read-all")
    suspend fun markAllAsRead(): Response<ApiResponse<Unit>>

    @DELETE("notifications/{id}")
    suspend fun deleteNotification(
        @Path("id") id: String,
    ): Response<ApiResponse<Unit>>
}
