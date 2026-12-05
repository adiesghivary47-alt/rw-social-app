package com.adiessetiawan.babakan09.auth

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.adiessetiawan.babakan09.R

class RegisterActivity : AppCompatActivity() {
    private val service by lazy { AuthService(SupabaseAuthRepository(this)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_register)

        val etUser = findViewById<EditText>(R.id.etRegUsername)
        val etPass = findViewById<EditText>(R.id.etRegPassword)
        val etGmail = findViewById<EditText>(R.id.etRegGmail)
        val boxVerify = findViewById<LinearLayout>(R.id.layoutVerificationSection)
        val tvVerify = findViewById<TextView>(R.id.tvVerificationInfo)
        val etCode = findViewById<EditText>(R.id.etVerificationCode)
        val btnVerify = findViewById<Button>(R.id.btnVerifyCode)
        val btnReg = findViewById<Button>(R.id.btnRegister)
        val pb = findViewById<ProgressBar>(R.id.pbRegister)
        val tvErr = findViewById<TextView>(R.id.tvErrorRegister)

        findViewById<View>(R.id.btnBackToLogin).setOnClickListener { AuthNavHelper.openLogin(this) }

        btnReg.setOnClickListener {
            service.requestGmailVerification(etUser.text.toString(), etPass.text.toString(), etGmail.text.toString()) { s ->
                runOnUiThread { render(s, btnReg, btnVerify, pb, tvErr, boxVerify, tvVerify, etUser, etPass, etGmail) }
            }
        }

        btnVerify.setOnClickListener {
            service.confirmGmailVerification(etUser.text.toString(), etPass.text.toString(), etGmail.text.toString(), etCode.text.toString()) { s ->
                runOnUiThread { render(s, btnReg, btnVerify, pb, tvErr, boxVerify, tvVerify, etUser, etPass, etGmail) }
            }
        }
    }

    private fun render(
        s: AuthUiState,
        btnReg: Button,
        btnVerify: Button,
        pb: ProgressBar,
        tvErr: TextView,
        boxVerify: LinearLayout,
        tvVerify: TextView,
        etUser: EditText,
        etPass: EditText,
        etGmail: EditText
    ) {
        btnReg.isEnabled = s !is AuthUiState.Loading
        btnVerify.isEnabled = s !is AuthUiState.Loading
        pb.visibility = if (s is AuthUiState.Loading) View.VISIBLE else View.GONE
        tvErr.visibility = if (s is AuthUiState.Error) View.VISIBLE else View.GONE
        when (s) {
            is AuthUiState.VerificationSent -> {
                etUser.isEnabled = false
                etPass.isEnabled = false
                etGmail.isEnabled = false
                btnReg.text = "Kirim Ulang Kode Gmail"
                boxVerify.visibility = View.VISIBLE
                tvVerify.text = "Cek inbox/spam ${s.gmail}: klik link konfirmasi (atau isi 6 digit kode), lalu tekan Verifikasi"
                Toast.makeText(this, s.message, Toast.LENGTH_SHORT).show()
            }
            is AuthUiState.Success -> {
                Toast.makeText(this, s.message, Toast.LENGTH_LONG).show()
                AuthNavHelper.openLogin(this)
            }
            is AuthUiState.Error -> tvErr.text = s.message
            else -> Unit
        }
    }
}
