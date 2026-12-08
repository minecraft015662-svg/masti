package com.legacy.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class NodeStatus(val number: Int, val address: String, val online: Boolean, val latencyMs: Long, val detail: String)

/** Lavalink v4 REST: health, automatic failover and search title hints. */
object LavalinkNodes {
    private val client = AudiusApi.http.newBuilder()
        .connectTimeout(3, TimeUnit.SECONDS).readTimeout(4, TimeUnit.SECONDS).callTimeout(5, TimeUnit.SECONDS).build()

    private fun url(n: LavalinkConfig.Node, path: String) = HttpUrl.Builder()
        .scheme(if (n.secure) "https" else "http").host(n.host).port(n.port).addPathSegments(path)

    private fun get(n: LavalinkConfig.Node, url: HttpUrl): JsonObject =
        client.newCall(Request.Builder().url(url).header("Authorization", n.password).build()).execute().use { r ->
            check(r.isSuccessful) { "HTTP ${r.code}" }
            Json.parseToJsonElement(r.body!!.string()) as JsonObject
        }

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun probe(index: Int, n: LavalinkConfig.Node): NodeStatus {
        val address = "${n.host}:${n.port}"
        val start = System.currentTimeMillis()
        return runCatching {
            val info = get(n, url(n, "v4/info").build())
            val ms = System.currentTimeMillis() - start
            val version = (info["version"] as? JsonObject)?.text("semver").orEmpty()
            val sources = (info["sourceManagers"] as? JsonArray)
                ?.joinToString { (it as? JsonPrimitive)?.contentOrNull.orEmpty() }.orEmpty()
            val stats = runCatching { get(n, url(n, "v4/stats").build()) }.getOrNull()
            val players = stats?.let { "${it.text("playingPlayers")}/${it.text("players")}" } ?: "?"
            NodeStatus(index + 1, address, true, ms, "Lavalink $version • $ms ms • playing $players\nSources: $sources")
        }.getOrElse { NodeStatus(index + 1, address, false, 0, "Error: ${it.message?.take(100)}") }
    }

    suspend fun checkAll(): List<NodeStatus> = withContext(Dispatchers.IO) {
        coroutineScope { LavalinkConfig.LAVALINK_NODES.mapIndexed { i, n -> async { probe(i, n) } }.awaitAll() }
    }

    /** The fastest node that answers. */
    fun best(all: List<NodeStatus>): NodeStatus? = all.filter { it.online }.minByOrNull { it.latencyMs }

    /** Up to two real song titles for a query. Tries the next node when one fails. */
    suspend fun titleHints(query: String): List<String> = withContext(Dispatchers.IO) {
        for (n in LavalinkConfig.LAVALINK_NODES) {
            val titles = runCatching {
                val u = url(n, "v4/loadtracks").addQueryParameter("identifier", "ytmsearch:$query").build()
                val data = get(n, u)["data"] as JsonArray
                data.mapNotNull { ((it as? JsonObject)?.get("info") as? JsonObject)?.text("title") }
                    .filter { it.isNotBlank() }.distinct().take(2)
            }.getOrDefault(emptyList())
            if (titles.isNotEmpty()) return@withContext titles
        }
        emptyList()
    }
}
