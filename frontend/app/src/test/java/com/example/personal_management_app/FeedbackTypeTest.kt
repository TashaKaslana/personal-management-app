package com.example.personal_management_app

import com.example.personal_management_app.data.entities.FeedbackType
import com.example.personal_management_app.data.remote.CreateFeedbackRequest
import com.example.personal_management_app.data.remote.FeedbackDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedbackTypeTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun fromRaw_mapsEnumNamesCaseInsensitively() {
        assertEquals(FeedbackType.BUG_REPORT, FeedbackType.fromRaw("BUG_REPORT"))
        assertEquals(FeedbackType.FEATURE_REQUEST, FeedbackType.fromRaw("feature_request"))
        assertEquals(FeedbackType.UI_SUGGESTION, FeedbackType.fromRaw("Ui_Suggestion"))
        assertEquals(FeedbackType.OTHER, FeedbackType.fromRaw("OTHER"))
    }

    @Test
    fun fromRaw_mapsLegacyVietnameseLabelsToNormalizedEnum() {
        assertEquals(FeedbackType.BUG_REPORT, FeedbackType.fromRaw("Báo lỗi kỹ thuật"))
        assertEquals(FeedbackType.BUG_REPORT, FeedbackType.fromRaw("Báo lỗi"))
        assertEquals(FeedbackType.FEATURE_REQUEST, FeedbackType.fromRaw("Đề xuất tính năng"))
        assertEquals(FeedbackType.UI_SUGGESTION, FeedbackType.fromRaw("Góp ý giao diện"))
    }

    @Test
    fun fromRaw_fallsBackToOther_whenUnknownOrBlank() {
        assertEquals(FeedbackType.OTHER, FeedbackType.fromRaw(null))
        assertEquals(FeedbackType.OTHER, FeedbackType.fromRaw("   "))
        assertEquals(FeedbackType.OTHER, FeedbackType.fromRaw("something_else"))
    }

    @Test
    fun feedbackDtos_serializeAndDeserializeCorrectly() {
        val request = CreateFeedbackRequest(
            id = "11111111-1111-1111-1111-111111111111",
            feedbackType = FeedbackType.BUG_REPORT.name,
            content = "Crash on open",
            deviceInfo = "Android 15"
        )
        val encoded = json.encodeToString(CreateFeedbackRequest.serializer(), request)
        val decodedRequest = json.decodeFromString(CreateFeedbackRequest.serializer(), encoded)
        assertEquals(request, decodedRequest)

        val dtoJson = """
            {
              "id": "11111111-1111-1111-1111-111111111111",
              "userId": "22222222-2222-2222-2222-222222222222",
              "feedbackType": "FEATURE_REQUEST",
              "content": "Add PDF export",
              "status": "OPEN",
              "createdAt": "2026-12-15T09:00:00Z"
            }
        """.trimIndent()
        val dto = json.decodeFromString(FeedbackDto.serializer(), dtoJson)
        assertEquals("FEATURE_REQUEST", dto.feedbackType)
        assertEquals("OPEN", dto.status)
    }
}
