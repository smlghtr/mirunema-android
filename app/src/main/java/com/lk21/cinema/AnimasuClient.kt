package com.lk21.cinema

import android.util.Base64
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

object AnimasuClient {
    const val BASE_URL = "https://animasu.love"
    private const val CATALOG_TTL_MS = 5 * 60_000L
    private const val DETAIL_TTL_MS = 10 * 60_000L

    private data class CacheEntry(val expiresAt: Long, val value: Any)
    private val cache = ConcurrentHashMap<String, CacheEntry>()

    private val HREF_RE = Regex("""<a\b[^>]*href=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val TYPEZ_RE = Regex("""<div\b[^>]*class=["'][^"']*typez[^"']*["'][^>]*>(.*?)</div>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val EPX_RE = Regex("""<span\b[^>]*class=["'][^"']*epx[^"']*["'][^>]*>(.*?)</span>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val TT_RE = Regex("""<div\b[^>]*class=["'][^"']*tt["'][^>]*>(.*?)</div>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val IMG_RE = Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val H1_RE = Regex("""<h1[^>]*>(.*?)</h1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val DESC_RE = Regex("""<span\b[^>]*class=["'][^"']*\bdesc\b[^"']*["'][^>]*>(.*?)</span>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val SINOPSIS_RE = Regex("""<div\b[^>]*class=["'][^"']*sinopsis[^"']*["'][^>]*>(.*?)</div>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val SPE_SPAN_RE = Regex("""<div\b[^>]*class=["'][^"']*\bspe\b[^"']*["'][^>]*>(.*?)</div>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val SPAN_ITEM_RE = Regex("""<span>(.*?)</span>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val IME_RE = Regex("""<div\b[^>]*class=["'][^"']*(?:ime|thumb)[^"']*["'][^>]*>.*?<img\b([^>]*)>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val OG_IMAGE_RE = Regex("""<meta\b[^>]*property=["']og:image["'][^>]*content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val EP_LIST_RE = Regex("""<ul\b[^>]*id=["']daftarepisode["'][^>]*>(.*?)</ul>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val EP_LINK_RE = Regex("""<a\b[^>]*href=["']([^"']+)["'][^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val DIGITS_RE = Regex("""(\d+)""")
    private val MIRROR_SELECT_RE = Regex("""<select\b[^>]*class=["'][^"']*mirror[^"']*["'][^>]*>(.*?)</select>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val OPTION_RE = Regex("""<option\b[^>]*value=["']([^"']+)["'][^>]*>(.*?)</option>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val IFRAME_SRC_RE = Regex("""<iframe\b[^>]*\bsrc=["']([^"']+)["']""", RegexOption.IGNORE_CASE)

    fun isAnimasuUrl(url: String?): Boolean =
        url?.contains("animasu.", ignoreCase = true) == true

    @Suppress("UNCHECKED_CAST")
    private fun <T> getCached(key: String): T? {
        val e = cache[key] ?: return null
        if (System.currentTimeMillis() > e.expiresAt) {
            cache.remove(key)
            return null
        }
        return e.value as? T
    }

    private fun putCached(key: String, value: Any, ttlMs: Long) {
        if (cache.size > 256) {
            val now = System.currentTimeMillis()
            cache.entries.removeIf { it.value.expiresAt < now }
        }
        cache[key] = CacheEntry(System.currentTimeMillis() + ttlMs, value)
    }

    fun clearCache() {
        cache.clear()
    }

    fun fetchOngoing(): List<MovieItem> =
        fetchCatalog("ani:ongoing", "$BASE_URL/")

    fun fetchLatest(page: Int = 1): List<MovieItem> {
        val p = page.coerceAtLeast(1)
        val url = if (p == 1) "$BASE_URL/pencarian/?urutan=baru" else "$BASE_URL/pencarian/?halaman=$p&urutan=baru"
        return fetchCatalog("ani:new:$p", url)
    }

    fun fetchPopular(page: Int = 1): List<MovieItem> {
        val p = page.coerceAtLeast(1)
        val url = if (p == 1) "$BASE_URL/pencarian/?urutan=terpopuler" else "$BASE_URL/pencarian/?halaman=$p&urutan=terpopuler"
        return fetchCatalog("ani:pop:$p", url)
    }

    fun search(query: String, page: Int = 1): List<MovieItem> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val p = page.coerceAtLeast(1)
        val enc = URLEncoder.encode(q, "UTF-8")
        val url = if (p == 1) "$BASE_URL/?s=$enc" else "$BASE_URL/page/$p/?s=$enc"
        return fetchCatalog("ani:search:${q.lowercase()}:$p", url)
    }

    fun fetchDetail(url: String): MovieDetail? {
        val key = "ani:detail:$url"
        getCached<MovieDetail>(key)?.let { return it }

        val (html, finalUrl) = Lk21Client.httpGet(url, referer = "$BASE_URL/") ?: return null
        val rawTitle = H1_RE.find(html)?.groupValues?.get(1)?.let { Lk21Client.cleanText(it) } ?: "Untitled"
        val title = rawTitle.replace(Regex("""\s+Sub\s+Indo\s*$""", RegexOption.IGNORE_CASE), "").trim()

        val synopsis = (DESC_RE.find(html)?.groupValues?.get(1) ?: SINOPSIS_RE.find(html)?.groupValues?.get(1))
            ?.let { Lk21Client.cleanText(it) } ?: ""

        val speHtml = SPE_SPAN_RE.find(html)?.groupValues?.get(1) ?: ""
        val metaParts = SPAN_ITEM_RE.findAll(speHtml)
            .map { Lk21Client.cleanText(it.groupValues[1]) }
            .filter { it.isNotBlank() && !it.startsWith("Karakter:", ignoreCase = true) }
            .toList()
        val tags = metaParts.take(4).joinToString(" · ")
        val details = metaParts.drop(4).joinToString(" · ")

        val poster = OG_IMAGE_RE.find(html)?.groupValues?.get(1)?.let { Lk21Client.resolveUrl(finalUrl, it) }
            ?: IME_RE.find(html)?.groupValues?.get(1)?.let { attrs ->
                val src = Lk21Client.attr(attrs, "data-src") ?: Lk21Client.attr(attrs, "src")
                src?.takeIf { it.isNotBlank() }?.let { Lk21Client.resolveUrl(finalUrl, it) }
            }

        val epListHtml = EP_LIST_RE.find(html)?.groupValues?.get(1) ?: ""
        val seenEpUrls = HashSet<String>()
        val rawEps = mutableListOf<EpisodeItem>()
        for (m in EP_LINK_RE.findAll(epListHtml)) {
            val href = Lk21Client.resolveUrl(finalUrl, m.groupValues[1].trim())
            val label = Lk21Client.cleanText(m.groupValues[2])
            if (label.equals("Tonton", ignoreCase = true) || !seenEpUrls.add(href)) continue
            val epNo = DIGITS_RE.find(label)?.groupValues?.get(1)?.toIntOrNull() ?: (rawEps.size + 1)
            rawEps.add(EpisodeItem(season = "1", episodeNo = epNo, title = label.ifEmpty { "Episode $epNo" }, url = href))
        }
        val orderedEps = rawEps.reversed()
        val seasons = LinkedHashMap<String, List<EpisodeItem>>()
        if (orderedEps.isNotEmpty()) {
            seasons["1"] = orderedEps
        }

        val players = if (orderedEps.isNotEmpty()) {
            fetchEpisodePlayers(orderedEps.first().url)
        } else {
            extractPlayers(html, finalUrl)
        }

        val detail = MovieDetail(
            title = title,
            poster = poster,
            synopsis = synopsis,
            tags = tags,
            details = details,
            isSeries = orderedEps.isNotEmpty(),
            players = players,
            seasons = seasons
        )
        putCached(key, detail, DETAIL_TTL_MS)
        return detail
    }

    fun fetchEpisodePlayers(episodeUrl: String): List<PlayerServer> {
        val key = "ani:ep:$episodeUrl"
        getCached<List<PlayerServer>>(key)?.let { return it }
        val (html, finalUrl) = Lk21Client.httpGet(episodeUrl, referer = "$BASE_URL/") ?: return emptyList()
        val players = extractPlayers(html, finalUrl)
        putCached(key, players, DETAIL_TTL_MS)
        return players
    }

    private fun extractPlayers(html: String, pageUrl: String): List<PlayerServer> {
        val mirrorHtml = MIRROR_SELECT_RE.find(html)?.groupValues?.get(1) ?: ""
        val out = mutableListOf<PlayerServer>()
        val seen = HashSet<String>()

        for (m in OPTION_RE.findAll(mirrorHtml)) {
            val b64 = m.groupValues[1].trim()
            val label = Lk21Client.cleanText(m.groupValues[2]).ifEmpty { "Mirror" }
            if (b64.isEmpty()) continue
            val decoded = try {
                String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
            } catch (_: Exception) {
                ""
            }
            val src = IFRAME_SRC_RE.find(decoded)?.groupValues?.get(1)?.trim() ?: continue
            val absSrc = Lk21Client.resolveUrl(pageUrl, src)
            if (!seen.add(absSrc)) continue
            val host = hostKey(absSrc)
            out.add(PlayerServer(name = label, server = host, embedUrl = absSrc, referer = "$BASE_URL/"))
        }

        if (out.isEmpty()) {
            for (m in IFRAME_SRC_RE.findAll(html)) {
                val src = Lk21Client.resolveUrl(pageUrl, m.groupValues[1].trim())
                val low = src.lowercase()
                if (low.contains("youtube.com") || low.contains("facebook.com") || low.contains("cbox.ws")) continue
                if (seen.add(src)) {
                    out.add(PlayerServer(name = "Player", server = hostKey(src), embedUrl = src, referer = "$BASE_URL/"))
                }
            }
        }

        val hostOrder = mapOf("blogger" to 0, "abyss" to 1, "yourupload" to 2, "mega" to 4)
        return out.sortedWith(
            compareBy<PlayerServer> { hostOrder[it.server] ?: 3 }
                .thenByDescending { resScore(it.name) }
        )
    }

    private fun hostKey(url: String): String {
        val low = url.lowercase()
        return when {
            "blogger.com" in low -> "blogger"
            "abyss" in low || "hydrax" in low -> "abyss"
            "yourupload" in low -> "yourupload"
            "mega.nz" in low -> "mega"
            else -> "embed"
        }
    }

    private fun resScore(label: String): Int {
        return when {
            "1080" in label -> 1080
            "720" in label -> 720
            "480" in label -> 480
            "360" in label -> 360
            else -> 0
        }
    }

    private fun fetchCatalog(cacheKey: String, url: String): List<MovieItem> {
        getCached<List<MovieItem>>(cacheKey)?.let { return it }
        val (html, finalUrl) = Lk21Client.httpGet(url, referer = "$BASE_URL/") ?: return emptyList()
        val items = parseCards(html, finalUrl)
        putCached(cacheKey, items, CATALOG_TTL_MS)
        return items
    }

    private fun parseCards(html: String, baseUrl: String): List<MovieItem> {
        val chunks = html.split("""<div class="bs">""")
        if (chunks.size <= 1) return emptyList()
        val items = ArrayList<MovieItem>(chunks.size - 1)
        val seen = HashSet<String>()
        for (i in 1 until chunks.size) {
            val block = chunks[i].take(2600)
            val href = HREF_RE.find(block)?.groupValues?.get(1) ?: continue
            val link = Lk21Client.resolveUrl(baseUrl, href)
            if (!seen.add(link)) continue

            val title = TT_RE.find(block)?.groupValues?.get(1)?.let { Lk21Client.cleanText(it) } ?: continue
            val imgTag = IMG_RE.find(block)?.value
            val imgSrc = if (imgTag != null) {
                Lk21Client.attr(imgTag, "data-src") ?: Lk21Client.attr(imgTag, "src")
            } else null
            val thumb = imgSrc?.takeIf { it.isNotBlank() }?.let { Lk21Client.resolveUrl(baseUrl, it) }

            val typez = TYPEZ_RE.find(block)?.groupValues?.get(1)?.let { Lk21Client.cleanText(it) }
            val epText = EPX_RE.find(block)?.groupValues?.get(1)?.let { Lk21Client.cleanText(it) }
            val isMovie = typez.equals("Movie", ignoreCase = true)

            items.add(
                MovieItem(
                    title = title,
                    link = link,
                    thumbnail = thumb,
                    rating = null,
                    year = null,
                    quality = typez?.takeIf { it.isNotBlank() } ?: "ANIME",
                    duration = epText?.takeIf { it.isNotBlank() },
                    isSeries = !isMovie
                )
            )
        }
        return items
    }
}
