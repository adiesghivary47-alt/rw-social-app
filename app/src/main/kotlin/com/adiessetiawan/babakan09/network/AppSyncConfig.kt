package com.adiessetiawan.babakan09.network

import com.adiessetiawan.babakan09.core.supabase.SupabaseConfig

enum class DataSourceMode {
    LOCAL_ONLY,
    REMOTE_WITH_LOCAL_CACHE,
    REMOTE_ONLY
}

object AppSyncConfig {
    var mode: DataSourceMode = if (SupabaseConfig.isConfigured) {
        DataSourceMode.REMOTE_WITH_LOCAL_CACHE
    } else {
        DataSourceMode.LOCAL_ONLY
    }

    var baseUrl: String = SupabaseConfig.url

    fun isRemoteEnabled(): Boolean {
        return SupabaseConfig.isConfigured || (mode != DataSourceMode.LOCAL_ONLY && baseUrl.isNotBlank())
    }
}
