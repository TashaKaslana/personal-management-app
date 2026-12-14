package com.example.personal_management_app

import com.example.personal_management_app.core.service.InMemorySessionStorage
import com.example.personal_management_app.core.service.JwtTokenParser
import com.example.personal_management_app.core.service.SessionManager
import com.example.personal_management_app.core.service.UserSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Base64

class SessionPersistenceTest {

    private fun buildJwt(payloadJson: String): String {
        val header = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray(StandardCharsets.UTF_8))
        val payload = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(payloadJson.toByteArray(StandardCharsets.UTF_8))
        return "$header.$payload.signature"
    }

    @Test
    fun jwtTokenParser_checksExpirationAndMalformedTokens() {
        val now = 1_800_000_000L
        val validJwt = buildJwt("""{"sub":"u1","exp":${now + 3600}}""")
        val expiredJwt = buildJwt("""{"sub":"u1","exp":${now - 10}}""")
        val withinSkewJwt = buildJwt("""{"sub":"u1","exp":${now + 10}}""")
        val noExpJwt = buildJwt("""{"sub":"u1"}""")

        assertEquals(now + 3600, JwtTokenParser.extractExpirationEpochSeconds(validJwt))
        assertFalse(JwtTokenParser.isExpired(validJwt, nowEpochSeconds = now))
        assertTrue(JwtTokenParser.isExpired(expiredJwt, nowEpochSeconds = now))
        assertTrue(JwtTokenParser.isExpired(withinSkewJwt, nowEpochSeconds = now, skewSeconds = 30L))
        assertTrue(JwtTokenParser.isExpired(noExpJwt, nowEpochSeconds = now))
        assertTrue(JwtTokenParser.isExpired("not-a-jwt", nowEpochSeconds = now))
    }

    @Test
    fun sessionManager_restoresNonExpiredSessionAcrossRestarts() {
        val storage = InMemorySessionStorage()
        val futureExp = (System.currentTimeMillis() / 1000L) + 3600L
        val session = UserSession(
            userId = "user-1",
            token = buildJwt("""{"sub":"user-1","exp":$futureExp}"""),
            username = "alice"
        )

        val firstLaunch = SessionManager(storage)
        firstLaunch.updateSession(session)

        // Simulate cold restart with same storage
        val secondLaunch = SessionManager(storage)
        assertEquals(session, secondLaunch.sessionState.value)
        assertTrue(secondLaunch.hasValidSession())
    }

    @Test
    fun sessionManager_clearsExpiredSessionOnStartup() {
        val storage = InMemorySessionStorage()
        val pastExp = (System.currentTimeMillis() / 1000L) - 60L
        storage.save(
            UserSession(
                userId = "user-2",
                token = buildJwt("""{"sub":"user-2","exp":$pastExp}"""),
                username = "bob"
            )
        )

        val relaunched = SessionManager(storage)
        assertNull(relaunched.sessionState.value)
        assertNull(storage.load())
        assertFalse(relaunched.hasValidSession())
    }

    @Test
    fun sessionManager_hasValidSession_clearsSessionOnceExpired() {
        val storage = InMemorySessionStorage()
        val exp = (System.currentTimeMillis() / 1000L) + 3600L
        val manager = SessionManager(storage)
        manager.updateSession(
            UserSession(
                userId = "user-3",
                token = buildJwt("""{"sub":"user-3","exp":$exp}"""),
                username = "carol"
            )
        )

        assertFalse(manager.hasValidSession(nowEpochSeconds = exp + 10L))
        assertNull(manager.sessionState.value)
        assertNull(storage.load())
    }
}
