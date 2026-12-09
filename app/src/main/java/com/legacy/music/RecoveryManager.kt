package com.legacy.music

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Bounded playback recovery for authorized provider streams.
 * A failed stream is never treated as proof that the next queue item should play.
 */
object RecoveryManager {
    private val backoffMs = longArrayOf(700L, 1_400L, 2_800L)

    /**
     * Refreshes an expiring provider URL first, then asks the provider adapter for an alternate
     * official endpoint. Returns a fresh HTTPS URL or null after bounded retries.
     */
    suspend fun recover(
        track: Track,
        failedUrl: String,
        isOnline: () -> Boolean,
        refresh: suspend () -> String?,
        alternate: suspend () -> String?,
    ): String? {
        if (track.providerId !in setOf("audius", "jamendo")) return null
        for (waitMs in backoffMs) {
            if (!isOnline()) return null
            delay(waitMs)
            if (!isOnline()) return null

            val refreshed = try {
                refresh()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (validReplacement(refreshed, failedUrl)) return refreshed!!

            val fallback = try {
                alternate()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (validReplacement(fallback, failedUrl)) return fallback!!
        }
        return null
    }

    private fun validReplacement(candidate: String?, failedUrl: String): Boolean =
        !candidate.isNullOrBlank() && candidate.startsWith("https://") && candidate != failedUrl
}
