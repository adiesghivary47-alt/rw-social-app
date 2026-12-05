package com.adiessetiawan.babakan09.core.supabase

import com.adiessetiawan.babakan09.BuildConfig

object SupabaseConfig {
    val url: String = BuildConfig.SUPABASE_URL
    val anonKey: String = BuildConfig.SUPABASE_ANON_KEY

    val isConfigured: Boolean
        get() = url.isNotBlank() && anonKey.isNotBlank()
}
