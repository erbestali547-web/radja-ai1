package com.example.data.ai

import android.util.Log
import com.example.data.model.SupportedLanguage
import com.example.data.model.WebSource
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val TAG = "FreeWebSearch"
private const val SEARCH_TIMEOUT_MS = 6_000
private const val MAX_SOURCES = 4

data class WebSearchSnippet(
    val title: String,
    val url: String,
    val snippet: String,
    val provider: String
)

data class FreeWebSearchOutcome(
    val snippets: List<WebSearchSnippet>,
    val sources: List<WebSource>,
    val errorNote: String? = null
)

interface FreeWebSearchGateway {
    suspend fun search(query: String, language: SupportedLanguage): FreeWebSearchOutcome
}

/**
 * Service de recherche Internet 100 % gratuit (sans facturation ni clé API),
 * basé sur les API publiques Wikipedia et DuckDuckGo Instant Answer.
 */
class FreeWebSearchService(
    private val httpFetcher: (String) -> String = ::fetchUrlText
) : FreeWebSearchGateway {

    override suspend fun search(
        query: String,
        language: SupportedLanguage
    ): FreeWebSearchOutcome = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim().take(220)
        if (cleanQuery.isBlank()) {
            return@withContext FreeWebSearchOutcome(emptyList(), emptyList())
        }

        val collected = LinkedHashMap<String, WebSearchSnippet>()
        val errors = mutableListOf<String>()

        // 1. DuckDuckGo Instant Answer API (gratuit, sans clé API)
        runCatching {
            val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
            val ddgUrl = "https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1"
            val body = httpFetcher(ddgUrl)
            parseDuckDuckGoResponse(body).forEach { snippet ->
                collected.putIfAbsent(snippet.url, snippet)
            }
        }.onFailure { err ->
            Log.w(TAG, "Recherche DuckDuckGo indisponible : ${err.message}")
            errors.add("DuckDuckGo: ${err.message}")
        }

        // 2. Wikipedia Search API dans la langue utilisateur (+ repli EN si peu de résultats)
        val wikiLang = when (language) {
            SupportedLanguage.FR, SupportedLanguage.LN -> "fr"
            SupportedLanguage.ES -> "es"
            SupportedLanguage.PT -> "pt"
            SupportedLanguage.SW -> "sw"
            SupportedLanguage.EN -> "en"
        }
        runCatching {
            val hits = searchWikipedia(cleanQuery, wikiLang)
            hits.forEach { snippet ->
                collected.putIfAbsent(snippet.url, snippet)
            }
            if (collected.size < 2 && wikiLang != "en") {
                searchWikipedia(cleanQuery, "en").forEach { snippet ->
                    collected.putIfAbsent(snippet.url, snippet)
                }
            }
        }.onFailure { err ->
            Log.w(TAG, "Recherche Wikipedia ($wikiLang) indisponible : ${err.message}")
            errors.add("Wikipedia: ${err.message}")
        }

        val finalSnippets = collected.values.take(MAX_SOURCES)
        val sources = finalSnippets.map { WebSource(title = it.title, url = it.url) }
        val errorNote = if (finalSnippets.isEmpty() && errors.size >= 2) {
            "Recherche Web gratuite temporairement inaccessible (vérifiez votre connexion Internet)."
        } else {
            null
        }
        FreeWebSearchOutcome(snippets = finalSnippets, sources = sources, errorNote = errorNote)
    }

    private fun searchWikipedia(query: String, langCode: String): List<WebSearchSnippet> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://$langCode.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encoded&srlimit=4&utf8=1&format=json"
        val json = httpFetcher(url)
        return parseWikipediaSearchResponse(json, langCode)
    }

    companion object {
        fun parseDuckDuckGoResponse(rawJson: String): List<WebSearchSnippet> {
            if (rawJson.isBlank()) return emptyList()
            val root = JSONObject(rawJson)
            val results = mutableListOf<WebSearchSnippet>()

            val abstractText = root.optString("AbstractText").trim()
            val abstractUrl = root.optString("AbstractURL").trim()
            val heading = root.optString("Heading").trim()
            if (abstractText.isNotBlank() && abstractUrl.startsWith("http")) {
                results.add(
                    WebSearchSnippet(
                        title = heading.ifBlank { "DuckDuckGo" },
                        url = abstractUrl,
                        snippet = abstractText.take(450),
                        provider = "DuckDuckGo"
                    )
                )
            }

            val related = root.optJSONArray("RelatedTopics")
            if (related != null) {
                for (i in 0 until related.length()) {
                    if (results.size >= 3) break
                    val item = related.optJSONObject(i) ?: continue
                    val firstUrl = item.optString("FirstURL").trim()
                    val text = item.optString("Text").trim()
                    if (firstUrl.startsWith("http") && text.isNotBlank()) {
                        val title = text.substringBefore(" - ").take(80).ifBlank { "DuckDuckGo" }
                        results.add(
                            WebSearchSnippet(
                                title = title,
                                url = firstUrl,
                                snippet = text.take(350),
                                provider = "DuckDuckGo"
                            )
                        )
                    }
                }
            }
            return results
        }

        fun parseWikipediaSearchResponse(rawJson: String, langCode: String): List<WebSearchSnippet> {
            if (rawJson.isBlank()) return emptyList()
            val root = JSONObject(rawJson)
            val queryObj = root.optJSONObject("query") ?: return emptyList()
            val searchArr = queryObj.optJSONArray("search") ?: return emptyList()
            val results = mutableListOf<WebSearchSnippet>()
            for (i in 0 until searchArr.length()) {
                val obj = searchArr.optJSONObject(i) ?: continue
                val title = obj.optString("title").trim()
                if (title.isBlank()) continue
                val rawSnippet = obj.optString("snippet")
                val cleanSnippet = stripHtml(rawSnippet).take(400)
                val encodedTitle = URLEncoder.encode(title.replace(" ", "_"), "UTF-8")
                    .replace("+", "%20")
                val articleUrl = "https://$langCode.wikipedia.org/wiki/$encodedTitle"
                results.add(
                    WebSearchSnippet(
                        title = "$title (Wikipedia)",
                        url = articleUrl,
                        snippet = cleanSnippet.ifBlank { title },
                        provider = "Wikipedia"
                    )
                )
            }
            return results
        }

        private fun stripHtml(html: String): String {
            return html
                .replace(Regex("<[^>]+>"), " ")
                .replace("&quot;", "\"")
                .replace("&#039;", "'")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        private fun fetchUrlText(urlString: String): String {
            val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = SEARCH_TIMEOUT_MS
                readTimeout = SEARCH_TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("User-Agent", "RadjaAI-Android/1.0 (FreeWebSearch)")
                setRequestProperty("Accept", "application/json")
            }
            return try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("HTTP $code")
                }
                BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                    reader.readText()
                }
            } finally {
                conn.disconnect()
            }
        }
    }
}
