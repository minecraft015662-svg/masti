package com.legacy.music

object Config {
    // Supabase dashboard > Project Settings > API
    // (In the GitHub Actions build these two values are filled in automatically from repository secrets)
    const val SUPABASE_URL = "https://YOUR-PROJECT.supabase.co"
    const val SUPABASE_ANON_KEY = "YOUR_SUPABASE_ANON_KEY"

    data class Node(val host: String, val port: Int, val password: String, val secure: Boolean = false)

    // Anyone who has the APK can read these passwords. Do not reuse them anywhere else.
    val LAVALINK_NODES = listOf(
        Node("paid1.zenithhost.online", 19141, "sarthak015662"),
        Node("lavalink.legacycloud.fun", 19175, "Legacycloud"),
        Node("play.zenithhost.online", 19131, "sarthak015662"),
    )
}
