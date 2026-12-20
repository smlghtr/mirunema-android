package com.lk21.cinema

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

object Lk21Client {
    const val BASE_URL = "https://tv13.lk21official.cc"
    const val SERIES_BASE_URL = "https://tv1.nontondrama.vip"
    private const val DEFAULT_SEARCH_URL = "https://gudangvape.com/"
    private const val DEFAULT_THUMB_URL = "https://poster.assetsy.de/wp-content/uploads/"
    private const val CATALOG_TTL_MS = 5 * 60_000L
    private const val DETAIL_TTL_MS = 10 * 60_000L
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private data class CacheEntry(val expiresAt: Long, val value: Any)

    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val attrRegexCache = ConcurrentHashMap<String, Regex>()
    val executor = ThreadPoolExecutor(6, 6, 30L, TimeUnit.SECONDS, LinkedBlockingQueue()).apply {
        allowCoreThreadTimeOut(true)
    }

    @Volatile
    private var searchConfig: Pair<String, String>? = null

    private val ARTICLE_RE = Regex(
        """<article\b[^>]*itemtype=["']https?://schema\.org/Movie["'][^>]*>(.*?)</article>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val HREF_RE = Regex("""<a\b[^>]*href=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val TITLE_H3_RE = Regex("""<h3\b[^>]*class=["'][^"']*poster-title[^"']*["'][^>]*>(.*?)</h3>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val IMG_RE = Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val RATING_RE = Regex("""<span\b[^>]*class=["'][^"']*rating[^"']*["'][^>]*>(.*?)</span>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val YEAR_RE = Regex("""<span\b[^>]*class=["'][^"']*year[^"']*["'][^>]*>(.*?)</span>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val LABEL_RE = Regex("""<span\b[^>]*class=["'][^"']*label[^"']*["'][^>]*>(.*?)</span>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val DURATION_RE = Regex("""<span\b[^>]*class=["'][^"']*duration[^"']*["'][^>]*>(.*?)</span>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val EPISODE_SPAN_RE = Regex("""<span\b[^>]*class=["'][^"']*episode[^"']*["']""", RegexOption.IGNORE_CASE)
    private val GENRE_LINK_RE = Regex("""<a\b[^>]*href=["']([^"']*(?:/genre/|/category/)[^"']*)["'][^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val COUNTRY_LINK_RE = Regex("""<a\b[^>]*href=["']([^"']*/country/[^"']*)["'][^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val YEAR_LINK_RE = Regex("""<a\b[^>]*href=["']([^"']*/year/[^"']*)["'][^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val SEARCH_ATTR_RE = Regex("""data-search_url=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val THUMB_ATTR_RE = Regex("""data-thumbnail_url=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val TITLE_TAG_RE = Regex("""<title>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val H1_RE = Regex("""<h1[^>]*>(.*?)</h1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val SYNOPSIS_RE = Regex("""<div\b[^>]*class=["'][^"']*(?:synopsis|movie-synopsis)[^"']*["'][^>]*>(.*?)</div>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val INFOTAG_RE = Regex("""<div\b[^>]*class=["'][^"']*info-tag[^"']*["'][^>]*>(.*?)</div>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val DETAIL_DIV_RE = Regex("""<div\b[^>]*class=["'][^"']*\bdetail\b[^"']*["'][^>]*>(.*?)</div>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val OG_IMAGE_RE = Regex("""<meta\b[^>]*property=["']og:image["'][^>]*content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val SEASON_DATA_RE = Regex("""<script\b[^>]*id=["']season-data["'][^>]*>(.*?)</script>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val PLAYER_LIST_RE = Regex("""<ul\b[^>]*id=["']player-list["'][^>]*>(.*?)</ul>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val PLAYER_LINK_RE = Regex("""<a\b([^>]*)>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val MAIN_PLAYER_RE = Regex("""<iframe\b[^>]*id=["']main-player["'][^>]*>""", RegexOption.IGNORE_CASE)
    private val REDIRECT_OPEN_RE = Regex("""<a\b[^>]*id=["']openNow["'][^>]*href=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val REDIRECT_DRAMAMU_RE = Regex("""href=["'](https?://[^"']*(?:nontondrama|lk21\.de)[^"']+)["']""", RegexOption.IGNORE_CASE)
    private val VIDEONODE_RE = Regex("""https?://(?:[^/]+\.)?videonode\.de/iframe3/([^/]+)/([^/?#]+)""", RegexOption.IGNORE_CASE)
    private val TAG_STRIP_RE = Regex("""<[^>]+>""")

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
        AnimasuClient.clearCache()
        DohNetwork.clearCache()
    }

    fun fetchFeatured(): List<MovieItem> = fetchCatalog("rec", BASE_URL)

    fun fetchLatest(page: Int): List<MovieItem> {
        val p = page.coerceAtLeast(1)
        val url = if (p == 1) "$BASE_URL/latest" else "$BASE_URL/latest/page/$p"
        return fetchCatalog("new:$p", url)
    }

    fun fetchPopular(page: Int): List<MovieItem> {
        val p = page.coerceAtLeast(1)
        val url = if (p == 1) "$BASE_URL/populer" else "$BASE_URL/populer/page/$p"
        return fetchCatalog("pop:$p", url)
    }

    fun fetchSeriesLatest(page: Int): List<MovieItem> {
        val p = page.coerceAtLeast(1)
        val url = if (p == 1) "$SERIES_BASE_URL/latest" else "$SERIES_BASE_URL/latest/page/$p"
        return fetchCatalog("ser_new:$p", url)
    }

    fun fetchSeriesPopular(page: Int): List<MovieItem> {
        val p = page.coerceAtLeast(1)
        val url = if (p == 1) "$SERIES_BASE_URL/populer" else "$SERIES_BASE_URL/populer/page/$p"
        return fetchCatalog("ser_pop:$p", url)
    }

    fun fetchGenres(): List<GenreItem> = fetchFilterLinks("genres", GENRE_LINK_RE, excludeDigits = true)

    fun fetchCountries(): List<GenreItem> = fetchFilterLinks("countries", COUNTRY_LINK_RE, excludeDigits = true)

    fun fetchYears(): List<GenreItem> = fetchFilterLinks("years", YEAR_LINK_RE, excludeDigits = false)

    private fun fetchFilterLinks(cacheKey: String, regex: Regex, excludeDigits: Boolean): List<GenreItem> {
        getCached<List<GenreItem>>(cacheKey)?.let { return it }
        val (html, _) = httpGet(BASE_URL) ?: return emptyList()
        val list = mutableListOf<GenreItem>()
        val seen = HashSet<String>()
        for (m in regex.findAll(html)) {
            val href = m.groupValues[1].trim()
            val name = cleanText(m.groupValues[2])
            if (name.isNotEmpty() && (!excludeDigits || name.toIntOrNull() == null) && seen.add(href)) {
                list.add(GenreItem(name, href))
            }
        }
        putCached(cacheKey, list, CATALOG_TTL_MS)
        return list
    }

    fun fetchByPath(pathUrl: String, page: Int): List<MovieItem> {
        val p = page.coerceAtLeast(1)
        val base = resolveUrl(BASE_URL, pathUrl)
        val url = if (p == 1) base else "${base.trimEnd('/')}/page/$p"
        return fetchCatalog("path:$pathUrl:$p", url)
    }

    fun fetchGenreMovies(genreUrl: String, page: Int): List<MovieItem> = fetchByPath(genreUrl, page)

    fun search(query: String, page: Int = 1): List<MovieItem> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val p = page.coerceAtLeast(1)
        val key = "search:${q.lowercase()}:$p"
        getCached<List<MovieItem>>(key)?.let { return it }

        val (searchUrl, thumbUrl) = getSearchConfig()
        val endpoint = "${searchUrl}search.php?s=${URLEncoder.encode(q, "UTF-8")}&page=$p"
        val (body, _) = httpGet(endpoint, referer = "$BASE_URL/", origin = BASE_URL) ?: return emptyList()

        val root = JSONObject(body)
        if (root.has("error") && root.opt("error") != null && root.optString("error").isNotBlank()) {
            return emptyList()
        }
        val arr = root.optJSONArray("data") ?: root.optJSONArray("items") ?: return emptyList()
        val items = ArrayList<MovieItem>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
            val slug = obj.optString("slug").trim()
            if (title.isEmpty() || slug.isEmpty()) continue
            val poster = obj.optString("poster").trim()
            val season = obj.optInt("season", 0)
            val type = obj.optString("type").trim().lowercase()
            val runtime = obj.optString("runtime").trim()
            val rating = obj.optString("rating").trim().takeIf { it.isNotEmpty() && it != "0" }
            val year = obj.optString("year").trim().takeIf { it.isNotEmpty() && it != "0" }
            val quality = obj.optString("quality").trim().takeIf { it.isNotEmpty() }
            val isSeries = type == "series" || season > 0
            val duration = if (season > 0) "S.$season" else runtime.takeIf { it.isNotEmpty() }
            items.add(
                MovieItem(
                    title = title,
                    link = resolveUrl(BASE_URL, "/" + slug.trimStart('/')),
                    thumbnail = if (poster.isNotEmpty()) resolveUrl(thumbUrl, poster) else null,
                    rating = rating,
                    year = year,
                    quality = quality,
                    duration = duration,
                    isSeries = isSeries
                )
            )
        }
        putCached(key, items, CATALOG_TTL_MS)
        return items
    }

    fun searchAll(query: String, page: Int = 1): List<MovieItem> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        var lkItems = emptyList<MovieItem>()
        var aniItems = emptyList<MovieItem>()
        val latch = CountDownLatch(2)
        executor.execute {
            try { lkItems = search(q, page) } finally { latch.countDown() }
        }
        executor.execute {
            try { aniItems = AnimasuClient.search(q, page) } finally { latch.countDown() }
        }
        latch.await(12, TimeUnit.SECONDS)
        if (aniItems.isEmpty()) return lkItems
        if (lkItems.isEmpty()) return aniItems

        val merged = ArrayList<MovieItem>(lkItems.size + aniItems.size)
        val seen = HashSet<String>()
        val maxLen = maxOf(lkItems.size, aniItems.size)
        for (i in 0 until maxLen) {
            lkItems.getOrNull(i)?.let { if (seen.add(it.link)) merged.add(it) }
            aniItems.getOrNull(i)?.let { if (seen.add(it.link)) merged.add(it) }
        }
        return merged
    }

    fun fetchDetail(rawUrl: String): MovieDetail? {
        if (AnimasuClient.isAnimasuUrl(rawUrl)) {
            return AnimasuClient.fetchDetail(rawUrl)
        }
        val key = "detail:$rawUrl"
        getCached<MovieDetail>(key)?.let { return it }

        var (html, finalUrl) = httpGet(rawUrl) ?: return null
        val pageTitle = TITLE_TAG_RE.find(html)?.groupValues?.get(1)?.let(::cleanText) ?: ""
        if (pageTitle.contains("mengalihkan ke nontondrama", ignoreCase = true) || html.contains("id=\"openNow\"")) {
            val nextHref = REDIRECT_OPEN_RE.find(html)?.groupValues?.get(1)
                ?: REDIRECT_DRAMAMU_RE.find(html)?.groupValues?.get(1)
            if (!nextHref.isNullOrBlank()) {
                val nextUrl = resolveUrl(finalUrl, nextHref)
                val nextResp = httpGet(nextUrl, referer = finalUrl)
                if (nextResp != null) {
                    html = nextResp.first
                    finalUrl = nextResp.second
                }
            }
        }

        val title = H1_RE.find(html)?.groupValues?.get(1)?.let(::cleanText)
            ?: TITLE_TAG_RE.find(html)?.groupValues?.get(1)?.let(::cleanText)
            ?: "Untitled"
        val synopsis = SYNOPSIS_RE.find(html)?.groupValues?.get(1)?.let(::cleanText) ?: ""
        val tags = INFOTAG_RE.find(html)?.groupValues?.get(1)?.let { cleanText(it, " · ") } ?: ""
        val details = DETAIL_DIV_RE.find(html)?.groupValues?.get(1)?.let(::cleanText) ?: ""
        val poster = OG_IMAGE_RE.find(html)?.groupValues?.get(1)?.let { resolveUrl(finalUrl, it) }

        val seasons = LinkedHashMap<String, List<EpisodeItem>>()
        var isSeries = false
        val seasonJson = SEASON_DATA_RE.find(html)?.groupValues?.get(1)?.trim()
        if (!seasonJson.isNullOrEmpty()) {
            try {
                val obj = JSONObject(seasonJson)
                isSeries = true
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val sKey = keys.next()
                    val eps = obj.optJSONArray(sKey) ?: continue
                    val list = ArrayList<EpisodeItem>(eps.length())
                    for (i in 0 until eps.length()) {
                        val ep = eps.optJSONObject(i) ?: continue
                        val slug = ep.optString("slug").trim()
                        if (slug.isEmpty()) continue
                        val epNo = ep.optInt("episode_no", i + 1)
                        val epTitle = ep.optString("title").trim().ifEmpty { "Episode $epNo" }
                        list.add(EpisodeItem(sKey, epNo, epTitle, resolveUrl(finalUrl, "/${slug.trimStart('/')}")))
                    }
                    if (list.isNotEmpty()) seasons[sKey] = list
                }
            } catch (_: Exception) {}
        }

        val players = if (isSeries && seasons.isNotEmpty()) {
            val firstEp = seasons.values.firstOrNull()?.firstOrNull()
            if (firstEp != null) fetchEpisodePlayers(firstEp.url) else emptyList()
        } else {
            extractPlayers(html, finalUrl)
        }

        val detail = MovieDetail(
            title = title,
            poster = poster,
            synopsis = synopsis,
            tags = tags,
            details = details,
            isSeries = isSeries,
            players = players,
            seasons = seasons
        )
        putCached(key, detail, DETAIL_TTL_MS)
        return detail
    }

    fun fetchEpisodePlayers(episodeUrl: String): List<PlayerServer> {
        if (AnimasuClient.isAnimasuUrl(episodeUrl)) {
            return AnimasuClient.fetchEpisodePlayers(episodeUrl)
        }
        val key = "ep:$episodeUrl"
        getCached<List<PlayerServer>>(key)?.let { return it }
        val (html, finalUrl) = httpGet(episodeUrl, referer = BASE_URL) ?: return emptyList()
        val players = extractPlayers(html, finalUrl)
        putCached(key, players, DETAIL_TTL_MS)
        return players
    }

    private fun extractPlayers(html: String, pageUrl: String): List<PlayerServer> {
        val raw = mutableListOf<Triple<String, String, String>>()
        val seen = HashSet<String>()
        val listHtml = PLAYER_LIST_RE.find(html)?.groupValues?.get(1) ?: ""
        for (m in PLAYER_LINK_RE.findAll(listHtml)) {
            val attrs = m.groupValues[1]
            val u = attr(attrs, "data-url") ?: attr(attrs, "href") ?: continue
            if (u.startsWith("#") || !seen.add(u)) continue
            val name = cleanText(m.groupValues[2]).ifEmpty { attr(attrs, "data-server") ?: "PLAYER" }.uppercase()
            val srv = (attr(attrs, "data-server") ?: name).lowercase()
            raw.add(Triple(name, srv, resolveUrl(pageUrl, u)))
        }
        if (raw.isEmpty()) {
            val iframeAttrs = MAIN_PLAYER_RE.find(html)?.value ?: ""
            val src = attr(iframeAttrs, "src") ?: attr(iframeAttrs, "data-src")
            if (!src.isNullOrBlank()) {
                raw.add(Triple("PLAYER", "player", resolveUrl(pageUrl, src)))
            }
        }
        if (raw.isEmpty()) return emptyList()

        val results = arrayOfNulls<PlayerServer>(raw.size)
        val latch = CountDownLatch(raw.size)
        raw.forEachIndexed { idx, (name, srv, url) ->
            executor.execute {
                try {
                    results[idx] = resolveVideonode(name, srv, url)
                } finally {
                    latch.countDown()
                }
            }
        }
        latch.await(12, TimeUnit.SECONDS)
        val priority = mapOf("cast" to 0, "p2p" to 1, "hydrax" to 2)
        return results.filterNotNull().sortedBy { priority[it.server] ?: 5 }
    }

    private fun resolveVideonode(name: String, server: String, iframeUrl: String): PlayerServer {
        val key = "vn:$iframeUrl"
        getCached<PlayerServer>(key)?.let { return it }

        val m = VIDEONODE_RE.find(iframeUrl)
        if (m == null) {
            val direct = PlayerServer(name, server, iframeUrl, BASE_URL)
            putCached(key, direct, DETAIL_TTL_MS)
            return direct
        }
        val host = m.groupValues[1].lowercase()
        val id = m.groupValues[2]
        var embedUrl = iframeUrl
        try {
            val postBody = "host=${URLEncoder.encode(host, "UTF-8")}&id=${URLEncoder.encode(id, "UTF-8")}"
            val resp = httpPost(
                "https://videonode.de/api.php",
                postBody,
                referer = iframeUrl,
                origin = "https://videonode.de"
            )
            if (resp != null) {
                val json = JSONObject(resp)
                val u = json.optString("embedUrl").trim()
                if (u.isNotEmpty()) embedUrl = u
            }
        } catch (_: Exception) {}

        val resolved = PlayerServer(name, host, embedUrl, "https://videonode.de/")
        putCached(key, resolved, DETAIL_TTL_MS)
        return resolved
    }

    private fun fetchCatalog(cacheKey: String, url: String): List<MovieItem> {
        getCached<List<MovieItem>>(cacheKey)?.let { return it }
        val (html, finalUrl) = httpGet(url) ?: return emptyList()
        val items = parseMovieArticles(html, finalUrl)
        putCached(cacheKey, items, CATALOG_TTL_MS)
        return items
    }

    private fun parseMovieArticles(html: String, baseUrl: String): List<MovieItem> {
        val items = mutableListOf<MovieItem>()
        val seen = HashSet<String>()
        for (m in ARTICLE_RE.findAll(html)) {
            val block = m.groupValues[1]
            val title = TITLE_H3_RE.find(block)?.groupValues?.get(1)?.let(::cleanText) ?: continue
            val href = HREF_RE.find(block)?.groupValues?.get(1) ?: continue
            val link = resolveUrl(baseUrl, href)
            if (!seen.add(link)) continue

            val imgTag = IMG_RE.find(block)?.value
            val imgSrc = if (imgTag != null) {
                attr(imgTag, "src") ?: attr(imgTag, "data-src") ?: attr(imgTag, "data-original")
            } else null
            val thumb = imgSrc?.takeIf { it.isNotBlank() }?.let { resolveUrl(baseUrl, it) }

            val rating = RATING_RE.find(block)?.groupValues?.get(1)?.let(::cleanText)?.takeIf { it.isNotEmpty() }
            val year = YEAR_RE.find(block)?.groupValues?.get(1)?.let(::cleanText)?.takeIf { it.isNotEmpty() }
            val quality = LABEL_RE.find(block)?.groupValues?.get(1)?.let(::cleanText)?.takeIf { it.isNotEmpty() }
            val duration = DURATION_RE.find(block)?.groupValues?.get(1)?.let(::cleanText)?.takeIf { it.isNotEmpty() }
            val isSeries = baseUrl.contains("nontondrama", ignoreCase = true) ||
                EPISODE_SPAN_RE.containsMatchIn(block) ||
                (duration?.uppercase()?.startsWith("S.") == true)

            items.add(
                MovieItem(
                    title = title,
                    link = link,
                    thumbnail = thumb,
                    rating = rating,
                    year = year,
                    quality = quality,
                    duration = duration,
                    isSeries = isSeries
                )
            )
        }
        return items
    }

    private fun getSearchConfig(): Pair<String, String> {
        searchConfig?.let { return it }
        var sUrl = DEFAULT_SEARCH_URL
        var tUrl = DEFAULT_THUMB_URL
        val (html, _) = httpGet(BASE_URL) ?: return (sUrl to tUrl).also { searchConfig = it }
        SEARCH_ATTR_RE.find(html)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }?.let { sUrl = it }
        THUMB_ATTR_RE.find(html)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }?.let { tUrl = it }
        val cfg = (sUrl.trimEnd('/') + "/") to (tUrl.trimEnd('/') + "/")
        searchConfig = cfg
        return cfg
    }

    internal fun httpGet(rawUrl: String, referer: String? = null, origin: String? = null): Pair<String, String>? {
        for (attempt in 0..2) {
            var current = rawUrl
            var retryable = false
            for (hop in 0 until 5) {
                var conn: HttpURLConnection? = null
                try {
                    conn = DohNetwork.openConnection(current).apply {
                        instanceFollowRedirects = false
                        connectTimeout = 10_000
                        readTimeout = 15_000
                        setRequestProperty("User-Agent", UA)
                        setRequestProperty("Accept", "text/html,application/json;q=0.9,*/*;q=0.8")
                        setRequestProperty("Accept-Encoding", "gzip")
                        if (!referer.isNullOrBlank()) setRequestProperty("Referer", referer)
                        if (!origin.isNullOrBlank()) setRequestProperty("Origin", origin)
                    }
                    val code = conn.responseCode
                    if (code in 300..399) {
                        val loc = conn.getHeaderField("Location") ?: return null
                        current = resolveUrl(current, loc)
                        conn.disconnect()
                        continue
                    }
                    if (code == 502 || code == 503 || code == 504) {
                        retryable = true
                        break
                    }
                    if (code !in 200..299) return null
                    val rawStream = conn.inputStream
                    val stream = if ("gzip".equals(conn.contentEncoding, ignoreCase = true)) {
                        GZIPInputStream(rawStream)
                    } else {
                        rawStream
                    }
                    val text = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
                    return text to current
                } catch (_: Exception) {
                    retryable = true
                    try { DohNetwork.invalidate(URL(current).host) } catch (_: Throwable) {}
                    break
                } finally {
                    conn?.disconnect()
                }
            }
            if (!retryable || attempt == 2) return null
            try { Thread.sleep(if (attempt == 0) 250L else 600L) } catch (_: InterruptedException) { return null }
        }
        return null
    }

    private fun httpPost(rawUrl: String, formBody: String, referer: String? = null, origin: String? = null): String? {
        for (attempt in 0..1) {
            var conn: HttpURLConnection? = null
            try {
                conn = DohNetwork.openConnection(rawUrl).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    setRequestProperty("User-Agent", UA)
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    if (!referer.isNullOrBlank()) setRequestProperty("Referer", referer)
                    if (!origin.isNullOrBlank()) setRequestProperty("Origin", origin)
                }
                conn.outputStream.use { it.write(formBody.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                if (code == 502 || code == 503 || code == 504) {
                    if (attempt == 0) {
                        try { Thread.sleep(300L) } catch (_: InterruptedException) { return null }
                        continue
                    }
                    return null
                }
                if (code !in 200..299) return null
                return BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            } catch (_: Exception) {
                try { DohNetwork.invalidate(URL(rawUrl).host) } catch (_: Throwable) {}
                if (attempt == 0) {
                    try { Thread.sleep(300L) } catch (_: InterruptedException) { return null }
                    continue
                }
                return null
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    internal fun attr(tag: String, name: String): String? {
        val r = attrRegexCache.getOrPut(name.lowercase()) {
            Regex("""\b${Regex.escape(name)}=["']([^"']*)["']""", RegexOption.IGNORE_CASE)
        }
        return r.find(tag)?.groupValues?.get(1)?.let(::decodeEntities)
    }

    internal fun cleanText(raw: String, sep: String = " "): String {
        val noTags = TAG_STRIP_RE.replace(raw, sep)
        return decodeEntities(noTags).replace(Regex("""\s+"""), " ").trim()
    }

    private fun decodeEntities(s: String): String {
        return s
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#039;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace("&#8217;", "'")
            .replace("&#8211;", "-")
    }

    internal fun resolveUrl(base: String, rel: String): String {
        return try {
            URI(base).resolve(rel).toString()
        } catch (_: Exception) {
            rel
        }
    }
}
