package com.adiessetiawan.babakan09.auth

import android.os.Bundle
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.adiessetiawan.babakan09.R

class LoginActivity : AppCompatActivity() {
    private val service by lazy { AuthService(SupabaseAuthRepository(this)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val savedSession = LocalAuthRepository(this).getActiveSession()
        if (!savedSession.isNullOrBlank()) {
            AuthNavHelper.openFeed(this, savedSession)
            return
        }
        setContentView(R.layout.activity_login)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        val etUser = findViewById<EditText>(R.id.etUsername).apply { hint = "Username / No. WA / Gmail" }
        val etPass = findViewById<EditText>(R.id.etPassword)
        val btnLogin = findViewById<Button>(R.id.btnLogin)
        val pb = findViewById<ProgressBar>(R.id.pbLogin)
        val tvErr = findViewById<TextView>(R.id.tvErrorLogin)

        findViewById<View>(R.id.btnGoToRegister).setOnClickListener { AuthNavHelper.openRegister(this) }

        btnLogin.setOnClickListener {
            service.submitLogin(etUser.text.toString(), etPass.text.toString()) { s ->
                if (!isFinishing && !isDestroyed) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            render(s, btnLogin, pb, tvErr)
                        }
                    }
                }
            }
        }
    }

    private fun render(s: AuthUiState, btn: Button, pb: ProgressBar, tvErr: TextView) {
        btn.isEnabled = s !is AuthUiState.Loading
        pb.visibility = if (s is AuthUiState.Loading) View.VISIBLE else View.GONE
        tvErr.visibility = if (s is AuthUiState.Error) View.VISIBLE else View.GONE
        when (s) {
            is AuthUiState.Success -> {
                Toast.makeText(this, s.message, Toast.LENGTH_SHORT).show()
                AuthNavHelper.openFeed(this, s.user.username)
            }
            is AuthUiState.Error -> tvErr.text = s.message
            else -> Unit
        }
    }
}
