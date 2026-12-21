package com.gamerack.launcher

import android.text.Html
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class MetadataSource(val label: String) {
    STEAM("Steam"),
    WIKIPEDIA("Wikipedia")
}

data class MetadataCandidate(
    val source: MetadataSource,
    val title: String,
    val description: String = "",
    val coverUrls: List<String> = emptyList(),
    val steamAppId: Int = 0
)

data class ResolvedMetadata(
    val title: String,
    val description: String,
    val coverUrls: List<String>
)

object MetadataFetcher {

    private const val USER_AGENT = "GameRack/0.1 (Android game launcher)"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 12_000
    private const val MAX_JSON_BYTES = 2 * 1024 * 1024
    private const val MAX_IMAGE_BYTES = 10 * 1024 * 1024
    private const val MAX_REDIRECTS = 5
    private const val MAX_DESCRIPTION_CHARS = 420

    fun search(query: String): List<MetadataCandidate> {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return emptyList()

        val steamHits = try {
            searchSteam(cleaned)
        } catch (_: Exception) {
            emptyList()
        }

        val wikiHits = try {
            searchWikipedia(cleaned)
        } catch (_: Exception) {
            emptyList()
        }

        return steamHits + wikiHits
    }

    fun resolveCandidate(candidate: MetadataCandidate): ResolvedMetadata {
        if (candidate.source == MetadataSource.STEAM && candidate.steamAppId > 0) {
            return resolveSteamDetails(candidate)
        }
        return ResolvedMetadata(
            title = candidate.title,
            description = candidate.description,
            coverUrls = candidate.coverUrls
        )
    }

    fun downloadFirstValidImage(urls: List<String>): ByteArray? {
        urls.forEach { url ->
            if (url.isBlank()) return@forEach
            val bytes = httpGetBytes(url, MAX_IMAGE_BYTES) ?: return@forEach
            if (looksLikeImage(bytes)) {
                return bytes
            }
        }
        return null
    }

    private fun searchSteam(query: String): List<MetadataCandidate> {
        val url = "https://store.steampowered.com/api/storesearch/?term=${encode(query)}&l=english&cc=US"
        val body = httpGetText(url) ?: return emptyList()
        val items = JSONObject(body).optJSONArray("items") ?: return emptyList()

        val results = mutableListOf<MetadataCandidate>()
        val limit = minOf(items.length(), 5)
        for (i in 0 until limit) {
            val item = items.optJSONObject(i) ?: continue
            val appId = item.optInt("id", 0)
            val name = item.optString("name", "").trim()
            if (appId <= 0 || name.isEmpty()) continue
            val tiny = item.optString("tiny_image", "").trim()
            val urls = buildList {
                add("https://cdn.cloudflare.steamstatic.com/steam/apps/$appId/library_600x900.jpg")
                if (tiny.isNotBlank()) add(tiny)
            }
            results.add(
                MetadataCandidate(
                    source = MetadataSource.STEAM,
                    title = name,
                    description = "",
                    coverUrls = urls,
                    steamAppId = appId
                )
            )
        }
        return results
    }

    private fun resolveSteamDetails(candidate: MetadataCandidate): ResolvedMetadata {
        val url = "https://store.steampowered.com/api/appdetails?appids=${candidate.steamAppId}&l=english"
        val fallbackUrls = candidate.coverUrls.distinct()

        return try {
            val body = httpGetText(url)
                ?: return ResolvedMetadata(candidate.title, "", fallbackUrls)
            val wrapper = JSONObject(body).optJSONObject(candidate.steamAppId.toString())
                ?: return ResolvedMetadata(candidate.title, "", fallbackUrls)
            if (!wrapper.optBoolean("success", false)) {
                return ResolvedMetadata(candidate.title, "", fallbackUrls)
            }
            val data = wrapper.optJSONObject("data")
                ?: return ResolvedMetadata(candidate.title, "", fallbackUrls)

            val rawDesc = data.optString("short_description", "")
            val cleanDesc = trimDescription(stripHtml(rawDesc))
            val headerImage = data.optString("header_image", "").trim()

            val orderedUrls = mutableListOf<String>()
            deriveSteamVerticalUrl(headerImage, candidate.steamAppId)?.let {
                orderedUrls.add(it)
            }
            orderedUrls.add("https://cdn.cloudflare.steamstatic.com/steam/apps/${candidate.steamAppId}/library_600x900.jpg")
            if (headerImage.isNotBlank()) orderedUrls.add(headerImage)
            orderedUrls.addAll(fallbackUrls)

            ResolvedMetadata(
                title = data.optString("name", candidate.title).ifBlank { candidate.title },
                description = cleanDesc,
                coverUrls = orderedUrls.distinct()
            )
        } catch (_: Exception) {
            ResolvedMetadata(candidate.title, "", fallbackUrls)
        }
    }

