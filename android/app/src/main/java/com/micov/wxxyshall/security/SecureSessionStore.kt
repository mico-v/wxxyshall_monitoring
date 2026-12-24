package com.micov.wxxyshall.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.micov.wxxyshall.domain.SchoolSession
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val KEY_ALIAS = "wxxyshall-school-token-v1"
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private val Context.sessionDataStore by preferencesDataStore("school-session")

@Serializable
private data class StoredAccountRecord(
    val sno: String,
    val accessToken: String,
    val refreshToken: String = "",
    val expiresIn: Int,
    val loginTime: Long,
)

@Serializable
private data class StoredAccountPayload(
    val accounts: List<StoredAccountRecord> = emptyList(),
)

class SecureSessionStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        // Legacy single-session keys (kept read-compatible for seamless upgrade).
        val token = stringPreferencesKey("token_cipher")
        val iv = stringPreferencesKey("token_iv")
        val refreshToken = stringPreferencesKey("refresh_token_cipher")
        val refreshIv = stringPreferencesKey("refresh_token_iv")
        val expiresIn = intPreferencesKey("expires_in")
        val loginTime = longPreferencesKey("login_time")
        val sno = stringPreferencesKey("sno")

        // Multi-account encrypted payload keys.
        val accountsCipher = stringPreferencesKey("accounts_cipher")
        val accountsIv = stringPreferencesKey("accounts_iv")
        val activeSno = stringPreferencesKey("active_sno")
    }

    private fun accountId(session: SchoolSession): String = session.sno.trim().ifBlank { "account" }

    private fun decodeState(prefs: Preferences): Pair<List<SchoolSession>, SchoolSession?> {
        val multiCipher = prefs[Keys.accountsCipher]
        val multiIv = prefs[Keys.accountsIv]
        if (multiCipher != null && multiIv != null) {
            val list =
                runCatching {
                        val raw = decrypt(multiCipher, multiIv)
                        json
                            .decodeFromString(StoredAccountPayload.serializer(), raw)
                            .accounts
                            .map { rec ->
                                SchoolSession(
                                    accessToken = rec.accessToken,
                                    refreshToken = rec.refreshToken,
                                    expiresIn = rec.expiresIn,
                                    loginTime = rec.loginTime,
                                    sno = rec.sno,
                                )
                            }
                    }
                    .getOrDefault(emptyList())
            val activeKey = prefs[Keys.activeSno]
            val active =
                when {
                    activeKey == null -> list.firstOrNull()
                    activeKey.isBlank() -> null
                    else -> list.firstOrNull { accountId(it) == activeKey }
                }
            return list to active
        }

        val cipherText = prefs[Keys.token]
        val iv = prefs[Keys.iv]
        if (cipherText != null && iv != null) {
            val legacy =
                runCatching {
                        SchoolSession(
                            accessToken = decrypt(cipherText, iv),
                            refreshToken =
                                prefs[Keys.refreshToken]
                                    ?.let { encrypted ->
                                        prefs[Keys.refreshIv]?.let { decrypt(encrypted, it) }
                                    }
                                    .orEmpty(),
                            expiresIn = prefs[Keys.expiresIn] ?: 0,
                            loginTime = prefs[Keys.loginTime] ?: 0,
                            sno = prefs[Keys.sno].orEmpty(),
                        )
                    }
                    .getOrNull()
            if (legacy != null) return listOf(legacy) to legacy
        }
        return emptyList<SchoolSession>() to null
    }

    private fun encodeAccounts(list: List<SchoolSession>): EncryptedValue {
        val payload =
            StoredAccountPayload(
                accounts =
                    list.map { s ->
                        StoredAccountRecord(
                            sno = accountId(s),
                            accessToken = s.accessToken,
                            refreshToken = s.refreshToken,
                            expiresIn = s.expiresIn,
                            loginTime = s.loginTime,
                        )
                    }
            )
        return encrypt(json.encodeToString(StoredAccountPayload.serializer(), payload))
    }

    private fun removeLegacyKeys(prefs: androidx.datastore.preferences.core.MutablePreferences) {
        prefs.remove(Keys.token)
        prefs.remove(Keys.iv)
        prefs.remove(Keys.refreshToken)
        prefs.remove(Keys.refreshIv)
        prefs.remove(Keys.expiresIn)
        prefs.remove(Keys.loginTime)
        prefs.remove(Keys.sno)
    }

    private val stateFlow =
        context.sessionDataStore.data
            .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
            .map(::decodeState)
            .flowOn(Dispatchers.IO)

    val accounts: Flow<List<SchoolSession>> =
        stateFlow.map { it.first }.distinctUntilChanged().flowOn(Dispatchers.IO)

    val sessions: Flow<SchoolSession?> =
        stateFlow.map { it.second }.distinctUntilChanged().flowOn(Dispatchers.IO)

    suspend fun save(session: SchoolSession) =
        withContext(Dispatchers.IO) {
            val id = accountId(session)
            val normalized = if (session.sno.isBlank()) session.copy(sno = id) else session
            context.sessionDataStore.edit { prefs ->
                val existing = decodeState(prefs).first
                val updated = listOf(normalized) + existing.filterNot { accountId(it) == id }
                val encrypted = encodeAccounts(updated)
                prefs[Keys.accountsCipher] = encrypted.cipherText
                prefs[Keys.accountsIv] = encrypted.iv
                prefs[Keys.activeSno] = id
                removeLegacyKeys(prefs)
            }
        }

    suspend fun switchAccount(sno: String): Boolean =
        withContext(Dispatchers.IO) {
            val targetId = sno.trim()
            var switched = false
            context.sessionDataStore.edit { prefs ->
                val list = decodeState(prefs).first
                val target = list.firstOrNull { accountId(it) == targetId } ?: return@edit
                val reordered = listOf(target) + list.filterNot { accountId(it) == targetId }
                val encrypted = encodeAccounts(reordered)
                prefs[Keys.accountsCipher] = encrypted.cipherText
                prefs[Keys.accountsIv] = encrypted.iv
                prefs[Keys.activeSno] = accountId(target)
                removeLegacyKeys(prefs)
                switched = true
            }
            switched
        }

    suspend fun removeAccount(sno: String) =
        withContext(Dispatchers.IO) {
            val targetId = sno.trim()
            context.sessionDataStore.edit { prefs ->
                val (list, active) = decodeState(prefs)
                val remaining = list.filterNot { accountId(it) == targetId }
                if (remaining.isEmpty()) {
                    prefs.clear()
                } else {
                    val encrypted = encodeAccounts(remaining)
                    prefs[Keys.accountsCipher] = encrypted.cipherText
                    prefs[Keys.accountsIv] = encrypted.iv
                    removeLegacyKeys(prefs)
                    if (active != null && accountId(active) == targetId) {
                        prefs[Keys.activeSno] =
                            remaining.firstOrNull { !it.isExpired() }?.let(::accountId).orEmpty()
                    }
                }
            }
        }

    suspend fun disconnectActive() =
        withContext(Dispatchers.IO) {
            context.sessionDataStore.edit { prefs ->
                if (decodeState(prefs).first.isNotEmpty()) {
                    prefs[Keys.activeSno] = ""
                } else {
                    prefs.clear()
                }
            }
        }

    suspend fun load(): SchoolSession? = sessions.first()

    /** An old in-flight request must not invalidate a newly logged-in session. */
    suspend fun invalidate(accessToken: String) =
        withContext(Dispatchers.IO) {
            context.sessionDataStore.edit { prefs ->
                val (list, active) = decodeState(prefs)
                if (active?.accessToken != accessToken) return@edit
                val remaining = list.filterNot { it.accessToken == accessToken }
                if (remaining.isEmpty()) {
                    prefs.clear()
                } else {
                    val encrypted = encodeAccounts(remaining)
                    prefs[Keys.accountsCipher] = encrypted.cipherText
                    prefs[Keys.accountsIv] = encrypted.iv
                    prefs[Keys.activeSno] = ""
                    removeLegacyKeys(prefs)
                }
            }
        }

    suspend fun clear() {
        context.sessionDataStore.edit { it.clear() }
    }

    private fun encrypt(value: String): EncryptedValue {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return EncryptedValue(
            cipherText = Base64.encodeToString(encrypted, Base64.NO_WRAP),
            iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP),
        )
    }

    private fun decrypt(cipherText: String, iv: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            secretKey(),
            GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)),
        )
        return cipher.doFinal(Base64.decode(cipherText, Base64.NO_WRAP)).toString(Charsets.UTF_8)
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let {
            return it
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private data class EncryptedValue(val cipherText: String, val iv: String)
}
