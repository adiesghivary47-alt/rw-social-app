package com.adiessetiawan.babakan09

import com.adiessetiawan.babakan09.auth.AuthRepository
import com.adiessetiawan.babakan09.auth.AuthService
import com.adiessetiawan.babakan09.auth.AuthUiState
import com.adiessetiawan.babakan09.auth.AuthUser
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthServiceTest {
    private val fakeRepo = object : AuthRepository {
        override fun requestVerificationCode(u: String, p: String, g: String, cb: (Result<String>) -> Unit) = cb(Result.success("WA_RW"))
        override fun verifyAndRegister(u: String, p: String, g: String, code: String, cb: (Result<AuthUser>) -> Unit) =
            cb(Result.success(AuthUser(u, g, null, true)))
        override fun register(username: String, gmail: String, onResult: (Result<AuthUser>) -> Unit) =
            onResult(Result.success(AuthUser(username, gmail, null, true)))
        override fun login(username: String, password: String, onResult: (Result<AuthUser>) -> Unit) =
            onResult(Result.success(AuthUser(username, null, null, true)))
    }

    @Test
    fun `login menolak username terlalu pendek`() {
        var result: AuthUiState? = null
        AuthService(fakeRepo).submitLogin("ab", "123456") { result = it }
        assertTrue(result is AuthUiState.Error)
    }

    @Test
    fun `daftar menolak kode RW kosong`() {
        var result: AuthUiState? = null
        AuthService(fakeRepo).confirmGmailVerification("adies", "123456", "0812345678", "") { result = it }
        assertTrue(result is AuthUiState.Error)
    }
}
