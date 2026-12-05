package com.adiessetiawan.babakan09.auth

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.adiessetiawan.babakan09.R
import java.net.URLEncoder

class RegisterActivity : AppCompatActivity() {
    private val service by lazy { AuthService(SupabaseAuthRepository(this)) }
    private val ketuaRwWa = "6287785992733"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_register)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        val etUser = findViewById<EditText>(R.id.etRegUsername)
        val etPass = findViewById<EditText>(R.id.etRegPassword)
        val etGmail = findViewById<EditText>(R.id.etRegGmail).apply {
            hint = "No. WhatsApp / Gmail"
        }
        val boxVerify = findViewById<LinearLayout>(R.id.layoutVerificationSection)
        val tvVerify = findViewById<TextView>(R.id.tvVerificationInfo)
        val etCode = findViewById<EditText>(R.id.etVerificationCode).apply {
            hint = "Masukkan Kode dari Ketua RW"
            inputType = android.text.InputType.TYPE_CLASS_TEXT
        }
        val btnVerify = findViewById<Button>(R.id.btnVerifyCode)
        val btnReg = findViewById<Button>(R.id.btnRegister).apply { text = "Daftar & Minta Kode RW" }
        val pb = findViewById<ProgressBar>(R.id.pbRegister)
        val tvErr = findViewById<TextView>(R.id.tvErrorRegister)

        val btnChatRw = Button(this).apply {
            text = "Chat Ketua RW via WhatsApp"
            isAllCaps = false
            setBackgroundColor(0xFF16A34A.toInt())
            setTextColor(0xFFFFFFFF.toInt())
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (8 * resources.displayMetrics.density).toInt()
            }
            layoutParams = lp
            setOnClickListener {
                val u = etUser.text?.toString()?.trim().orEmpty()
                val contact = etGmail.text?.toString()?.trim().orEmpty()
                val msg = "Halo Ketua RW 09, saya $u ($contact) mohon kode persetujuan daftar aplikasi Babakan 09."
                val url = "https://wa.me/$ketuaRwWa?text=" + URLEncoder.encode(msg, "UTF-8")
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    .onFailure { Toast.makeText(this@RegisterActivity, "WhatsApp tidak ditemukan", Toast.LENGTH_SHORT).show() }
            }
        }
        boxVerify.addView(btnChatRw, 1)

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
                btnReg.visibility = View.GONE
                boxVerify.visibility = View.VISIBLE
                tvVerify.text = "Klik tombol WhatsApp di bawah untuk minta kode ke Ketua RW (087785992733), lalu masukkan kodenya."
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
