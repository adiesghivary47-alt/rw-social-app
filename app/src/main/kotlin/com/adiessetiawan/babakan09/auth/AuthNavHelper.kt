package com.adiessetiawan.babakan09.auth

import android.app.Activity
import android.content.Intent
import com.adiessetiawan.babakan09.feed.MainActivity

object AuthNavHelper {
    const val EXTRA_USERNAME = "extra_username"

    private fun safeStart(from: Activity, intent: Intent, finishCaller: Boolean = false): Boolean {
        if (from.isFinishing || from.isDestroyed) return false
        val started = runCatching {
            from.startActivity(intent)
            true
        }.getOrDefault(false)
        if (started && finishCaller) {
            runCatching { from.finish() }
        }
        return started
    }

    fun openRegister(from: Activity) {
        safeStart(from, Intent(from, RegisterActivity::class.java))
    }

    fun openLogin(from: Activity) {
        LocalAuthRepository(from).clearActiveSession()
        val intent = Intent(from, LoginActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
        }
        safeStart(from, intent, finishCaller = true)
    }

    fun openFeed(from: Activity, username: String? = null) {
        val repo = LocalAuthRepository(from)
        val resolvedUser = username?.trim()?.takeIf { it.isNotEmpty() } ?: repo.getActiveSession()
        if (!resolvedUser.isNullOrBlank()) {
            repo.setActiveSession(resolvedUser)
        }
        val intent = Intent(from, MainActivity::class.java).apply {
            if (!resolvedUser.isNullOrBlank()) {
                putExtra(EXTRA_USERNAME, resolvedUser)
            }
        }
        safeStart(from, intent, finishCaller = true)
    }
}
