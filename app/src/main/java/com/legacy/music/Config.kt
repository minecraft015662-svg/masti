package com.legacy.music

object Config {
    // Supabase dashboard > Project Settings > API
    // (In the GitHub Actions build these two values are filled in automatically from repository secrets)
    const val SUPABASE_URL = "https://YOUR-PROJECT.supabase.co"
    const val SUPABASE_ANON_KEY = "YOUR_SUPABASE_ANON_KEY"

    // YouTube Data API v3 key: used ONLY to read song names/artists for the search. No video or audio is played.
    // Restrict this key in Google Cloud (API: YouTube Data API v3 only, and Android app restriction).
    const val YOUTUBE_API_KEY = "AIzaSyCNaa26MJEfqZDIoup_M60_Mvv1whKAaRY"
}
