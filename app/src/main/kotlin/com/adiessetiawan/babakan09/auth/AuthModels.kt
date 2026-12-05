package com.adiessetiawan.babakan09.auth

import android.content.Context
import kotlin.random.Random

data class AuthUser(
    val username: String,
    val gmail: String? = null,
    val password: String? = null,
    val isVerified: Boolean = true
)

sealed class AuthUiState {
    object Idle : AuthUiState()
    object Loading : AuthUiState()
    data class VerificationSent(
        val username: String,
        val gmail: String,
        val code: String,
        val message: String
    ) : AuthUiState()
    data class Success(val user: AuthUser, val message: String) : AuthUiState()
    data class Error(val message: String) : AuthUiState()
}

interface AuthRepository {
    fun requestVerificationCode(u: String, p: String, g: String, cb: (Result<String>) -> Unit)
    fun verifyAndRegister(u: String, p: String, g: String, code: String, cb: (Result<AuthUser>) -> Unit)
    fun register(username: String, gmail: String, onResult: (Result<AuthUser>) -> Unit)
    fun login(username: String, password: String, onResult: (Result<AuthUser>) -> Unit)
}

class LocalAuthRepository(context: Context? = null) : AuthRepository {
    private val prefs = context?.applicationContext?.getSharedPreferences("babakan09_auth", Context.MODE_PRIVATE)

    companion object {
        private val accounts = java.util.concurrent.ConcurrentHashMap<String, AuthUser>()
        private val otps = java.util.concurrent.ConcurrentHashMap<String, String>()
    }

    override fun requestVerificationCode(u: String, p: String, g: String, cb: (Result<String>) -> Unit) {
        val k = u.trim().lowercase()
        val mail = g.trim().lowercase()
        if (findAccount(k) != null) return cb(Result.failure(IllegalStateException("Username sudah terdaftar")))
        if (isGmailRegistered(mail)) return cb(Result.failure(IllegalStateException("Gmail sudah terdaftar pada akun lain")))
        val code = Random.nextInt(100000, 999999).toString()
        otps[mail] = code
        cb(Result.success(code))
    }

    override fun verifyAndRegister(u: String, p: String, g: String, code: String, cb: (Result<AuthUser>) -> Unit) {
        val uk = u.trim().lowercase()
        val mk = g.trim().lowercase()
        if (findAccount(uk) != null) return cb(Result.failure(IllegalStateException("Username sudah terdaftar")))
        if (isGmailRegistered(mk)) return cb(Result.failure(IllegalStateException("Gmail sudah terdaftar pada akun lain")))
        val expected = otps[mk] ?: return cb(Result.failure(IllegalStateException("Minta kode verifikasi dulu")))
        if (code.trim() != expected) return cb(Result.failure(IllegalArgumentException("Kode verifikasi Gmail salah")))
        otps.remove(mk)
        val user = AuthUser(u.trim(), mk, password = null, isVerified = true)
        saveAccount(user, rawPassword = p)
        cb(Result.success(user.copy(password = null)))
    }

    override fun register(username: String, gmail: String, onResult: (Result<AuthUser>) -> Unit) {
        val user = AuthUser(username.trim(), gmail.trim().lowercase(), password = null, isVerified = true)
        saveAccount(user)
        onResult(Result.success(user))
    }

    override fun login(username: String, password: String, onResult: (Result<AuthUser>) -> Unit) {
        val k = username.trim().lowercase()
        val acc = findAccount(k) ?: findAccountByGmail(k) ?: return cbLoginErr(onResult, "Akun belum terdaftar. Daftar dulu ya")
        val ak = acc.username.trim().lowercase()
        if (!verifyStoredPassword(ak, password)) {
            return cbLoginErr(onResult, "Password salah untuk ${acc.username}")
        }
        setActiveSession(acc.username)
        onResult(Result.success(acc.copy(password = null)))
    }

    fun setActiveSession(username: String?) {
        val clean = username?.trim().orEmpty()
        val editor = prefs?.edit() ?: return
        if (clean.isEmpty()) {
            editor.remove("active_username").apply()
        } else {
            editor.putString("active_username", protectAuthValue(clean)).apply()
        }
    }

    fun getActiveSession(): String? {
        val raw = prefs?.getString("active_username", null)?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return unprotectAuthValue(raw).trim().ifEmpty { null }
    }

