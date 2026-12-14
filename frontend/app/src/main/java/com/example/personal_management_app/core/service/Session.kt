package com.example.personal_management_app.core.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class UserSession(
    val userId: String,
    val token: String,
    val username: String,
)

@Singleton
class SessionManager @Inject constructor(
    private val storage: SessionStorage
) {
    constructor() : this(InMemorySessionStorage())

    private val _sessionState = MutableStateFlow(loadInitialSession())
    val sessionState: StateFlow<UserSession?> = _sessionState.asStateFlow()

    fun updateSession(session: UserSession) {
        storage.save(session)
        _sessionState.value = session
    }

    fun clearSession() {
        storage.clear()
        _sessionState.value = null
    }

    fun hasValidSession(nowEpochSeconds: Long = System.currentTimeMillis() / 1000L): Boolean {
        val current = _sessionState.value ?: return false
        if (JwtTokenParser.isExpired(current.token, nowEpochSeconds)) {
            clearSession()
            return false
        }
        return true
    }

    private fun loadInitialSession(): UserSession? {
        val saved = storage.load() ?: return null
        if (JwtTokenParser.isExpired(saved.token)) {
            storage.clear()
            return null
        }
        return saved
    }
}
