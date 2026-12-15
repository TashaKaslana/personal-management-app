package com.example.personal_management_app.data.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable
data class AuthResponse(
    val token: String? = null,
    val user: UserDto? = null,
)

@Serializable
data class ChangePasswordRequest(
    val currentPassword: String? = null,
    val newPassword: String? = null,
)

@Serializable
data class CreateNoteRequest(
    val id: String? = null,
    val title: String? = null,
    val content: String? = null,
    val titleStyle: NoteTextStyleDto? = null,
    val contentStyle: NoteTextStyleDto? = null,
    val backgroundColor: String? = null,
    val pinned: Boolean? = null,
    val reminderAt: String? = null,
    val reminderRepeat: String? = null,
    val tagIds: List<String>? = null,
)

@Serializable
data class CreatePermissionRequest(
    val feature: String? = null,
    val action: String? = null,
    val description: String? = null,
)

@Serializable
data class CreateRoleRequest(
    val name: String? = null,
    val description: String? = null,
)

@Serializable
data class CreateTagRequest(
    val name: String? = null,
    val color: String? = null,
)

@Serializable
data class CreateUserRequest(
    val name: String? = null,
    val email: String? = null,
    val password: String? = null,
    val username: String? = null,
    val roleName: String? = null,
)

@Serializable
data class LoginRequest(
    val email: String? = null,
    val password: String? = null,
)

@Serializable
data class FirebaseLoginRequest(
    val idToken: String,
)

@Serializable
data class NoteDto(
    val id: String? = null,
    val version: Long? = null,
    val title: String? = null,
    val titleStyle: NoteTextStyleDto? = null,
    val content: String? = null,
    val contentStyle: NoteTextStyleDto? = null,
    val tags: List<TagDto>? = null,
    val backgroundColor: String? = null,
    val pinned: Boolean? = null,
    val archivedAt: String? = null,
    val deletedAt: String? = null,
    val reminderAt: String? = null,
    val reminderRepeat: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val createdBy: String? = null,
    val updatedBy: String? = null,
    val accessRole: String? = null,
    val collaboratorCount: Int? = null,
)

@Serializable
data class CollaboratorDto(
    val userId: String,
    val username: String? = null,
    val name: String? = null,
    val email: String? = null,
    val role: String,
    val status: String = "ACCEPTED",
    val invitedAt: String? = null,
)

@Serializable
data class AblyTokenRequestDto(
    val keyName: String,
    val ttl: Long,
    val timestamp: Long,
    val capability: String,
    val clientId: String,
    val nonce: String,
    val mac: String,
)

@Serializable
data class NoteTextStyleDto(
    val fontSize: Float? = null,
    val bold: Boolean? = null,
    val italic: Boolean? = null,
    val underline: Boolean? = null,
)

@Serializable
data class PermissionDto(
    val id: String? = null,
    val feature: String? = null,
    val action: String? = null,
    val description: String? = null,
)

@Serializable
data class RegisterRequest(
    val name: String? = null,
    val email: String? = null,
    val password: String? = null,
)

@Serializable
data class RoleDto(
    val id: String? = null,
    val name: String? = null,
    val description: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val createdBy: String? = null,
    val updatedBy: String? = null,
)

@Serializable
data class SetArchiveStatusRequest(
    val archived: Boolean? = null,
    val version: Long? = null,
)

@Serializable
data class SetNoteTagsRequest(
    val tagIds: List<String>? = null,
)

@Serializable
data class SetPinStatusRequest(
    val pinned: Boolean? = null,
    val version: Long? = null,
)

@Serializable
data class SetReminderRequest(
    val at: String? = null,
    val repeat: String? = null,
    val version: Long? = null,
)

@Serializable
data class TagDto(
    val id: String? = null,
    val name: String? = null,
    val color: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val createdBy: String? = null,
    val updatedBy: String? = null,
)

@Serializable
data class UpdateNoteRequest(
    val title: String? = null,
    val content: String? = null,
    val titleStyle: NoteTextStyleDto? = null,
    val contentStyle: NoteTextStyleDto? = null,
    val backgroundColor: String? = null,
    val pinned: Boolean? = null,
    val reminderAt: String? = null,
    val reminderRepeat: String? = null,
    val tagIds: List<String>? = null,
    val version: Long? = null,
)

