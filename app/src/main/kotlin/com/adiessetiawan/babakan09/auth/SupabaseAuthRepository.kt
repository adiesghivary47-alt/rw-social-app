package com.adiessetiawan.babakan09.auth

import android.content.Context
import com.adiessetiawan.babakan09.core.supabase.SupabaseClientProvider
import com.adiessetiawan.babakan09.core.supabase.SupabaseConfig
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SupabaseProfileRow(
    val username: String,
    val gmail: String? = null,
    @SerialName("updated_at") val updatedAt: Long = System.currentTimeMillis()
)

class SupabaseAuthRepository(
    context: Context? = null,
    private val fallback: LocalAuthRepository = LocalAuthRepository(context)
) : AuthRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun requestVerificationCode(u: String, p: String, g: String, cb: (Result<String>) -> Unit) {
        if (!SupabaseConfig.isConfigured) {
            fallback.requestVerificationCode(u, p, g, cb)
            return
        }
        val cleanUser = u.trim()
        val cleanMail = g.trim().lowercase()
        scope.launch {
            runCatching {
                val client = SupabaseClientProvider.createClientOrNull()
                    ?: error("Klien Supabase tidak tersedia")
                client.auth.signUpWith(Email) {
                    email = cleanMail
                    password = p
                    data = kotlinx.serialization.json.buildJsonObject {
                        put("username", kotlinx.serialization.json.JsonPrimitive(cleanUser))
                    }
                }
                upsertProfileRow(cleanUser, cleanMail)
                "GMAIL_OTP"
            }.onSuccess { code ->
                cb(Result.success(code))
            }.onFailure { err ->
                cb(Result.failure(IllegalStateException(mapAuthError(err))))
            }
        }
    }

    override fun verifyAndRegister(u: String, p: String, g: String, code: String, cb: (Result<AuthUser>) -> Unit) {
        val cleanUser = u.trim()
        val cleanCode = code.trim().uppercase()
        val validCodes = setOf("RW09-2026", "BABAKAN09")
        if (cleanCode !in validCodes) {
            cb(Result.failure(IllegalStateException("Kode Ketua RW salah. Hubungi Ketua RW via WhatsApp.")))
            return
        }

        val rawContact = g.trim()
        val authEmail = if (rawContact.contains("@")) {
            rawContact.lowercase()
        } else {
            val digits = rawContact.filter { it.isDigit() }.ifEmpty { cleanUser.lowercase().filter { it.isLetterOrDigit() } }
            "${digits}@warga.babakan09.id"
        }

        if (!SupabaseConfig.isConfigured) {
            fallback.requestVerificationCode(cleanUser, p, authEmail) { codeRes ->
                codeRes.onSuccess { localOtp ->
                    fallback.verifyAndRegister(cleanUser, p, authEmail, localOtp, cb)
                }.onFailure { err ->
                    cb(Result.failure(err))
                }
            }
            return
        }

        scope.launch {
            runCatching {
                val client = SupabaseClientProvider.createClientOrNull()
                    ?: error("Klien Supabase tidak tersedia")

                val signUpErr = runCatching {
                    client.auth.signUpWith(Email) {
                        email = authEmail
                        password = p
                        data = kotlinx.serialization.json.buildJsonObject {
                            put("username", kotlinx.serialization.json.JsonPrimitive(cleanUser))
                        }
                    }
                }.exceptionOrNull()

                if (signUpErr != null && !signUpErr.message.orEmpty().contains("already registered", ignoreCase = true)) {
                    throw signUpErr
                }

                if (client.auth.currentSessionOrNull() == null) {
                    client.auth.signInWith(Email) {
                        email = authEmail
                        password = p
                    }
                }

                upsertProfileRow(cleanUser, authEmail)
                fallback.register(cleanUser, authEmail) {}
                fallback.setActiveSession(cleanUser)
                AuthUser(username = cleanUser, gmail = authEmail, password = null, isVerified = true)
            }.onSuccess { user ->
                cb(Result.success(user))
            }.onFailure { err ->
                cb(Result.failure(IllegalStateException(mapAuthError(err))))
            }
        }
    }

    override fun register(username: String, gmail: String, onResult: (Result<AuthUser>) -> Unit) {
        fallback.register(username, gmail) { res ->
            res.onSuccess { user ->
                if (SupabaseConfig.isConfigured) {
                    scope.launch { upsertProfileRow(user.username, user.gmail) }
                }
            }
            onResult(res)
        }
    }

    override fun login(username: String, password: String, onResult: (Result<AuthUser>) -> Unit) {
        if (!SupabaseConfig.isConfigured) {
            fallback.login(username, password, onResult)
            return
        }
        val rawInput = username.trim()
        val inputPassword = password
        scope.launch {
            runCatching {
                val client = SupabaseClientProvider.createClientOrNull()
                    ?: error("Klien Supabase tidak tersedia")

                val isPhoneOnly = !rawInput.contains("@") && rawInput.any { it.isDigit() } && rawInput.none { it.isLetter() }
                val resolvedEmail = when {
                    rawInput.contains("@") -> rawInput.lowercase()
                    isPhoneOnly -> "${rawInput.filter { it.isDigit() }}@warga.babakan09.id"
                    else -> {
                        val matchedLocal = runCatching { fallback.findAccount(rawInput.lowercase())?.gmail }.getOrNull()
                        val matchedRemote = runCatching {
                            client.from("profiles")
                                .select { filter { ilike("username", rawInput) } }
                                .decodeList<SupabaseProfileRow>()
                                .firstOrNull()
                                ?.gmail
                        }.getOrNull()
                        val found = matchedLocal?.takeIf { it.isNotBlank() } ?: matchedRemote?.takeIf { it.isNotBlank() }
                        if (!found.isNullOrBlank()) found.trim().lowercase()
                        else error("Username belum ditemukan. Coba masuk memakai No. WA atau Gmail terdaftar.")
                    }
                }

                client.auth.signInWith(Email) {
                    email = resolvedEmail
                    this.password = inputPassword
                }

                val profile = runCatching {
                    client.from("profiles")
                        .select { filter { ilike("gmail", resolvedEmail) } }
                        .decodeList<SupabaseProfileRow>()
                        .firstOrNull()
                }.getOrNull()

                val displayName = profile?.username?.takeIf { it.isNotBlank() }
                    ?: fallback.findAccountByGmail(resolvedEmail)?.username?.takeIf { it.isNotBlank() }
                    ?: rawInput.substringBefore("@").ifBlank { resolvedEmail }

                upsertProfileRow(displayName, resolvedEmail)
                fallback.register(displayName, resolvedEmail) {}
                fallback.setActiveSession(displayName)
                AuthUser(username = displayName, gmail = resolvedEmail, password = null, isVerified = true)
            }.onSuccess { user ->
                onResult(Result.success(user))
            }.onFailure { err ->
                fallback.login(rawInput, inputPassword) { localRes ->
                    if (localRes.isSuccess) {
                        onResult(localRes)
                    } else {
                        onResult(Result.failure(IllegalStateException(mapAuthError(err))))
                    }
                }
            }
        }
    }

    private fun mapAuthError(err: Throwable): String {
        val msg = err.message.orEmpty()
        return when {
            msg.contains("Email not confirmed", ignoreCase = true) ->
                "Email belum dikonfirmasi. Cek inbox/spam Gmail lalu selesaikan verifikasi."
            msg.contains("Invalid login credentials", ignoreCase = true) ->
                "Email/username atau password salah, atau akun Gmail belum diverifikasi."
            msg.contains("User already registered", ignoreCase = true) ->
                "Gmail sudah terdaftar. Silakan langsung masuk atau gunakan Gmail lain."
            msg.contains("Token has expired", ignoreCase = true) || msg.contains("otp", ignoreCase = true) ->
                "Kode verifikasi Gmail salah atau kedaluwarsa. Klik Kirim Ulang Kode."
            msg.isNotBlank() -> msg
            else -> "Gagal memproses autentikasi Supabase"
        }
    }

    private suspend fun upsertProfileRow(username: String, gmail: String?) {
        val client = SupabaseClientProvider.createClientOrNull() ?: return
        runCatching {
            client.from("profiles").upsert(
                SupabaseProfileRow(
                    username = username.trim(),
                    gmail = gmail?.trim()?.lowercase(),
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    fun updatePassword(newPassword: String, onResult: (Result<Unit>) -> Unit) {
        if (!SupabaseConfig.isConfigured) {
            onResult(Result.success(Unit))
            return
        }
        scope.launch {
            runCatching {
                val client = SupabaseClientProvider.createClientOrNull()
                    ?: error("Klien Supabase tidak tersedia")
                client.auth.updateUser {
                    password = newPassword
                }
            }.onSuccess {
                onResult(Result.success(Unit))
            }.onFailure { err ->
                onResult(Result.failure(IllegalStateException(mapAuthError(err))))
            }
        }
    }
}
