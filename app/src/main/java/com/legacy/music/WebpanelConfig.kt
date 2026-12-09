package com.legacy.music

/** Separate from Config.kt because the GitHub Actions build rewrites Config.kt from secrets. */
object WebpanelConfig {
    // >>> Public HTTPS address of YOUR webpanel (the site that runs webpanel.py), no trailing slash.
    const val URL = "https://music.sarthak.bond"
}
