package com.maxai.assistant

import android.net.Uri
import org.jsoup.Jsoup
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
import java.net.URLEncoder
import java.util.Locale

data class WebSearchResult(
    val title: String,
    val snippet: String,
    val url: String
)

object WebSearchClient {
    fun search(query: String, limit: Int = 5): List<WebSearchResult> {
        require(!RestrictedIntentPolicy.isRestricted(query)) {
            RestrictedIntentPolicy.denialMessage()
        }
        val encoded = URLEncoder.encode(query.take(240), Charsets.UTF_8.name())
        val document = Jsoup.connect("https://html.duckduckgo.com/html/?q=$encoded")
            .userAgent("Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36")
            .header("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.7")
            .timeout(12_000)
            .maxBodySize(2 * 1024 * 1024)
            .get()

        val candidates = document.select(".result").mapNotNull { item ->
            val link = item.selectFirst(".result__a") ?: return@mapNotNull null
            val href = link.attr("href").trim()
            val parsed = Uri.parse(href)
            val target = parsed.getQueryParameter("uddg") ?: href
            val resolved = when {
                target.startsWith("https://", ignoreCase = true) -> target
                else -> return@mapNotNull null
            }
            val title = link.text().trim()
            val snippet = item.selectFirst(".result__snippet")?.text()?.trim().orEmpty()
            if (title.isBlank() || !isPublicHttpsUrl(resolved)) return@mapNotNull null
            WebSearchResult(title, snippet, resolved)
        }.distinctBy { it.url }.take(limit)

        // Fetch only the first two public HTTPS pages; search remains useful if a page blocks scraping.
        return candidates.mapIndexed { index, result ->
            if (index >= 2) result
            else {
                val pageText = fetchPageText(result.url)
                if (pageText.isBlank()) result
                else result.copy(snippet = buildString {
                    if (result.snippet.isNotBlank()) append(result.snippet).append("\n\n")
                    append("Выдержка со страницы: ").append(pageText)
                })
            }
        }
    }

    private fun fetchPageText(rawUrl: String): String {
        var current = safePublicHttpsUrl(rawUrl) ?: return ""
        repeat(3) {
            try {
                val response = Jsoup.connect(current)
                    .userAgent("Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36")
                    .header("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.7")
                    .timeout(5_000)
                    .maxBodySize(1_200_000)
                    .followRedirects(false)
                    .ignoreHttpErrors(true)
                    .execute()

                val status = response.statusCode()
                if (status in 300..399) {
                    val location = response.header("Location") ?: return ""
                    val next = URI(current).resolve(location).toString()
                    current = safePublicHttpsUrl(next) ?: return ""
                    return@repeat
                }
                if (status !in 200..299 ||
                    !response.contentType().orEmpty().contains("text/html", ignoreCase = true)) return ""

                val finalUrl = response.url().toString()
                if (safePublicHttpsUrl(finalUrl) == null) return ""
                val doc = response.parse()
                doc.select("script,style,noscript,svg,iframe,canvas,form,nav,footer,header,aside").remove()
                val article = doc.selectFirst("article")
                    ?: doc.selectFirst("main")
                    ?: doc.body()
                return article?.text()?.replace(Regex("\\s+"), " ")?.trim()?.take(1_800).orEmpty()
            } catch (_: Exception) {
                return ""
            }
        }
        return ""
    }

    private fun isPublicHttpsUrl(raw: String): Boolean = safePublicHttpsUrl(raw) != null

    private fun safePublicHttpsUrl(raw: String): String? {
        return try {
            val uri = URI(raw)
            if (!uri.scheme.equals("https", ignoreCase = true) ||
                uri.host.isNullOrBlank() || uri.userInfo != null ||
                (uri.port != -1 && uri.port != 443)) return null

            val host = uri.host.lowercase(Locale.ROOT).removeSuffix(".")
            if (host == "localhost" || host.endsWith(".localhost") ||
                host.endsWith(".local") || host.endsWith(".internal")) return null

            val addresses = InetAddress.getAllByName(host)
            if (addresses.isEmpty() || addresses.any(::isNonPublicAddress)) return null
            uri.toASCIIString()
        } catch (_: Exception) {
            null
        }
    }

    private fun isNonPublicAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress ||
            address.isLinkLocalAddress || address.isSiteLocalAddress ||
            address.isMulticastAddress) return true
        if (address is Inet4Address) {
            val bytes = address.address.map { it.toInt() and 0xFF }
            val first = bytes[0]
            val second = bytes[1]
            return first == 0 || first >= 224 ||
                (first == 100 && second in 64..127) ||
                (first == 169 && second == 254) ||
                (first == 192 && second == 0) ||
                (first == 198 && second in 18..19)
        }
        return false
    }
}
