package com.maxai.assistant

import org.jsoup.Jsoup
import java.net.URLEncoder

data class WebSearchResult(
    val title: String,
    val snippet: String,
    val url: String
)

object WebSearchClient {
    fun search(query: String, limit: Int = 5): List<WebSearchResult> {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        val document = Jsoup.connect("https://html.duckduckgo.com/html/?q=$encoded")
            .userAgent("Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36")
            .header("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.7")
            .timeout(15_000)
            .maxBodySize(2 * 1024 * 1024)
            .get()

        return document.select(".result").mapNotNull { item ->
            val link = item.selectFirst(".result__a") ?: return@mapNotNull null
            val href = link.attr("href")
            val title = link.text().trim()
            val snippet = item.selectFirst(".result__snippet")?.text()?.trim().orEmpty()
            if (title.isBlank() || href.isBlank()) return@mapNotNull null
            WebSearchResult(title, snippet, href)
        }.distinctBy { it.url }.take(limit)
    }
}
