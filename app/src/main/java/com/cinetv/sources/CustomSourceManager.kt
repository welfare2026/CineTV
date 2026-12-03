package com.cinetv.sources

import com.cinetv.data.CustomSourceDao
import com.cinetv.data.CustomSourceEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

enum class SourceType(val label: String, val searchable: Boolean) {
    JELLYFIN("Jellyfin server", true),
    JSON_FEED("CineTV JSON catalogue", true),
    PUBLIC_DOMAIN_TORRENTS("Public Domain Torrents", true),
    UNSUPPORTED("Unsupported website", false),
    UNREACHABLE("Unreachable", false),
    UNKNOWN("Not tested", false),
}

data class ConnectionResult(val type: SourceType, val message: String)

/**
 * "My Sources": user-saved URLs. A saved URL is only searchable if it exposes an API we have an adapter for
 * (Jellyfin, or a CineTV JSON catalogue feed). Any other website is reported as unsupported — it is never scraped.
 */
class CustomSourceManager(
    private val dao: CustomSourceDao,
    private val http: OkHttpClient,
    private val json: Json,
) {
    val sources: Flow<List<CustomSourceEntity>> = dao.observeAll()

    /** Returns an error message, or null when the URL is acceptable. */
    fun validate(rawUrl: String): String? {
        val url = rawUrl.trim()
        if (url.isEmpty()) return "Enter a URL"
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return "URL must start with http:// or https://"
        val parsed = url.toHttpUrlOrNull() ?: return "This is not a valid web address"
        if (parsed.host.isBlank()) return "The address has no host name"
        return null
    }

    private fun normalize(url: String) = url.trim().trimEnd('/')

    suspend fun add(name: String, url: String, apiKey: String?): Result<Long> {
        validate(url)?.let { return Result.failure(IllegalArgumentException(it)) }
        val clean = normalize(url)
        if (dao.countWithUrl(clean) > 0) return Result.failure(IllegalArgumentException("This URL is already saved"))
        val entity = CustomSourceEntity(
            name = name.trim().ifEmpty { clean.toHttpUrlOrNull()?.host ?: clean },
            url = clean,
            apiKey = apiKey?.trim()?.ifEmpty { null },
        )
        val id = dao.insert(entity)
        testAndStore(entity.copy(id = id))
        return Result.success(id)
    }

    suspend fun edit(entity: CustomSourceEntity, name: String, url: String, apiKey: String?): Result<Unit> {
        validate(url)?.let { return Result.failure(IllegalArgumentException(it)) }
        val clean = normalize(url)
        if (dao.countWithUrl(clean, entity.id) > 0) return Result.failure(IllegalArgumentException("This URL is already saved"))
        val updated = entity.copy(name = name.trim().ifEmpty { entity.name }, url = clean, apiKey = apiKey?.trim()?.ifEmpty { null })
        dao.update(updated)
        testAndStore(updated)
        return Result.success(Unit)
    }

    suspend fun delete(entity: CustomSourceEntity) = dao.delete(entity)
    suspend fun setEnabled(entity: CustomSourceEntity, enabled: Boolean) = dao.update(entity.copy(enabled = enabled))
    suspend fun setDefault(entity: CustomSourceEntity) = dao.setDefault(entity.id)

    suspend fun testAndStore(entity: CustomSourceEntity): ConnectionResult {
        val result = test(entity)
        dao.get(entity.id)?.let {
            dao.update(it.copy(type = result.type.name, status = result.message, lastCheckedMs = System.currentTimeMillis()))
        }
        return result
    }

    suspend fun test(entity: CustomSourceEntity): ConnectionResult = withContext(Dispatchers.IO) {
        val base = entity.url
        try {
            if (com.cinetv.providers.PublicDomainTorrentsProvider.matches(base)) {
                return@withContext if (isReachable("https://www.publicdomaintorrents.info/nshowcat.html?category=ALL"))
                    ConnectionResult(SourceType.PUBLIC_DOMAIN_TORRENTS, "Connected · public-domain film catalogue")
                else ConnectionResult(SourceType.UNREACHABLE, "Public Domain Torrents is not responding")
            }
            // 1. Jellyfin exposes an unauthenticated public info endpoint.
            getJson("$base/System/Info/Public")?.let { info ->
                val product = info["ProductName"]?.jsonPrimitive?.content.orEmpty()
                val version = info["Version"]?.jsonPrimitive?.content.orEmpty()
                if (product.contains("Jellyfin", true) || info.containsKey("LocalAddress")) {
                    if (entity.apiKey.isNullOrBlank()) {
                        return@withContext ConnectionResult(SourceType.JELLYFIN, "Jellyfin $version found – add an API key to search it")
                    }
                    val ok = isSuccess("$base/Items?Limit=1&Recursive=true&IncludeItemTypes=Movie&api_key=${entity.apiKey}")
                    return@withContext if (ok) ConnectionResult(SourceType.JELLYFIN, "Connected · Jellyfin $version")
                    else ConnectionResult(SourceType.JELLYFIN, "Jellyfin $version found, but the API key was rejected")
                }
            }
            // 2. CineTV JSON catalogue feed: {"movies":[...]}
            getJson(base)?.let { obj ->
                if (obj["movies"] is JsonArray) {
                    val n = (obj["movies"] as JsonArray).size
                    return@withContext ConnectionResult(SourceType.JSON_FEED, "Connected · catalogue with $n movies")
                }
            }
            // 3. Reachable but no supported API.
            if (isReachable(base)) ConnectionResult(
                SourceType.UNSUPPORTED,
                "Reachable, but this website has no supported API, so it can't be searched automatically",
            ) else ConnectionResult(SourceType.UNREACHABLE, "Server responded with an error")
        } catch (e: IOException) {
            ConnectionResult(SourceType.UNREACHABLE, "Cannot connect: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun getJson(url: String): JsonObject? {
        http.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { r ->
            if (!r.isSuccessful) return null
            val ct = r.header("Content-Type").orEmpty()
            val body = r.body?.string() ?: return null
            if (!ct.contains("json") && !body.trimStart().startsWith("{")) return null
            return runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        }
    }

    private fun isSuccess(url: String): Boolean =
        http.newCall(Request.Builder().url(url).build()).execute().use { it.isSuccessful }

    private fun isReachable(url: String): Boolean =
        http.newCall(Request.Builder().url(url).head().build()).execute().use { it.code < 500 }
}
