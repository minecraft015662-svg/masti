package com.legacy.music

/**
 * Separate from Config.kt on purpose: the GitHub Actions build rewrites Config.kt with the Supabase secrets,
 * which would delete this key.
 * YouTube Data API v3 key: used ONLY to read song names/artists for the search. No video or audio is played.
 */
object YoutubeConfig {
    const val API_KEY = "AIzaSyCNaa26MJEfqZDIoup_M60_Mvv1whKAaRY"
}
