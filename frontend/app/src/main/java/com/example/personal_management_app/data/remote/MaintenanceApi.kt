package com.example.personal_management_app.data.remote

import retrofit2.Response
import retrofit2.http.GET

interface MaintenanceApi {
    @GET("system/maintenance")
    suspend fun getMaintenanceStatus(): Response<ApiResponse<MaintenanceStatusDto>>
}