    private fun searchWikipedia(query: String): List<MetadataCandidate> {
        val primaryIds = fetchWikipediaSearchIds("$query video game")
        val pageIds = if (primaryIds.isNotEmpty()) primaryIds else fetchWikipediaSearchIds(query)
        if (pageIds.isEmpty()) return emptyList()

        val joinedIds = pageIds.joinToString("%7C")
        val detailUrl = "https://en.wikipedia.org/w/api.php" +
            "?action=query&prop=extracts|pageimages&exintro=1&explaintext=1" +
            "&exsentences=3&pilicense=any&pithumbsize=600&pageids=$joinedIds&format=json"

        val body = httpGetText(detailUrl) ?: return emptyList()
        val pagesObj = JSONObject(body)
            .optJSONObject("query")
            ?.optJSONObject("pages")
            ?: return emptyList()

        val results = mutableListOf<MetadataCandidate>()
        pageIds.forEach { id ->
            val page = pagesObj.optJSONObject(id.toString()) ?: return@forEach
            val title = page.optString("title", "").trim()
            if (title.isEmpty()) return@forEach

            val extract = trimDescription(page.optString("extract", ""))
            val thumb = page.optJSONObject("thumbnail")?.optString("source", "")?.trim().orEmpty()
            val urls = if (thumb.isNotBlank()) listOf(thumb) else emptyList()

            if (extract.isNotEmpty() || urls.isNotEmpty()) {
                results.add(
                    MetadataCandidate(
                        source = MetadataSource.WIKIPEDIA,
                        title = title,
                        description = extract,
                        coverUrls = urls
                    )
                )
            }
        }
        return results
    }

    private fun fetchWikipediaSearchIds(term: String): List<Int> {
        val url = "https://en.wikipedia.org/w/api.php" +
            "?action=query&list=search&srsearch=${encode(term)}&srlimit=5&format=json"
        val body = httpGetText(url) ?: return emptyList()
        val hits = JSONObject(body)
            .optJSONObject("query")
            ?.optJSONArray("search")
            ?: return emptyList()

        val ids = mutableListOf<Int>()
        for (i in 0 until hits.length()) {
            val id = hits.optJSONObject(i)?.optInt("pageid", 0) ?: 0
            if (id > 0) ids.add(id)
        }
        return ids
    }

    private fun deriveSteamVerticalUrl(headerImage: String, appId: Int): String? {
        if (headerImage.isBlank() || appId <= 0) return null
        return try {
            val parsed = URL(headerImage)
            if (parsed.protocol == "http" || parsed.protocol == "https") {
                "${parsed.protocol}://${parsed.host}/steam/apps/$appId/library_600x900.jpg"
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun httpGetText(urlString: String): String? {
        val bytes = httpGetBytes(urlString, MAX_JSON_BYTES) ?: return null
        return String(bytes, Charsets.UTF_8)
    }

    private fun httpGetBytes(urlString: String, maxBytes: Int): ByteArray? {
        var currentUrl = urlString
        for (hop in 0..MAX_REDIRECTS) {
            val parsed = try {
                URL(currentUrl)
            } catch (_: Exception) {
                return null
            }
            if (parsed.protocol != "http" && parsed.protocol != "https") return null

            val conn = try {
                (parsed.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                }
            } catch (_: Exception) {
                return null
            }

            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location") ?: return null
                    currentUrl = URL(parsed, location).toString()
                    continue
                }
                if (code !in 200..299) return null

                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                conn.inputStream.use { input ->
                    var total = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        total += read
                        if (total > maxBytes) return null
                        output.write(buffer, 0, read)
                    }
                }
                return output.toByteArray()
            } catch (_: Exception) {
                return null
            } finally {
                conn.disconnect()
            }
        }
        return null
    }

    private fun looksLikeImage(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        val jpeg = bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
        val png = bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        val gif = bytes[0] == 0x47.toByte() && bytes[1] == 0x49.toByte() &&
            bytes[2] == 0x46.toByte() && bytes[3] == 0x38.toByte()
        val webp = bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() &&
            bytes[2] == 0x46.toByte() && bytes[3] == 0x46.toByte() &&
            bytes[8] == 0x57.toByte() && bytes[9] == 0x45.toByte() &&
            bytes[10] == 0x42.toByte() && bytes[11] == 0x50.toByte()
        return jpeg || png || gif || webp
    }

    private fun stripHtml(raw: String): String {
        if (raw.isBlank()) return ""
        return Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString()
    }

    private fun trimDescription(raw: String): String {
        val singleSpaced = raw.replace(Regex("\\s+"), " ").trim()
        if (singleSpaced.length <= MAX_DESCRIPTION_CHARS) return singleSpaced
        val cut = singleSpaced.lastIndexOf(' ', MAX_DESCRIPTION_CHARS)
        val safeCut = if (cut > 120) cut else MAX_DESCRIPTION_CHARS
        return singleSpaced.substring(0, safeCut).trimEnd('.', ',', ';', ' ') + "..."
    }

    private fun encode(value: String): String {
        return URLEncoder.encode(value, "UTF-8")
    }
}
