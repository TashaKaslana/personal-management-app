package com.example.personal_management_app.core.service

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.nio.charset.StandardCharsets
import java.util.Base64

object JwtTokenParser {

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Extracts the `exp` claim (epoch seconds) from a standard 3-part JWT without verifying signature.
     * Returns null if the token is malformed or has no numeric `exp` claim.
     */
    fun extractExpirationEpochSeconds(jwt: String): Long? {
        val parts = jwt.trim().split('.')
        if (parts.size != 3 || parts[1].isBlank()) return null
        return runCatching {
            val decodedBytes = Base64.getUrlDecoder().decode(parts[1])
            val payload = String(decodedBytes, StandardCharsets.UTF_8)
            json.parseToJsonElement(payload)
                .jsonObject["exp"]
                ?.jsonPrimitive
                ?.longOrNull
        }.getOrNull()
    }

    /**
     * Returns true if the JWT is missing/malformed or expires within [skewSeconds] of [nowEpochSeconds].
     */
    fun isExpired(
        jwt: String,
        nowEpochSeconds: Long = System.currentTimeMillis() / 1000L,
        skewSeconds: Long = 30L
    ): Boolean {
        val exp = extractExpirationEpochSeconds(jwt) ?: return true
        return nowEpochSeconds + skewSeconds >= exp
    }
}
