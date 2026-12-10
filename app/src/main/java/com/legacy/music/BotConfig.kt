package com.legacy.music

/**
 * Link to the Discord bot (its website: the Nova site port or the web panel port).
 * Kept in its own file on purpose: Config.kt is overwritten by the GitHub build, this file is not.
 *
 * BASE_URL  address of the bot website the app calls, no trailing slash.
 *           Examples: "http://play.zenithhost.online:19132"  or  "https://panel.yourdomain.com"
 *           If it starts with http:// the host must also be listed in res/xml/network_security_config.xml
 *           (play.zenithhost.online, paid1.zenithhost.online and lavalink.legacycloud.fun already are).
 * API_KEY   same value as APP_API_KEY in the bot's .env. Leave "" when the bot has no APP_API_KEY.
 * Set BASE_URL to "" to switch the whole Discord link off.
 */
object BotConfig {
    const val BASE_URL = "http://play.zenithhost.online:19132"
    const val API_KEY = ""

    val enabled: Boolean get() = BASE_URL.isNotBlank()
}
