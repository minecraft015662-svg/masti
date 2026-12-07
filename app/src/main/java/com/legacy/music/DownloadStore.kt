package com.legacy.music

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.io.File

/** Downloaded songs are saved in the app's private storage so they play without internet. */
class DownloadStore(ctx: Context) {
    private val dir = File(ctx.filesDir, "downloads").apply { mkdirs() }
    private val metaFile = File(ctx.filesDir, "downloads.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val ser = ListSerializer(Track.serializer())

    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<Track>> = _items

    private fun load(): List<Track> = runCatching {
        json.decodeFromString(ser, metaFile.readText())
            .filter { t -> t.localAudio?.let { File(Uri.parse(it).path!!).exists() } == true }
    }.getOrDefault(emptyList())

    private fun persist() = metaFile.writeText(json.encodeToString(ser, _items.value))

    private fun fetchTo(url: String, dest: File) {
        val tmp = File(dest.path + ".part")
        AudiusApi.http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) error("HTTP ${r.code}")
            r.body!!.byteStream().use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
        }
        tmp.renameTo(dest)
    }

    suspend fun download(t: Track) = withContext(Dispatchers.IO) {
        val audio = File(dir, "${t.id}.mp3")
        // Use a fresh, verified official stream URL. Never rebuild it from mutable host state.
        val streamUrl = AudiusApi.resolvePlayableStream(t)
            ?: throw java.io.IOException("This track is unavailable or its creator restricts API streaming")
        fetchTo(streamUrl, audio)
        val cover = File(dir, "${t.id}.jpg")
        if (t.image.isNotBlank()) runCatching { fetchTo(t.image, cover) }
        val saved = t.copy(
            localAudio = Uri.fromFile(audio).toString(),
            localImage = if (cover.exists()) Uri.fromFile(cover).toString() else null,
        )
        _items.value = _items.value.filter { it.id != t.id } + saved
        persist()
    }

    fun delete(t: Track) {
        File(dir, "${t.id}.mp3").delete()
        File(dir, "${t.id}.jpg").delete()
        _items.value = _items.value.filter { it.id != t.id }
        persist()
    }

    /** Space used by downloaded songs, in bytes. */
    fun sizeBytes(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0L

    fun clearAll() = _items.value.toList().forEach { delete(it) }
}
