package com.legacy.music

object Config {
    // >>> Put the public HTTPS address of YOUR webpanel here (the site that runs webpanel.py), no trailing slash.
    const val WEBPANEL_URL = "https://music.sarthak.bond"

    // Supabase dashboard > Project Settings > API
    // (In the GitHub Actions build these two values are filled in automatically from repository secrets)
    const val SUPABASE_URL = "https://vfikyrhxkcbsonlwvlrm.supabase.co"
    const val SUPABASE_ANON_KEY = "sb_publishable_y2PxYV-dDnLN6lgzEcGcIA_h7qeVv3x"
}