@Serializable
data class NoteCrdtSyncRequest(
    val changesBase64: String? = null,
    val syncMessageBase64: String? = null,
)

@Serializable
data class NoteCrdtSyncResponse(
    val noteId: String,
    val version: Long,
    val serverDeltaBase64: String? = null,
    val syncMessageBase64: String? = null,
    val title: String? = null,
    val content: String? = null,
    val crdtUpdatedAt: String? = null,
)

@Serializable
data class NoteCrdtStateResponse(
    val noteId: String,
    val version: Long,
    val crdtStateBase64: String,
    val crdtUpdatedAt: String? = null,
)

@Serializable
data class UpdateUserRequest(
    val name: String? = null,
    val username: String? = null,
    val email: String? = null,
)

@Serializable
data class UpdateAvatarRequest(
    val avatarUrl: String? = null,
)

@Serializable
data class PresignUploadRequest(
    val id: String? = null,
    val scope: String,
    val noteId: String? = null,
    val mimeType: String,
    val sizeBytes: Long,
)

@Serializable
data class PresignUploadResponse(
    val mediaId: String,
    val mediaRef: String,
    val uploadUrl: String,
    val requiredHeaders: Map<String, String> = emptyMap(),
    val expiresAt: String,
)

@Serializable
data class ConfirmMediaResponse(
    val mediaId: String,
    val mediaRef: String,
    val status: String,
    val sizeBytes: Long,
    val mimeType: String,
    val etag: String? = null,
)

@Serializable
data class PresignDownloadResponse(
    val mediaId: String,
    val mediaRef: String,
    val downloadUrl: String,
    val mimeType: String,
    val sizeBytes: Long,
    val expiresAt: String,
)

@Serializable
data class BatchPresignDownloadRequest(
    val mediaIds: List<String>,
)

@Serializable
data class BatchPresignDownloadResponse(
    val items: List<PresignDownloadResponse> = emptyList(),
    val pendingIds: List<String> = emptyList(),
    val unavailableIds: List<String> = emptyList(),
)

@Serializable
data class UpdateUserSettingsRequest(
    val settings: Map<String, JsonElement>? = null,
)

@Serializable
data class UserDto(
    val id: String? = null,
    val name: String? = null,
    val username: String? = null,
    val email: String? = null,
    val avatarUrl: String? = null,
    val hasPassword: Boolean = true,
    val role: RoleDto? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val deletedAt: String? = null,
)

@Serializable
data class UserSettingsDto(
    val settings: Map<String, JsonElement>? = null,
)

@Serializable
data class CreateFeedbackRequest(
    val id: String? = null,
    val feedbackType: String,
    val content: String,
    val deviceInfo: String? = null,
)

@Serializable
data class FeedbackDto(
    val id: String? = null,
    val userId: String? = null,
    val feedbackType: String? = null,
    val content: String? = null,
    val deviceInfo: String? = null,
    val status: String? = null,
    val adminNote: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
)

@Serializable
data class MaintenanceStatusDto(
    val enabled: Boolean = false,
    val message: String? = null,
    val estimatedEndAt: String? = null,
    val updatedAt: String? = null,
    val updatedBy: String? = null,
)

@Serializable
data class RegisterDeviceTokenRequest(
    val token: String,
    val deviceId: String? = null,
    val platform: String = "ANDROID",
    val deviceName: String? = null,
)

@Serializable
data class NotificationDto(
    val id: String,
    val recipientId: String? = null,
    val actorId: String? = null,
    val type: String,
    val category: String,
    val title: String,
    val body: String,
    val referenceType: String? = null,
    val referenceId: String? = null,
    val payload: JsonObject? = null,
    val actionStatus: String? = null,
    val read: Boolean = false,
    val readAt: String? = null,
    val createdAt: String? = null,
)

@Serializable
data class UnreadCountDto(
    val unreadCount: Long = 0L,
)

@Serializable
data class ApiResponse<T>(
    val success: Boolean,
    val message: String? = null,
    val data: T? = null,
    val metadata: JsonObject? = null,
)
