package com.example.personal_management_app.data.entities

enum class FeedbackType {
    BUG_REPORT,
    FEATURE_REQUEST,
    UI_SUGGESTION,
    OTHER;

    companion object {
        fun fromRaw(raw: String?): FeedbackType {
            val normalized = raw?.trim().orEmpty()
            if (normalized.isEmpty()) return OTHER

            entries.firstOrNull { it.name.equals(normalized, ignoreCase = true) }?.let { return it }

            return when (normalized) {
                "Báo lỗi kỹ thuật", "Báo lỗi" -> BUG_REPORT
                "Đề xuất tính năng", "Đề xuất" -> FEATURE_REQUEST
                "Góp ý giao diện", "Giao diện" -> UI_SUGGESTION
                else -> OTHER
            }
        }
    }
}
