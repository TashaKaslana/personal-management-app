package com.example.personal_management_app.data.sync

import com.example.personal_management_app.data.entities.SettingEntity
import com.example.personal_management_app.data.local.AppDatabase
import com.example.personal_management_app.data.local.SettingLocalStore
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncOperation
import com.example.personal_management_app.data.local.sync.SyncQueueEntity
import com.example.personal_management_app.data.remote.BackendApi
import com.example.personal_management_app.data.remote.UpdateUserSettingsRequest
import com.example.personal_management_app.data.repositories.payload
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure field-level diff & merge logic for [SettingEntity].
 * Ensures concurrent edits to different setting keys across devices merge cleanly instead of clobbering.
 */
object SettingSyncMerger {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun diff(before: SettingEntity, after: SettingEntity): JsonObject {
        val beforeObj = json.encodeToJsonElement(before).jsonObject
        val afterObj = json.encodeToJsonElement(after).jsonObject
        val changed = linkedMapOf<String, JsonElement>()
        for ((key, value) in afterObj) {
            if (beforeObj[key] != value) {
                changed[key] = value
            }
        }
        return JsonObject(changed)
    }

    fun mergePendingDiff(existingPayloadJson: String?, newDiff: JsonObject): String {
        val existingObj = existingPayloadJson
            ?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }
            ?: JsonObject(emptyMap())
        val merged = LinkedHashMap<String, JsonElement>(existingObj.size + newDiff.size).apply {
            putAll(existingObj)
            putAll(newDiff)
        }
        return json.encodeToString(JsonObject.serializer(), JsonObject(merged))
    }

    fun mergeWithRemote(
        remoteMap: Map<String, JsonElement>,
        pendingDiffJson: String?,
        fallbackLocal: SettingEntity
    ): Pair<Map<String, JsonElement>, SettingEntity> {
        val patch: Map<String, JsonElement> = pendingDiffJson
            ?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }
            ?.takeIf { it.isNotEmpty() }
            ?: json.encodeToJsonElement(fallbackLocal).jsonObject

        val mergedMap = LinkedHashMap<String, JsonElement>(remoteMap.size + patch.size).apply {
            putAll(remoteMap)
            putAll(patch)
        }
        val mergedEntity = json.decodeFromJsonElement<SettingEntity>(JsonObject(mergedMap))
        return mergedMap to mergedEntity
    }

    fun decodeRemote(remoteMap: Map<String, JsonElement>): SettingEntity {
        return json.decodeFromJsonElement(JsonObject(remoteMap))
    }
}

/**
 * Sync handler for [SyncDomain.SETTING] (priority = 30).
 * Uses field-level merge against the latest remote settings map.
 */
@Singleton
class SettingSyncHandler @Inject constructor(
    db: AppDatabase,
    private val api: BackendApi,
    private val localStore: SettingLocalStore
) : DomainSyncHandler {

    override val domain: SyncDomain = SyncDomain.SETTING

    private val syncQueueDao = db.syncQueueDao()

    override suspend fun pushTask(userId: String, task: SyncQueueEntity): SyncTaskResult {
        if (task.operation != SyncOperation.UPDATE && task.operation != SyncOperation.CREATE) {
            return SyncTaskResult.Success
        }

        val remoteResp = api.userSettings.getSettings(userId)
        classifyHttpError(remoteResp)?.let { return it }

        val remoteMap = remoteResp.payload().settings.orEmpty()
        val local = localStore.read(userId)
        val (mergedMap, mergedEntity) = SettingSyncMerger.mergeWithRemote(
            remoteMap = remoteMap,
            pendingDiffJson = task.payloadJson,
            fallbackLocal = local
        )

        val updateResp = api.userSettings.updateSettings(
            userId,
            UpdateUserSettingsRequest(mergedMap)
        )
        classifyHttpError(updateResp)?.let { return it }

        val serverMap = updateResp.payload().settings
        val finalEntity = if (serverMap != null) {
            SettingSyncMerger.decodeRemote(serverMap)
        } else {
            mergedEntity
        }
        localStore.write(userId, finalEntity)
        return SyncTaskResult.Success
    }

    override suspend fun pull(userId: String) {
        // Never overwrite local settings while an offline edit is still queued.
        if (syncQueueDao.getPendingEntityIds(userId, SyncDomain.SETTING).isNotEmpty()) {
            return
        }
        val remoteMap = api.userSettings.getSettings(userId).payload().settings.orEmpty()
        val remoteEntity = SettingSyncMerger.decodeRemote(remoteMap)
        localStore.write(userId, remoteEntity)
    }
}