    private fun getOrCreateAuthSecretKey(): javax.crypto.SecretKey? {
        return runCatching {
            val ks = java.security.KeyStore.getInstance("AndroidKeyStore")
            ks.load(null)
            val existing = ks.getEntry("babakan09_auth_aes_key", null) as? java.security.KeyStore.SecretKeyEntry
            if (existing != null) return existing.secretKey
            val gen = android.security.keystore.KeyGenParameterSpec.Builder(
                "babakan09_auth_aes_key",
                android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
            val kg = javax.crypto.KeyGenerator.getInstance(
                android.security.keystore.KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore"
            )
            kg.init(gen)
            kg.generateKey()
        }.getOrNull()
    }

    private fun protectAuthValue(plain: String): String {
        val key = getOrCreateAuthSecretKey() ?: return plain
        return runCatching {
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key)
            val ivB64 = android.util.Base64.encodeToString(cipher.iv, android.util.Base64.NO_WRAP)
            val ctB64 = android.util.Base64.encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)), android.util.Base64.NO_WRAP)
            "enc:v1:$ivB64:$ctB64"
        }.getOrDefault(plain)
    }

    private fun unprotectAuthValue(stored: String): String {
        if (!stored.startsWith("enc:v1:")) return stored
        val parts = stored.split(":")
        if (parts.size != 4) return stored
        val key = getOrCreateAuthSecretKey() ?: return stored
        return runCatching {
            val iv = android.util.Base64.decode(parts[2], android.util.Base64.NO_WRAP)
            val ct = android.util.Base64.decode(parts[3], android.util.Base64.NO_WRAP)
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, key, javax.crypto.spec.GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrDefault(stored)
    }



    fun clearActiveSession() {
        prefs?.edit()?.remove("active_username")?.apply()
    }

    private fun cbLoginErr(cb: (Result<AuthUser>) -> Unit, msg: String) = cb(Result.failure(IllegalArgumentException(msg)))

    private fun saveAccount(user: AuthUser, rawPassword: String? = null) {
        val k = user.username.trim().lowercase()
        val safeUser = user.copy(password = null)
        accounts[k] = safeUser
        val editor = prefs?.edit()
            ?.putString("n_$k", safeUser.username)
            ?.putString("g_$k", safeUser.gmail ?: "")
            ?.remove("p_$k")
        if (!rawPassword.isNullOrEmpty()) {
            val salt = generateSaltHex()
            val hash = sha256Hex("$salt:$rawPassword")
            editor?.putString("s_$k", salt)?.putString("h_$k", hash)
        }
        editor?.apply()
    }

    private fun verifyStoredPassword(k: String, inputPassword: String): Boolean {
        if (inputPassword.isEmpty()) return false
        val p = prefs ?: return false
        val salt = p.getString("s_$k", null)
        val expectedHash = p.getString("h_$k", null)
        if (!salt.isNullOrEmpty() && !expectedHash.isNullOrEmpty()) {
            return sha256Hex("$salt:$inputPassword").equals(expectedHash, ignoreCase = true)
        }
        // Kompatibilitas migrasi akun lama yang sempat memakai key p_$k: migrasi ke s_$k + h_$k jika cocok
        val legacyPass = p.getString("p_$k", null)
        if (!legacyPass.isNullOrEmpty() && legacyPass == inputPassword) {
            val newSalt = generateSaltHex()
            val newHash = sha256Hex("$newSalt:$inputPassword")
            p.edit().remove("p_$k").putString("s_$k", newSalt).putString("h_$k", newHash).apply()
            return true
        }
        return false
    }

    private fun generateSaltHex(): String {
        val bytes = ByteArray(16)
        java.security.SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun sha256Hex(value: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun isGmailRegistered(mail: String): Boolean = findAccountByGmail(mail) != null

    internal fun findAccountByGmail(mail: String): AuthUser? {
        if (mail.isBlank()) return null
        accounts.values.firstOrNull { it.gmail?.equals(mail, ignoreCase = true) == true }?.let { return it }
        val p = prefs ?: return null
        for ((key, value) in p.all) {
            if (key.startsWith("g_") && (value as? String)?.equals(mail, ignoreCase = true) == true) {
                val uk = key.removePrefix("g_")
                return findAccount(uk)
            }
        }
        return null
    }

    internal fun findAccount(k: String): AuthUser? {
        accounts[k]?.let { return it }
        val p = prefs ?: return null
        val name = p.getString("n_$k", null) ?: return null
        return AuthUser(name, p.getString("g_$k", null), password = null, isVerified = true).also { accounts[k] = it }
    }
}
