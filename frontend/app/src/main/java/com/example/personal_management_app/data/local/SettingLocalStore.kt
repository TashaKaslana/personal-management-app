package com.example.personal_management_app.data.local

import android.content.Context
import android.content.SharedPreferences
import com.example.personal_management_app.core.service.SessionManager
import com.example.personal_management_app.data.entities.SettingEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local SharedPreferences store + reactive [StateFlow] for [SettingEntity].
 * Shared between [com.example.personal_management_app.data.repositories.SettingRepository]
 * and [com.example.personal_management_app.data.sync.SettingSyncHandler] to avoid DI cycles.
 */
@Singleton
class SettingLocalStore @Inject constructor(
    private val sessions: SessionManager,
    @ApplicationContext private val context: Context
) {
    private val _settings = MutableStateFlow(read(sessions.sessionState.value?.userId))
    val settings: StateFlow<SettingEntity> = _settings.asStateFlow()

    private fun prefsFor(userId: String?): SharedPreferences {
        val name = userId?.let { "app_settings_$it" } ?: "app_settings"
        return context.getSharedPreferences(name, Context.MODE_PRIVATE)
    }

    fun read(userId: String?): SettingEntity {
        val prefs = prefsFor(userId)
        return SettingEntity(
            addItemsToBottom = prefs.getBoolean("add_items_to_bottom", false),
            moveCheckedToBottom = prefs.getBoolean("move_checked_to_bottom", false),
            displayLinkPreviews = prefs.getBoolean("display_link_previews", false),
            themeSelection = prefs.getString("theme_selection", "Mặc định theo hệ thống") ?: "Mặc định theo hệ thống",
            disableAllNotifications = prefs.getBoolean("disable_all_notifications", false),
            disableMorning = prefs.getBoolean("disable_morning", false),
            morningTime = prefs.getString("morning_time", "08:00") ?: "08:00",
            disableAfternoon = prefs.getBoolean("disable_afternoon", false),
            afternoonTime = prefs.getString("afternoon_time", "13:00") ?: "13:00",
            disableNight = prefs.getBoolean("disable_night", false),
            nightTime = prefs.getString("night_time", "18:00") ?: "18:00",
            enableSharing = prefs.getBoolean("enable_sharing", false)
        )
    }

    fun write(userId: String?, updated: SettingEntity) {
        prefsFor(userId).edit().apply {
            putBoolean("add_items_to_bottom", updated.addItemsToBottom)
            putBoolean("move_checked_to_bottom", updated.moveCheckedToBottom)
            putBoolean("display_link_previews", updated.displayLinkPreviews)
            putString("theme_selection", updated.themeSelection)
            putBoolean("disable_all_notifications", updated.disableAllNotifications)
            putBoolean("disable_morning", updated.disableMorning)
            putString("morning_time", updated.morningTime)
            putBoolean("disable_afternoon", updated.disableAfternoon)
            putString("afternoon_time", updated.afternoonTime)
            putBoolean("disable_night", updated.disableNight)
            putString("night_time", updated.nightTime)
            putBoolean("enable_sharing", updated.enableSharing)
            apply()
        }
        if (sessions.sessionState.value?.userId == userId) {
            _settings.value = updated
        }
    }

    fun reloadForCurrentSession() {
        _settings.value = read(sessions.sessionState.value?.userId)
    }
}
