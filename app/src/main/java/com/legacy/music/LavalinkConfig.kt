package com.legacy.music

// Kept apart from Config.kt, which the GitHub Actions build overwrites
object LavalinkConfig {
    data class Node(val host: String, val port: Int, val password: String, val secure: Boolean = false)

    // Anyone who has the APK can read these passwords. Do not reuse them anywhere else.
    val LAVALINK_NODES = listOf(
        Node("paid1.zenithhost.online", 19141, "sarthak015662"),
        Node("lavalink.legacycloud.fun", 19175, "Legacycloud"),
        Node("play.zenithhost.online", 19131, "sarthak015662"),
    )
}
