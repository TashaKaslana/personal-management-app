package com.example.personal_management_app

import com.example.personal_management_app.data.remote.FirebaseLoginRequest
import com.example.personal_management_app.data.remote.UserDto
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirebaseAuthModelsTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun firebaseLoginRequest_serializesIdToken() {
        val payload = json.encodeToString(FirebaseLoginRequest(idToken = "firebase-token-123"))
        assertEquals("""{"idToken":"firebase-token-123"}""", payload)
    }

    @Test
    fun userDto_deserializesHasPassword_andDefaultsToTrueWhenOmitted() {
        val googleUser = json.decodeFromString<UserDto>(
            """{"id":"u1","email":"a@b.com","username":"a","hasPassword":false}"""
        )
        assertFalse(googleUser.hasPassword)

        val legacyUser = json.decodeFromString<UserDto>(
            """{"id":"u2","email":"c@d.com","username":"c"}"""
        )
        assertTrue(legacyUser.hasPassword)
    }
}
