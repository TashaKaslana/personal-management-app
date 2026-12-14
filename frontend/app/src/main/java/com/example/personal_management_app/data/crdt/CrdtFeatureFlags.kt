package com.example.personal_management_app.data.crdt

import com.example.personal_management_app.BuildConfig

/**
 * Runtime-readable wrapper around [BuildConfig.USE_CRDT_COLLAB] so tests and
 * debug toggles can switch between legacy block-level sync and Automerge CRDT editing.
 */
object CrdtFeatureFlags {
    @Volatile
    var useCrdtCollab: Boolean = BuildConfig.USE_CRDT_COLLAB
}
