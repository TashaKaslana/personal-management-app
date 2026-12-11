package com.example.personal_management_app.data.sync

import com.example.personal_management_app.data.remote.ApiResponse
import retrofit2.Response

internal fun <T> classifyHttpError(response: Response<ApiResponse<T>>): SyncTaskResult? {
    if (response.isSuccessful) {
        if (response.body()?.success == false) {
            return SyncTaskResult.PermanentFailure(
                response.body()?.message ?: "Máy chủ từ chối yêu cầu"
            )
        }
        return null
    }
    return when {
        response.code() == 401 -> SyncTaskResult.AuthError("Phiên đăng nhập đã hết hạn")
        response.code() >= 500 -> SyncTaskResult.RetryableError("Lỗi máy chủ (${response.code()})")
        else -> SyncTaskResult.PermanentFailure("Lỗi HTTP ${response.code()}")
    }
}
