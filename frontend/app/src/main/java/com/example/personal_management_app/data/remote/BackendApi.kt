package com.example.personal_management_app.data.remote

import com.example.personal_management_app.BuildConfig
import com.example.personal_management_app.core.service.MaintenanceManager
import com.example.personal_management_app.core.service.SessionManager
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

@Singleton
class BackendApi @Inject constructor(
    private val sessionManager: SessionManager,
    private val maintenanceManager: MaintenanceManager,
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val client = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val request = chain.request()
            val sentAuth = request.header("Authorization")
            val response = chain.proceed(request)
            val isMaintenanceStatusCall = request.url.encodedPath.endsWith("/system/maintenance")

            if (response.code == 401 && sentAuth != null && sentAuth.startsWith("Bearer ")) {
                val sentToken = sentAuth.removePrefix("Bearer ")
                if (sessionManager.sessionState.value?.token == sentToken) {
                    sessionManager.clearSession()
                }
            } else if (response.code == 503 && !isMaintenanceStatusCall) {
                val (message, estimatedEndAt) = parseMaintenanceBody(response)
                maintenanceManager.markUnderMaintenance(message, estimatedEndAt)
            } else if (response.isSuccessful && !isMaintenanceStatusCall && maintenanceManager.isUnderMaintenance) {
                maintenanceManager.clearMaintenance()
            }
            response
        }
        .build()

    private fun parseMaintenanceBody(response: okhttp3.Response): Pair<String?, String?> {
        return runCatching {
            val raw = response.peekBody(4096).string()
            val root = json.parseToJsonElement(raw).jsonObject
            val message = root["message"]?.jsonPrimitive?.contentOrNull
            val estimatedEndAt = root["error"]?.jsonObject?.get("estimatedEndAt")?.jsonPrimitive?.contentOrNull
            message to estimatedEndAt
        }.getOrElse { null to null }
    }

    private val retrofit = Retrofit.Builder()
        .baseUrl(BuildConfig.BACKEND_URL)
        .callFactory { request ->
            val token = sessionManager.sessionState.value?.token
            val authenticated = if (token == null) request else request.newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
            client.newCall(authenticated)
        }
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()

    val noteCollaborator: NoteCollaboratorApi = retrofit.create(NoteCollaboratorApi::class.java)
    val noteRealtime: NoteRealtimeApi = retrofit.create(NoteRealtimeApi::class.java)
    val note: NoteApi = retrofit.create(NoteApi::class.java)
    val noteReminder: NoteReminderApi = retrofit.create(NoteReminderApi::class.java)
    val media: MediaApi = retrofit.create(MediaApi::class.java)
    val tag: TagApi = retrofit.create(TagApi::class.java)
    val auth: AuthApi = retrofit.create(AuthApi::class.java)
    val user: UserApi = retrofit.create(UserApi::class.java)
    val userSettings: UserSettingsApi = retrofit.create(UserSettingsApi::class.java)
    val permission: PermissionApi = retrofit.create(PermissionApi::class.java)
    val role: RoleApi = retrofit.create(RoleApi::class.java)
    val rolePermission: RolePermissionApi = retrofit.create(RolePermissionApi::class.java)
    val feedback: FeedbackApi = retrofit.create(FeedbackApi::class.java)
    val maintenance: MaintenanceApi = retrofit.create(MaintenanceApi::class.java)
    val notification: NotificationApi = retrofit.create(NotificationApi::class.java)
}
