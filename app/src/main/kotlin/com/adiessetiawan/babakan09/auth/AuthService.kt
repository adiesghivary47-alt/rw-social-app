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

    fun requestGmailVerification(u: String, p: String, contact: String, cb: (AuthUiState) -> Unit) {
        val user = u.trim()
        val rawContact = contact.trim()
        if (user.length < 3) return cb(AuthUiState.Error("Username min 3 karakter"))
        if (p.length < 6) return cb(AuthUiState.Error("Password min 6 karakter"))
        if (rawContact.length < 6) return cb(AuthUiState.Error("Isi No. WhatsApp atau Gmail yang valid"))
        cb(AuthUiState.VerificationSent(user, rawContact, "WA_RW", "Hubungi Ketua RW via WhatsApp untuk mendapatkan kode warga"))
    }

    fun confirmGmailVerification(u: String, p: String, contact: String, code: String, cb: (AuthUiState) -> Unit) {
        val rwCode = code.trim()
        if (rwCode.isEmpty()) return cb(AuthUiState.Error("Masukkan Kode Persetujuan dari Ketua RW"))
        cb(AuthUiState.Loading)
        repo.verifyAndRegister(u, p, contact, rwCode) { r ->
            cb(r.fold({ AuthUiState.Success(it, "Akun ${it.username} disetujui & aktif!") }, { AuthUiState.Error(it.message ?: "Verifikasi gagal") }))
        }
    }
}
