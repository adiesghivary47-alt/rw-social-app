package com.adiessetiawan.babakan09.auth

class AuthService(private val repo: AuthRepository) {
    fun submitLogin(u: String, p: String, cb: (AuthUiState) -> Unit) {
        val user = u.trim()
        if (user.length < 3) return cb(AuthUiState.Error("Username min 3 karakter"))
        if (p.length < 6) return cb(AuthUiState.Error("Password min 6 karakter"))
        cb(AuthUiState.Loading)
        repo.login(user, p) { r ->
            cb(r.fold({ AuthUiState.Success(it, "Masuk sebagai ${it.username}") }, { AuthUiState.Error(it.message ?: "Gagal masuk") }))
        }
    }

    fun requestGmailVerification(u: String, p: String, g: String, cb: (AuthUiState) -> Unit) {
        val user = u.trim()
        val mail = g.trim().lowercase()
        if (user.length < 3) return cb(AuthUiState.Error("Username min 3 karakter"))
        if (p.length < 6) return cb(AuthUiState.Error("Password min 6 karakter"))
        if (!mail.endsWith("@gmail.com") || mail.length <= 10) return cb(AuthUiState.Error("Gunakan @gmail.com valid"))
        cb(AuthUiState.Loading)
        repo.requestVerificationCode(user, p, mail) { r ->
            cb(r.fold({ status ->
                if (status == "AUTO_VERIFIED") {
                    AuthUiState.Success(AuthUser(user, mail, null, true), "Akun $user berhasil dibuat & aktif!")
                } else {
                    AuthUiState.VerificationSent(user, mail, status, "Cek Gmail $mail (klik link atau masukkan kode 6 digit)")
                }
            }, { AuthUiState.Error(it.message ?: "Gagal kirim verifikasi") }))
        }
    }

    fun confirmGmailVerification(u: String, p: String, g: String, code: String, cb: (AuthUiState) -> Unit) {
        val otp = code.trim()
        if (otp.isNotEmpty() && otp.length != 6) {
            return cb(AuthUiState.Error("Masukkan 6 digit kode, atau kosongkan jika sudah klik link di Gmail"))
        }
        cb(AuthUiState.Loading)
        repo.verifyAndRegister(u, p, g, otp.ifEmpty { "LINK_CONFIRMED" }) { r ->
            cb(r.fold({ AuthUiState.Success(it, "Akun ${it.username} terverifikasi") }, { AuthUiState.Error(it.message ?: "Verifikasi gagal") }))
        }
    }
}
