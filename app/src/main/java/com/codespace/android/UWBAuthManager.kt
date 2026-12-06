package com.codespace.android

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Authentication manager for UWB Bridge.
 * Handles device tokens (long-lived, stored in Android Keystore)
 * and session tokens (short-lived, backed by SharedPreferences).
 */
class UWBAuthManager(private val context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences("uwb_auth", Context.MODE_PRIVATE)
    private val keystore: KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val secureRandom = SecureRandom()

    companion object {
        private const val PREFS_DEVICE_TOKEN = "device_token_encrypted"
        private const val PREFS_DEVICE_TOKEN_SALT = "device_token_salt"
        private const val PREFS_SESSION_TOKENS = "session_tokens"
        private const val KEYSTORE_ALIAS = "uwb_device_key"
        private const val TOKEN_PREFIX_DEVICE = "dev_"
        private const val TOKEN_PREFIX_SESSION = "sess_"
        private const val TOKEN_BYTES = 32
        private const val GCM_TAG_LENGTH = 128
        private const val IV_SIZE = 12
    }

    init {
        runCatching { ensureDeviceKey() }
    }

    /** Get or generate the device token (long-lived, encrypted in Keystore). */
    @Synchronized
    fun getDeviceToken(): String {
        val encrypted = prefs.getString(PREFS_DEVICE_TOKEN, null)
        val salt = prefs.getString(PREFS_DEVICE_TOKEN_SALT, null)

        if (encrypted != null && salt != null) {
            try {
                return decryptData(encrypted, salt)
            } catch (_: Exception) {
                // Fall through and regenerate
            }
        }
        return generateAndStoreDeviceToken()
    }

    private fun generateAndStoreDeviceToken(): String {
        val token = TOKEN_PREFIX_DEVICE + generateToken(TOKEN_BYTES)
        val salt = generateToken(16)
        val encrypted = encryptData(token, salt)

        prefs.edit()
            .putString(PREFS_DEVICE_TOKEN, encrypted)
            .putString(PREFS_DEVICE_TOKEN_SALT, salt)
            .apply()

        return token
    }

    /** Create a new session token for a client. */
    fun createSessionToken(clientId: String, deviceToken: String): JSONObject {
        val storedDeviceToken = getDeviceToken()
        require(storedDeviceToken == deviceToken) { "Invalid device token" }

        val sessionToken = TOKEN_PREFIX_SESSION + generateToken(TOKEN_BYTES)
        val now = System.currentTimeMillis()
        val capabilities = JSONArray().put("fs").put("watch").put("stream")
            .put("batch").put("search").put("metadata")

        val session = JSONObject().apply {
            put("token", sessionToken)
            put("clientId", clientId)
            put("createdAt", now)
            put("expiresAt", now + UWBProtocol.Limits.SESSION_TTL_MS)
            put("capabilities", capabilities)
        }

        val sessions = getStoredSessions()
        sessions[sessionToken] = session
        saveSessions(sessions)
        cleanExpiredSessions()

        return JSONObject().apply {
            put("sessionToken", sessionToken)
            put("expiresIn", UWBProtocol.Limits.SESSION_TTL_MS)
            put("capabilities", capabilities)
        }
    }

    /** Validate a session token. */
    @Synchronized
    fun validateSessionToken(sessionToken: String): JSONObject? {
        if (sessionToken.isBlank()) return null
        val sessions = getStoredSessions()
        val session = sessions[sessionToken] ?: return null
        val expiresAt = session.optLong("expiresAt", 0L)
        if (System.currentTimeMillis() > expiresAt) {
            sessions.remove(sessionToken)
            saveSessions(sessions)
            return null
        }
        return session
    }

    /** Refresh (extend) a session token. */
    @Synchronized
    fun refreshSessionToken(sessionToken: String): JSONObject? {
        val sessions = getStoredSessions()
        val session = sessions[sessionToken] ?: return null
        val now = System.currentTimeMillis()
        session.put("expiresAt", now + UWBProtocol.Limits.SESSION_TTL_MS)
        session.put("refreshedAt", now)
        sessions[sessionToken] = session
        saveSessions(sessions)

        return JSONObject().apply {
            put("sessionToken", sessionToken)
            put("expiresIn", UWBProtocol.Limits.SESSION_TTL_MS)
            put("capabilities", session.optJSONArray("capabilities") ?: JSONArray())
        }
    }

    /** Revoke a session token. */
    @Synchronized
    fun revokeSessionToken(sessionToken: String): Boolean {
        val sessions = getStoredSessions()
        val removed = sessions.remove(sessionToken) != null
        if (removed) saveSessions(sessions)
        return removed
    }

    /** Revoke all sessions for a client. */
    @Synchronized
    fun revokeClientSessions(clientId: String): Int {
        val sessions = getStoredSessions()
        val toRemove = sessions.filter { it.value.optString("clientId") == clientId }.map { it.key }
        toRemove.forEach { sessions.remove(it) }
        if (toRemove.isNotEmpty()) saveSessions(sessions)
        return toRemove.size
    }

    /** Get all active sessions (debug/admin). */
    @Synchronized
    fun getActiveSessions(): JSONArray {
        val now = System.currentTimeMillis()
        val result = JSONArray()
        getStoredSessions().forEach { (token, session) ->
            if (session.optLong("expiresAt", 0L) > now) {
                result.put(JSONObject().apply {
                    put("token", token)
                    put("clientId", session.optString("clientId"))
                    put("createdAt", session.optLong("createdAt", 0L))
                    put("expiresAt", session.optLong("expiresAt", 0L))
                })
            }
        }
        return result
    }

    /** Rotate device token and revoke all sessions. */
    @Synchronized
    fun rotateDeviceToken(): String {
        saveSessions(mutableMapOf())
        return generateAndStoreDeviceToken()
    }

    // ============================================================
    // Internal: Encryption / Storage
    // ============================================================

    private fun ensureDeviceKey() {
        if (!keystore.containsAlias(KEYSTORE_ALIAS)) {
            val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            val spec = KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
            keyGenerator.init(spec)
            keyGenerator.generateKey()
        }
    }

    private fun encryptData(data: String, salt: String): String {
        val key = keystore.getKey(KEYSTORE_ALIAS, null) as SecretKey
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val encrypted = cipher.doFinal(data.toByteArray(StandardCharsets.UTF_8))
        val combined = ByteArray(iv.size + encrypted.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP) + "." + salt
    }

    private fun decryptData(encryptedWithSalt: String, salt: String): String {
        val separator = encryptedWithSalt.indexOf('.')
        require(separator > 0) { "Invalid encrypted format" }
        val encoded = encryptedWithSalt.substring(0, separator)
        val embeddedSalt = encryptedWithSalt.substring(separator + 1)
        require(embeddedSalt == salt) { "Salt mismatch" }

        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        require(combined.size > IV_SIZE) { "Invalid encrypted payload" }
        val key = keystore.getKey(KEYSTORE_ALIAS, null) as SecretKey
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val iv = combined.copyOfRange(0, IV_SIZE)
        val encrypted = combined.copyOfRange(IV_SIZE, combined.size)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH, iv))
        return String(cipher.doFinal(encrypted), StandardCharsets.UTF_8)
    }

    private fun generateToken(bytes: Int): String {
        val array = ByteArray(bytes)
        secureRandom.nextBytes(array)
        return Base64.encodeToString(array, Base64.NO_WRAP or Base64.URL_SAFE)
            .replace("+", "-").replace("/", "_").replace("=", "")
    }

    private fun getStoredSessions(): MutableMap<String, JSONObject> {
        val json = prefs.getString(PREFS_SESSION_TOKENS, "{}") ?: "{}"
        val map = mutableMapOf<String, JSONObject>()
        try {
            val obj = JSONObject(json)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                map[key] = obj.getJSONObject(key)
            }
        } catch (_: Exception) {
            // Ignore corrupt prefs
        }
        return map
    }

    private fun saveSessions(sessions: Map<String, JSONObject>) {
        val obj = JSONObject()
        sessions.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(PREFS_SESSION_TOKENS, obj.toString()).apply()
    }

    private fun cleanExpiredSessions() {
        val sessions = getStoredSessions()
        val now = System.currentTimeMillis()
        val expired = sessions.filter { it.value.optLong("expiresAt", 0L) <= now }.map { it.key }
        if (expired.isNotEmpty()) {
            expired.forEach { sessions.remove(it) }
            saveSessions(sessions)
        }
    }
}
