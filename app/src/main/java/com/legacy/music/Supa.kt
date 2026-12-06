package com.legacy.music

import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.storage.Storage

object Supa {
    val client = createSupabaseClient(Config.SUPABASE_URL, Config.SUPABASE_ANON_KEY) {
        install(Auth) {
            scheme = "legacymusic"
            host = "login"
        }
        install(Postgrest)
        install(Storage)
    }
}
