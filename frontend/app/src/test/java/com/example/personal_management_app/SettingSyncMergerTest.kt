package com.example.personal_management_app

import com.example.personal_management_app.data.entities.SettingEntity
import com.example.personal_management_app.data.sync.SettingSyncMerger
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingSyncMergerTest {

    @Test
    fun diff_containsOnlyModifiedFields() {
        val before = SettingEntity(
            themeSelection = "Sáng",
            enableSharing = false,
            morningTime = "08:00"
        )
        val after = before.copy(
            themeSelection = "Tối",
            morningTime = "07:30"
        )

        val diff = SettingSyncMerger.diff(before, after)

        assertEquals(setOf("themeSelection", "morningTime"), diff.keys)
        assertEquals(JsonPrimitive("Tối"), diff["themeSelection"])
        assertEquals(JsonPrimitive("07:30"), diff["morningTime"])
    }

    @Test
    fun mergePendingDiff_accumulatesMultipleOfflineEdits() {
        val base = SettingEntity()
        val firstEdit = base.copy(themeSelection = "Tối")
        val secondEdit = firstEdit.copy(enableSharing = true)

        val diff1 = SettingSyncMerger.diff(base, firstEdit)
        val diff2 = SettingSyncMerger.diff(firstEdit, secondEdit)

        val payload1 = SettingSyncMerger.mergePendingDiff(null, diff1)
        val payload2 = SettingSyncMerger.mergePendingDiff(payload1, diff2)

        val remote = mapOf(
            "themeSelection" to JsonPrimitive("Sáng"),
            "enableSharing" to JsonPrimitive(false),
            "displayLinkPreviews" to JsonPrimitive(true)
        )

        val (_, merged) = SettingSyncMerger.mergeWithRemote(
            remoteMap = remote,
            pendingDiffJson = payload2,
            fallbackLocal = secondEdit
        )

        // Both offline edits win AND untouched remote field (displayLinkPreviews) is preserved!
        assertEquals("Tối", merged.themeSelection)
        assertTrue(merged.enableSharing)
        assertTrue(merged.displayLinkPreviews)
        assertFalse(merged.disableAllNotifications)
    }

    @Test
    fun mergeWithRemote_preservesUnknownServerKeys() {
        val base = SettingEntity()
        val updated = base.copy(disableMorning = true)
        val diff = SettingSyncMerger.diff(base, updated)
        val payload = SettingSyncMerger.mergePendingDiff(null, diff)

        val remote = mapOf(
            "disableMorning" to JsonPrimitive(false),
            "futureServerFlag" to JsonPrimitive("keep-me")
        )

        val (mergedMap, mergedEntity) = SettingSyncMerger.mergeWithRemote(
            remoteMap = remote,
            pendingDiffJson = payload,
            fallbackLocal = updated
        )

        assertTrue(mergedEntity.disableMorning)
        assertEquals(JsonPrimitive("keep-me"), mergedMap["futureServerFlag"])
    }
}
