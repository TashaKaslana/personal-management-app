package com.example.personal_management_app

import com.example.personal_management_app.data.local.entities.UserEntity
import com.example.personal_management_app.data.remote.FirebaseLoginRequest
import com.example.personal_management_app.data.remote.UserDto
import com.example.personal_management_app.utils.isRemoteUrl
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

    @Test
    fun userEntity_toProfileEntity_preservesHasPassword() {
        val entity = UserEntity(
            id = "u1",
            email = "google@example.com",
            password = "",
            name = "Google User",
            username = "google_user",
            hasPassword = false
        )
        assertFalse(entity.toProfileEntity().hasPassword)
    }

    @Test
    fun isRemoteUrl_detectsHttpAndHttpsOnly() {
        assertTrue(isRemoteUrl("https://lh3.googleusercontent.com/a/avatar"))
        assertTrue(isRemoteUrl("http://example.com/a.jpg"))
        assertFalse(isRemoteUrl("/data/user/0/app/files/avatars/avatar_1.jpg"))
        assertFalse(isRemoteUrl("content://media/picker/1"))
        assertFalse(isRemoteUrl(null))
        assertFalse(isRemoteUrl(""))
    }
}
