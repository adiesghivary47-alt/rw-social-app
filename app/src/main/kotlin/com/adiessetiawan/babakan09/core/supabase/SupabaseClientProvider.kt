package com.adiessetiawan.babakan09.core.supabase

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.storage.Storage

/**
 * Penyedia instance SupabaseClient untuk BABAKAN 09.
 * Mengembalikan null bila SUPABASE_URL atau SUPABASE_ANON_KEY belum dikonfigurasi.
 */
object SupabaseClientProvider {
    @Volatile
    private var cachedClient: SupabaseClient? = null
    private var cachedUrl: String? = null
    private var cachedAnonKey: String? = null

    fun createClientOrNull(): SupabaseClient? {
        if (!SupabaseConfig.isConfigured) {
            return null
        }

        val currentUrl = SupabaseConfig.url.trim()
        val currentKey = SupabaseConfig.anonKey.trim()

        val existing = cachedClient
        if (existing != null && cachedUrl == currentUrl && cachedAnonKey == currentKey) {
            return existing
        }

        return synchronized(this) {
            val rechecked = cachedClient
            if (rechecked != null && cachedUrl == currentUrl && cachedAnonKey == currentKey) {
                return@synchronized rechecked
            }

            createSupabaseClient(
                supabaseUrl = currentUrl,
                supabaseKey = currentKey
            ) {
                install(Auth)
                install(Postgrest)
                install(Storage)
            }.also { created ->
                cachedClient = created
                cachedUrl = currentUrl
                cachedAnonKey = currentKey
            }
        }
    }
}
