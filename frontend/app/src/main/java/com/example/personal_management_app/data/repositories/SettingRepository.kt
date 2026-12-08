package com.example.personal_management_app.data.repositories

import com.example.personal_management_app.core.service.SessionManager
import com.example.personal_management_app.data.entities.SettingEntity
import com.example.personal_management_app.data.local.AppDatabase
import com.example.personal_management_app.data.local.SettingLocalStore
import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.local.sync.SyncOperation
import com.example.personal_management_app.data.local.sync.SyncQueueCoalescer
import com.example.personal_management_app.data.sync.SettingSyncMerger
import com.example.personal_management_app.data.sync.SyncEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingRepository @Inject constructor(
    private val db: AppDatabase,
    private val localStore: SettingLocalStore,
    private val syncEngine: SyncEngine,
    private val sessions: SessionManager
) {
    private val syncQueueDao = db.syncQueueDao()

    val settings: StateFlow<SettingEntity> = localStore.settings

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            sessions.sessionState.collect { session ->
                localStore.reloadForCurrentSession()
                if (session != null && syncEngine.isOnline.value) {
                    syncEngine.triggerSync(setOf(SyncDomain.SETTING))
                }
            }
        }
    }

    fun updateSettings(transform: (SettingEntity) -> SettingEntity) {
        val uid = sessions.sessionState.value?.userId
        val before = localStore.read(uid)
        val after = transform(before)

        // Persist locally immediately so offline edits never fail and UI updates instantaneously.
        localStore.write(uid, after)

        if (uid == null) return

        val diff = SettingSyncMerger.diff(before, after)
        if (diff.isEmpty()) return

        val now = System.currentTimeMillis()
        db.runInTransaction {
            val existingPayload = syncQueueDao
                .getPendingForEntity(uid, SyncDomain.SETTING, SETTING_ENTITY_ID)
                .firstOrNull { it.operation == SyncOperation.UPDATE }
                ?.payloadJson
            val mergedPayload = SettingSyncMerger.mergePendingDiff(existingPayload, diff)

            SyncQueueCoalescer.enqueue(
                dao = syncQueueDao,
                userId = uid,
                domain = SyncDomain.SETTING,
                entityId = SETTING_ENTITY_ID,
                operation = SyncOperation.UPDATE,
                payloadJson = mergedPayload,
                now = now
            )
        }

        if (syncEngine.isOnline.value) {
            syncEngine.triggerSync(setOf(SyncDomain.SETTING))
        }
    }

    companion object {
        const val SETTING_ENTITY_ID = "__user_settings__"
    }
}
