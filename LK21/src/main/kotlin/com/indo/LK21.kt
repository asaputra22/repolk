package com.indo

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.nicehttp.JsonAsString
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

class LK21 : MainAPI() {
    override var mainUrl = "https://tv1.nontondrama.vip"
    override var name = "LK21"
    override val hasMainPage = true
    override var lang = "id"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.TvSeries, TvType.Movie)

    private val movieUrl = "https://tv14.lk21official.cc"
    private val seriesUrl = "https://tv1.nontondrama.vip"

    private val userAgent =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36"

    private val defaultHeaders = mapOf(
        "User-Agent" to userAgent,
        "Referer" to "$seriesUrl/"
    )

    override val mainPage = mainPageOf(
        "$movieUrl/top-movie-today" to "Film Unggulan",
        "$movieUrl/latest" to "Film Terbaru",
        "$seriesUrl/top-series-today" to "Series Unggulan",
        "$seriesUrl/latest-series" to "Series Update",
        "$movieUrl/populer" to "Top Bulan Ini",
        //"$movieUrl/rekomendasi-film-pintar" to "Rekomendasi Untukmu",
        "$movieUrl/nonton-bareng-keluarga" to "Nonton Bareng Keluarga",
        "$movieUrl/genre/action" to "Action Terbaru",
        "$movieUrl/maraton-drakor" to "Maraton Drakor",
        "$movieUrl/genre/horror" to "Horror Terbaru",
        "$movieUrl/genre/romance" to "Romance Terbaru",
        "$movieUrl/genre/comedy" to "Comedy Terbaru",
        "$movieUrl/country/south-korea" to "Korea Terbaru",
        "$movieUrl/country/thailand" to "Thailand Terbaru",
        "$movieUrl/country/india" to "India Terbaru",
        //"$movieUrl/release" to "Daftar Lengkap Film Terbaru"
    )

    private fun formatTitleWithYear(title: String, year: Int?): String {
        val clean = title.replace(Regex("""\s*\(\d{4}\)\s*$"""), "").trim()
        return if (year != null && year > 0) "$clean ($year)" else clean
    }

    private fun fixImageUrl(raw: String?, baseUrl: String): String? {
        val trimmed = raw?.substringBefore(" ")?.trim() ?: return null
        if (trimmed.isBlank() || trimmed.startsWith("data:")) return null
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> "${baseUrl.trimEnd('/')}$trimmed"
            else -> "${baseUrl.trimEnd('/')}/$trimmed"
        }
    }

    private fun parseQuality(raw: String?): SearchQuality? {
        val cleaned = raw?.trim()?.uppercase()?.replace(Regex("""[^A-Z0-9-]"""), "") ?: return null
        if (cleaned.isBlank()) return null
        return when (cleaned) {
            "HD", "FHD", "1080P", "720P", "WEBDL", "WEB-DL", "HDRIP" -> SearchQuality.HD
            "SD", "SDR", "480P", "360P" -> SearchQuality.SDR
            "BLURAY", "BLUERAY", "BDRIP", "BRRIP" -> SearchQuality.BlueRay
            "WEBRIP" -> SearchQuality.WebRip
            "CAM" -> SearchQuality.Cam
            "CAMRIP" -> SearchQuality.CamRip
            "HDCAM" -> SearchQuality.HdCam
            "TS", "TELESYNC" -> SearchQuality.Telesync
            "HDTS" -> SearchQuality.HDTS
            "TC", "TELECINE" -> SearchQuality.Telecine
            "HDTC" -> SearchQuality.HDTC
            "DVD", "DVDRIP" -> SearchQuality.DVD
            "4K" -> SearchQuality.FourK
            "UHD" -> SearchQuality.UHD
            "HQ" -> SearchQuality.HQ
            "HDR" -> SearchQuality.HDR
            else -> getQualityFromString(cleaned)
        }
    }

    private fun parseDurationToMinutes(raw: String?, allowPlainNumber: Boolean = false): Int? {
        val text = raw?.trim() ?: return null
        if (text.isBlank()) return null

        // Format HH:MM atau HH:MM:SS (mis. "02:05" = 2 jam 5 menit = 125 menit)
        Regex("""^(\d{1,2}):(\d{2})(?::\d{2})?$""").find(text)?.let { m ->
            val hours = m.groupValues[1].toIntOrNull() ?: 0
            val mins = m.groupValues[2].toIntOrNull() ?: 0
            val total = hours * 60 + mins
            if (total > 0) return total
        }

        // Format ISO-8601 (mis. "PT1H45M", "PT105M", atau typo LK21 "PT2M38S")
        if (text.startsWith("PT", ignoreCase = true)) {
            val h = Regex("""(\d+)H""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val m = Regex("""(\d+)M""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val s = Regex("""(\d+)S""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val total = if (h == 0 && m in 1..5 && s > 0) {
                m * 60 + s
            } else {
                h * 60 + m
            }
            if (total > 0) return total
        }

        // Format teks (mis. "1h 45m", "2 jam 10 menit", "105 min", "95 menit")
        val hours = Regex("""(\d+)\s*(?:h|hr|hrs|hour|hours|j|jam)\b""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val mins = Regex("""(\d+)\s*(?:m|min|mins|minute|minutes|menit)\b""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        if (hours > 0 || mins > 0) {
            return hours * 60 + mins
        }

        if (allowPlainNumber) {
            val plain = Regex("""(\d{1,3})""").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (plain != null && plain in 1..600) return plain
        }

        return null
    }

    private fun extractMovieDuration(doc: Document, historyJson: JSONObject?): Int? {
        historyJson?.let { json ->
            json.optInt("duration").takeIf { it > 0 }?.let { return it }
            parseDurationToMinutes(json.optString("duration"), allowPlainNumber = true)?.let { return it }
        }

        doc.selectFirst("div.detail p:matchesOwn((?i)Durasi|Duration|Runtime)")?.let { p ->
            val value = p.text().substringAfter(":", p.text()).trim()
            parseDurationToMinutes(value, allowPlainNumber = true)?.let { return it }
        }

        doc.select(".info-tag span, .meta-info span, .movie-info span").forEach { span ->
            val txt = span.text().trim()
            if (txt.isNotBlank() && !txt.matches(Regex("""^\d{4}$"""))) {
                parseDurationToMinutes(txt, allowPlainNumber = false)?.let { return it }
            }
        }

        doc.selectFirst("[itemprop=duration]")?.let { el ->
            parseDurationToMinutes(el.text(), allowPlainNumber = true)?.let { return it }
            parseDurationToMinutes(el.attr("content"), allowPlainNumber = false)?.let { return it }
        }

        doc.select("script[type='application/ld+json']").forEach { script ->
            try {
                val raw = script.data().trim()
                if (raw.startsWith("{")) {
                    val obj = JSONObject(raw)
                    parseDurationToMinutes(obj.optString("duration"), allowPlainNumber = false)?.let { return it }
                    val graph = obj.optJSONArray("@graph")
                    if (graph != null) {
                        for (i in 0 until graph.length()) {
                            val node = graph.optJSONObject(i) ?: continue
                            parseDurationToMinutes(node.optString("duration"), allowPlainNumber = false)?.let { return it }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        return null
    }

    private fun extractActors(doc: Document, baseUrl: String): List<ActorData> {
        val actorMap = LinkedHashMap<String, ActorData>()

        fun addActor(name: String?, image: String? = null, role: String? = null) {
            val cleanName = name?.trim()?.replace(Regex("""\s+"""), " ") ?: return
            if (cleanName.length < 2 || cleanName.equals("N/A", ignoreCase = true)) return
            val key = cleanName.lowercase()
            val cleanImg = fixImageUrl(image, baseUrl)
            val cleanRole = role?.trim()?.ifBlank { null }
            val existing = actorMap[key]
            if (existing == null) {
                actorMap[key] = ActorData(
                    actor = Actor(cleanName, cleanImg),
                    roleString = cleanRole
                )
            } else if (existing.actor.image.isNullOrBlank() && !cleanImg.isNullOrBlank()) {
                actorMap[key] = ActorData(
                    actor = Actor(existing.actor.name, cleanImg),
                    roleString = existing.roleString ?: cleanRole
                )
            }
        }

        // 1. Kartu pemeran dengan foto (jika tersedia di halaman detail)
        val castCardSelectors = listOf(
            ".cast-list li",
            ".cast-list .cast-item",
            ".cast-grid .cast-item",
            ".actors-list li",
            ".actor-list .actor-item",
            ".actor-card",
            ".persons .person",
            "[itemprop=actor]"
        ).joinToString(", ")

        doc.select(castCardSelectors).forEach { el ->
            val name = el.selectFirst("[itemprop=name], .name, .actor-name, .cast-name, h4, h5, figcaption, a")?.text()
                ?.ifBlank { null }
                ?: el.selectFirst("img")?.attr("alt")?.ifBlank { null }
                ?: el.ownText().ifBlank { null }
            val img = el.selectFirst("img")?.let { imgEl ->
                imgEl.attr("data-src").ifBlank { imgEl.attr("src") }
            }
            val role = el.selectFirst(".character, .role, .cast-role, small")?.text()
            addActor(name, img, role)
        }

        // 2. Data pemeran dari JSON-LD (sering menyertakan nama & foto)
        fun parseActorNode(actorAny: Any?) {
            when (actorAny) {
                is JSONArray -> {
                    for (i in 0 until actorAny.length()) {
                        parseActorNode(actorAny.opt(i))
                    }
                }
                is JSONObject -> {
                    val name = actorAny.optString("name")
                    val imgAny = actorAny.opt("image")
                    val img = when (imgAny) {
                        is String -> imgAny
                        is JSONObject -> imgAny.optString("url")
                        else -> null
                    }
                    addActor(name, img)
                }
                is String -> addActor(actorAny)
            }
        }

        doc.select("script[type='application/ld+json']").forEach { script ->
            try {
                val raw = script.data().trim()
                if (raw.startsWith("{")) {
                    val obj = JSONObject(raw)
                    parseActorNode(obj.opt("actor"))
                    val graph = obj.optJSONArray("@graph")
                    if (graph != null) {
                        for (i in 0 until graph.length()) {
                            val node = graph.optJSONObject(i) ?: continue
                            parseActorNode(node.opt("actor"))
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        // 3. Tautan pemeran di bagian detail halaman LK21 / Nontondrama
        val actorLinkSelectors = listOf(
            "div.detail a[href*='/artist/']",
            "div.detail a[href*='/actor/']",
            "div.detail a[href*='/star/']",
            "div.detail a[href*='/cast/']",
            ".meta-info a[href*='/artist/']",
            ".info-detail a[href*='/artist/']",
            "main a[href*='/artist/']"
        ).joinToString(", ")

        doc.select(actorLinkSelectors).forEach { a ->
            val img = a.selectFirst("img")?.let { imgEl ->
                imgEl.attr("data-src").ifBlank { imgEl.attr("src") }
            }
            addActor(a.text(), img)
        }

        // 4. Fallback teks daftar pemeran di div.detail
        if (actorMap.isEmpty()) {
            doc.selectFirst("div.detail p:matchesOwn((?i)Bintang Film|Pemain|Pemeran|Aktor|Cast|Stars)")?.let { p ->
                val links = p.select("a")
                if (links.isNotEmpty()) {
                    links.forEach { addActor(it.text()) }
                } else {
                    p.text().substringAfter(":", "").split(",").forEach { addActor(it) }
                }
            }
        }

        return actorMap.values.toList()
    }

    private fun parseShowStatus(raw: String?): ShowStatus? {
        val text = raw?.trim()?.lowercase() ?: return null
        if (text.isBlank()) return null
        return when {
            text.contains("complete") ||
                text.contains("ended") ||
                text.contains("finish") ||
                text.contains("tamat") ||
                text.contains("selesai") -> ShowStatus.Completed

            text.contains("ongoing") ||
                text.contains("on going") ||
                text.contains("on-going") ||
                text.contains("returning") ||
                text.contains("airing") ||
                text.contains("lanjut") -> ShowStatus.Ongoing

            else -> null
        }
    }

    private fun extractSeriesStatus(doc: Document, historyJson: JSONObject?): ShowStatus? {
        historyJson?.let { json ->
            parseShowStatus(json.optString("status"))?.let { return it }
            if (json.has("is_complete")) {
                return if (json.optBoolean("is_complete")) ShowStatus.Completed else ShowStatus.Ongoing
            }
        }

        doc.selectFirst("div.detail p:matchesOwn((?i)Status)")?.let { p ->
            parseShowStatus(p.text().substringAfter(":", p.text()))?.let { return it }
        }

        doc.select(".info-tag span, .meta-info span, span.status, .status").forEach { el ->
            parseShowStatus(el.text())?.let { return it }
            if (el.hasClass("complete") || el.hasClass("completed")) return ShowStatus.Completed
            if (el.hasClass("ongoing")) return ShowStatus.Ongoing
        }

        doc.selectFirst("span.episode")?.let { el ->
            return if (el.hasClass("complete") || el.hasClass("completed")) {
                ShowStatus.Completed
            } else {
                ShowStatus.Ongoing
            }
        }

        doc.selectFirst("a[href*='/series/ongoing'], a[href*='/series/complete'], a[href*='/status/']")?.let { a ->
            parseShowStatus(a.text().ifBlank { a.attr("href") })?.let { return it }
        }

        return null
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = if (page <= 1) {
            "${request.data}/"
        } else {
            "${request.data}/page/$page"
        }

        val isMovieReq = request.data.contains("lk21official")
        val reqHeaders = mapOf(
            "User-Agent" to userAgent,
            "Referer" to if (isMovieReq) "$movieUrl/" else "$seriesUrl/"
        )

        val doc = app.get(url, headers = reqHeaders).document
        val items = doc.select("article[itemscope], article").mapNotNull { toSearchResponse(it, isMovieReq) }
        return newHomePageResponse(request.name, items, hasNext = items.isNotEmpty())
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val searchUrl = "$seriesUrl/search?s=${query.trim().replace(" ", "+")}"
        val doc = app.get(searchUrl, headers = defaultHeaders).document
        val body = doc.selectFirst("body")
        val apiBase = body?.attr("data-search_url")?.ifBlank { null } ?: "https://gudangvape.com/"
        val thumbBase = body?.attr("data-thumbnail_url")?.ifBlank { null } ?: "https://poster.assetsy.de/wp-content/uploads/"

        val encodedQuery = java.net.URLEncoder.encode(query.trim(), "UTF-8")
        val apiUrl = "${apiBase.trimEnd('/')}/search.php?s=$encodedQuery&page=1"

        val apiRes = try {
            app.get(
                apiUrl,
                headers = mapOf(
                    "User-Agent" to userAgent,
                    "Referer" to "$seriesUrl/",
                    "Origin" to seriesUrl
                )
            ).text
        } catch (_: Exception) {
            null
        }

        if (!apiRes.isNullOrBlank()) {
            val json = try { JSONObject(apiRes) } catch (_: Exception) { null }
            val data = json?.optJSONArray("data")
            if (data != null && data.length() > 0) {
                val results = mutableListOf<SearchResponse>()
                for (i in 0 until data.length()) {
                    val item = data.optJSONObject(i) ?: continue
                    val slug = item.optString("slug").trim().removePrefix("/")
                    if (slug.isBlank()) continue

                    val typeStr = item.optString("type").lowercase()
                    val isSeries = typeStr == "series"
                    val href = if (isSeries) "$seriesUrl/$slug" else "$movieUrl/$slug"

                    val rawTitle = item.optString("title").ifBlank { slug }
                    val year = item.optInt("year").takeIf { it > 0 }
                        ?: Regex("""\((\d{4})\)""").find(rawTitle)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    val cleanTitle = rawTitle.replace(Regex("""\s*\(\d{4}\).*$"""), "").trim().ifBlank { rawTitle }
                    val displayTitle = formatTitleWithYear(cleanTitle, year)

                    val posterPath = item.optString("poster")
                    val posterUrl = if (posterPath.isNotBlank()) {
                        if (posterPath.startsWith("http")) posterPath else "${thumbBase.trimEnd('/')}/$posterPath"
                    } else null
                    val rating = item.optDouble("rating").takeIf { !it.isNaN() && it > 0.0 }

                    if (isSeries) {
                        val episodeCount = item.optInt("episode").takeIf { it > 0 }
                            ?: item.optInt("episodes").takeIf { it > 0 }
                            ?: item.optInt("total_episode").takeIf { it > 0 }
                            ?: Regex("""(\d+)""").find(item.optString("episode"))?.groupValues?.getOrNull(1)?.toIntOrNull()

                        results.add(newAnimeSearchResponse(displayTitle, href, TvType.TvSeries) {
                            this.posterUrl = posterUrl
                            this.year = year
                            rating?.let { this.score = Score.from10(it) }
                            addSub(episodeCount)
                        })
                    } else {
                        val quality = parseQuality(item.optString("quality"))
                        results.add(newMovieSearchResponse(displayTitle, href, TvType.Movie) {
                            this.posterUrl = posterUrl
                            this.year = year
                            this.quality = quality
                            rating?.let { this.score = Score.from10(it) }
                        })
                    }
                }
                if (results.isNotEmpty()) {
                    return results
                }
            }
        }

        return doc.select("article[itemscope], article").mapNotNull { toSearchResponse(it) }
    }

    private fun toSearchResponse(element: Element, defaultIsMovie: Boolean? = null): SearchResponse? {
        val link = element.selectFirst("figure a[itemprop=url], a[itemprop=url], figure a, a") ?: return null
        val rawHref = link.attr("href").trim()
        if (rawHref.isBlank() || rawHref.startsWith("#")) return null

        val episodeEl = element.selectFirst("span.episode")
        val labelEl = element.selectFirst("span.label, span.quality")
        val durationText = element.selectFirst("span.duration, .duration")?.text()?.trim().orEmpty()
        val linkTitle = link.attr("title")

        val isSeries = when {
            episodeEl != null -> true
            rawHref.contains("nontondrama", ignoreCase = true) -> true
            linkTitle.contains("Nonton series", ignoreCase = true) -> true
            durationText.startsWith("S.", ignoreCase = true) -> true
            labelEl != null -> false
            defaultIsMovie != null -> !defaultIsMovie
            else -> false
        }

        val href = when {
            rawHref.contains("nontondrama?page=", ignoreCase = true) -> {
                val slug = rawHref.substringAfter("page=").substringBefore("&").trim().removePrefix("/")
                "$seriesUrl/$slug"
            }
            rawHref.startsWith("http") -> rawHref
            else -> {
                val base = if (isSeries) seriesUrl else movieUrl
                "$base/${rawHref.removePrefix("/")}"
            }
        }

        val rawTitle = element.selectFirst("h3.poster-title, [itemprop=name], h3")?.text()?.trim()
            ?: linkTitle
                .replace(Regex("^(?:Nonton movie|Nonton series|Nonton|Streaming)\\s*", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s*streaming gratis$", RegexOption.IGNORE_CASE), "")
                .trim()
        if (rawTitle.isBlank()) return null

        val year = element.selectFirst("span.year, [itemprop=datePublished]")?.text()?.trim()?.toIntOrNull()
            ?: Regex("""\((\d{4})\)""").find(linkTitle)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: Regex("""\((\d{4})\)""").find(rawTitle)?.groupValues?.getOrNull(1)?.toIntOrNull()

        val displayTitle = formatTitleWithYear(rawTitle, year)

        val baseForImg = if (isSeries) seriesUrl else movieUrl
        val rawPoster = element.selectFirst("picture source[srcset]")?.attr("srcset")?.ifBlank { null }
            ?: element.selectFirst("picture source[data-srcset]")?.attr("data-srcset")?.ifBlank { null }
            ?: element.selectFirst("img[itemprop=image], img")?.let { img ->
                img.attr("src").ifBlank { img.attr("data-src") }
            }
        val poster = fixImageUrl(rawPoster, baseForImg)

        val score = element.selectFirst("span[itemprop=ratingValue]")?.text()?.trim()?.toDoubleOrNull()
            ?: element.selectFirst("span.rating")?.text()?.trim()?.toDoubleOrNull()

        return if (isSeries) {
            val episodeCount = episodeEl?.selectFirst("strong")?.text()?.trim()?.toIntOrNull()
                ?: episodeEl?.text()?.let { Regex("""(\d+)""").find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }

            newAnimeSearchResponse(displayTitle, href, TvType.TvSeries) {
                this.posterUrl = poster
                this.year = year
                score?.let { this.score = Score.from10(it) }
                addSub(episodeCount)
            }
        } else {
            val qualityText = labelEl?.text()?.trim()?.ifBlank { null }
                ?: labelEl?.classNames()?.firstOrNull { it.startsWith("label-", ignoreCase = true) }
                    ?.substringAfter("-")
            val quality = parseQuality(qualityText)

            newMovieSearchResponse(displayTitle, href, TvType.Movie) {
                this.posterUrl = poster
                this.year = year
                this.quality = quality
                score?.let { this.score = Score.from10(it) }
            }
        }
    }

    override suspend fun load(url: String): LoadResponse {
        val resolvedUrl = if (url.contains("nontondrama?page=", ignoreCase = true)) {
            val slug = url.substringAfter("page=").substringBefore("&").trim().removePrefix("/")
            "$seriesUrl/$slug"
        } else {
            url
        }

        val isMovieUrl = resolvedUrl.contains("lk21official")
        val baseUrl = if (isMovieUrl) movieUrl else seriesUrl
        val reqHeaders = mapOf(
            "User-Agent" to userAgent,
            "Referer" to "$baseUrl/"
        )

        val doc = app.get(resolvedUrl, headers = reqHeaders).document

        val historyJson = try {
            doc.selectFirst("script#watch-history-data")?.data()?.let { JSONObject(it) }
        } catch (_: Exception) {
            null
        }

        val rawTitle = historyJson?.optString("title")?.ifBlank { null }
            ?: doc.selectFirst("h1.entry-title, h1")?.text()?.trim()
            ?: "LK21"

        val cleanedRawTitle = rawTitle
            .replace(Regex("^(?:Lk21\\s*|Nonton\\s*(?:Film|Movie|Series|Drama)?\\s*)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*Sub Indo.*$", RegexOption.IGNORE_CASE), "")
            .trim()

        val year = historyJson?.optInt("year")?.takeIf { it > 0 }
            ?: doc.selectFirst("span.year, [itemprop=datePublished]")?.text()?.trim()?.toIntOrNull()
            ?: doc.selectFirst("div.detail p:matchesOwn((?i)Release|Rilis|Tahun)")?.text()?.let {
                Regex("""(\d{4})""").find(it)?.groupValues?.getOrNull(1)?.toIntOrNull()
            }
            ?: Regex("""\((\d{4})\)""").find(cleanedRawTitle)?.groupValues?.getOrNull(1)?.toIntOrNull()

        val title = formatTitleWithYear(cleanedRawTitle, year)

        val rawPoster = historyJson?.optString("poster")?.ifBlank { null }
            ?: doc.selectFirst("meta[property='og:image']")?.attr("content")
            ?: doc.selectFirst("figure.poster img, picture img, figure img, .poster img")?.let { img ->
                img.attr("src").ifBlank { img.attr("data-src") }
            }
        val poster = fixImageUrl(rawPoster, baseUrl)

        val plot = doc.selectFirst("div.synopsis, [itemprop=description]")?.text()?.trim()
            ?: doc.selectFirst("meta[property='og:description']")?.attr("content")

        val tags = doc.select("main a[href*='/genre/'], .meta-info a[href*='/genre/']").map { it.text().trim() }.distinct()
        val score = historyJson?.optDouble("rating")?.takeIf { !it.isNaN() && it > 0.0 }
            ?: doc.selectFirst("[itemprop=ratingValue]")?.text()?.toDoubleOrNull()

        val actors = extractActors(doc, baseUrl)

        val seasonDataStr = doc.selectFirst("script#season-data")?.data()
        val episodes = mutableListOf<Episode>()

        if (!seasonDataStr.isNullOrBlank()) {
            try {
                val seasonsJson = JSONObject(seasonDataStr)
                val seasonKeys = seasonsJson.keys().asSequence().toList().sortedBy { it.toIntOrNull() ?: 0 }
                for (sKey in seasonKeys) {
                    val sNum = sKey.toIntOrNull() ?: 1
                    val epArray = seasonsJson.optJSONArray(sKey) ?: continue
                    for (i in 0 until epArray.length()) {
                        val epObj = epArray.optJSONObject(i) ?: continue
                        val epNum = epObj.optInt("episode_no", i + 1)
                        val epSlug = epObj.optString("slug")
                        if (epSlug.isBlank()) continue
                        val epTitle = epObj.optString("title").ifBlank { "S${sNum}E$epNum" }
                        val epUrl = if (epSlug.startsWith("http")) epSlug else "$seriesUrl/$epSlug"
                        episodes.add(newEpisode(epUrl) {
                            this.name = epTitle
                            this.season = sNum
                            this.episode = epNum
                        })
                    }
                }
            } catch (_: Exception) {}
        }

        return if (episodes.isNotEmpty()) {
            val seriesStatus = extractSeriesStatus(doc, historyJson)
            newTvSeriesLoadResponse(title, resolvedUrl, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.plot = plot
                this.year = year
                this.tags = tags
                this.showStatus = seriesStatus
                if (actors.isNotEmpty()) this.actors = actors
                score?.let { this.score = Score.from10(it) }
            }
        } else {
            val movieDuration = extractMovieDuration(doc, historyJson)
            newMovieLoadResponse(title, resolvedUrl, TvType.Movie, resolvedUrl) {
                this.posterUrl = poster
                this.plot = plot
                this.year = year
                this.tags = tags
                this.duration = movieDuration
                if (actors.isNotEmpty()) this.actors = actors
                score?.let { this.score = Score.from10(it) }
            }
        }
    }

    private fun sanitizeAbyssPayload(enc: String): String? {
        return try {
            val rawBytes = android.util.Base64.decode(enc, android.util.Base64.DEFAULT)
            val rawJsonStr = String(rawBytes, Charsets.ISO_8859_1)
            val json = JSONObject(rawJsonStr)
            val userId = json.optString("user_id")
            val slug = json.optString("slug")
            val md5Id = json.optString("md5_id")
            val mediaStr = json.optString("media")
            if (userId.isBlank() || slug.isBlank() || md5Id.isBlank() || mediaStr.isBlank()) return null

            val keyStr = "$userId:$slug:$md5Id"
            val md5 = java.security.MessageDigest.getInstance("MD5").digest(keyStr.toByteArray(Charsets.UTF_8))
            val md5Hex = md5.joinToString("") { "%02x".format(it) }
            val keyBytes = md5Hex.toByteArray(Charsets.UTF_8)
            val ivBytes = keyBytes.copyOfRange(0, 16)

            val mediaBytes = ByteArray(mediaStr.length) { mediaStr[it].code.toByte() }
            val cipher = javax.crypto.Cipher.getInstance("AES/CTR/NoPadding")
            val keySpec = javax.crypto.spec.SecretKeySpec(keyBytes, "AES")
            val ivSpec = javax.crypto.spec.IvParameterSpec(ivBytes)
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, keySpec, ivSpec)
            val decryptedBytes = cipher.doFinal(mediaBytes)
            val decryptedJsonStr = String(decryptedBytes, Charsets.UTF_8)

            val mediaObj = JSONObject(decryptedJsonStr)
            val mp4 = mediaObj.optJSONObject("mp4") ?: return null
            val sources = mp4.optJSONArray("sources") ?: return null
            val newSources = org.json.JSONArray()
            for (i in 0 until sources.length()) {
                val src = sources.optJSONObject(i) ?: continue
                if (src.has("sub") && src.optString("sub").isNotBlank()) {
                    newSources.put(src)
                }
            }
            mp4.put("sources", newSources)

            val newMediaStr = mediaObj.toString()
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, keySpec, ivSpec)
            val reEncryptedBytes = cipher.doFinal(newMediaStr.toByteArray(Charsets.UTF_8))
            val reEncryptedBin = StringBuilder(reEncryptedBytes.size)
            for (b in reEncryptedBytes) {
                reEncryptedBin.append((b.toInt() and 0xFF).toChar())
            }
            json.put("media", reEncryptedBin.toString())
            val finalJsonBytes = json.toString().toByteArray(Charsets.ISO_8859_1)
            android.util.Base64.encodeToString(finalJsonBytes, android.util.Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun extractAbyssSubtitles(enc: String, subtitleCallback: (SubtitleFile) -> Unit) {
        try {
            val rawBytes = android.util.Base64.decode(enc, android.util.Base64.DEFAULT)
            val rawJsonStr = String(rawBytes, Charsets.ISO_8859_1)
            val json = JSONObject(rawJsonStr)
            val md5Id = json.optString("md5_id")
            if (md5Id.isBlank()) return

            val subs = json.optJSONObject("config")?.optJSONArray("subtitles") ?: return
            for (i in 0 until subs.length()) {
                val subObj = subs.optJSONObject(i) ?: continue
                val subSlug = subObj.optString("slug")
                if (subSlug.isBlank()) continue
                val subType = subObj.optString("type", "srt").ifBlank { "srt" }
                val rawLang = subObj.optString("lang", "id").ifBlank { "id" }
                val langLabel = when (rawLang.lowercase()) {
                    "id", "ind", "indonesian", "indonesia" -> "Indonesian"
                    "en", "eng", "english" -> "English"
                    "ms", "may", "malay" -> "Malay"
                    else -> rawLang
                }
                val subUrl = "https://cdn.iamcdn.net/subtitle/$md5Id/$subSlug.$subType"
                subtitleCallback(newSubtitleFile(langLabel, subUrl))
            }
        } catch (_: Exception) {
        }
    }

    private suspend fun extractHydrax(
        embedUrl: String,
        playerUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        try {
            val areq = app.get(
                embedUrl,
                headers = mapOf(
                    "User-Agent" to userAgent,
                    "Referer" to playerUrl
                )
            ).text

            val enc = Regex("""const\s+datas\s*=\s*"([^"]*)"""").find(areq)?.groupValues?.getOrNull(1) ?: return false

            extractAbyssSubtitles(enc, subtitleCallback)

            val jsonPayload = JSONObject().put("text", enc).toString()
            var decRes = app.post(
                "https://enc-dec.app/api/dec-abyss",
                headers = mapOf(
                    "User-Agent" to userAgent,
                    "Content-Type" to "application/json",
                    "Origin" to "https://playhydrax.com",
                    "Referer" to "https://playhydrax.com/"
                ),
                json = JsonAsString(jsonPayload)
            ).text

            var decJson = JSONObject(decRes)
            var result = decJson.optJSONObject("result")
            if (result == null || decJson.optInt("status") != 200) {
                val sanitizedEnc = sanitizeAbyssPayload(enc)
                if (sanitizedEnc != null) {
                    val sanitizedPayload = JSONObject().put("text", sanitizedEnc).toString()
                    decRes = app.post(
                        "https://enc-dec.app/api/dec-abyss",
                        headers = mapOf(
                            "User-Agent" to userAgent,
                            "Content-Type" to "application/json",
                            "Origin" to "https://playhydrax.com",
                            "Referer" to "https://playhydrax.com/"
                        ),
                        json = JsonAsString(sanitizedPayload)
                    ).text
                    decJson = JSONObject(decRes)
                    result = decJson.optJSONObject("result")
                }
            }

            if (result == null) return false
            val sources = result.optJSONArray("sources") ?: return false

            val parsedSources = mutableListOf<Pair<ExtractorLink, Int>>()
            for (i in 0 until sources.length()) {
                val srcObj = sources.optJSONObject(i) ?: continue
                if (!srcObj.optBoolean("status", true)) continue
                val srcUrl = srcObj.optString("url")
                if (srcUrl.isBlank() || !srcUrl.startsWith("http")) continue
                val type = srcObj.optString("type")
                val q = when {
                    type.contains("1080") -> Qualities.P1080.value
                    type.contains("720") -> Qualities.P720.value
                    type.contains("480") -> Qualities.P480.value
                    type.contains("360") -> Qualities.P360.value
                    else -> Qualities.Unknown.value
                }
                val link = newExtractorLink(
                    "Hydrax",
                    "Hydrax $type",
                    srcUrl,
                    type = ExtractorLinkType.VIDEO
                ) {
                    this.quality = q
                    this.referer = "https://abyssplayer.com/"
                    this.headers = mapOf(
                        "Referer" to "https://abyssplayer.com/"
                    )
                }
                parsedSources.add(Pair(link, q))
            }

            var found = false
            parsedSources.sortedByDescending { it.second }.forEach { (link, _) ->
                callback(link)
                found = true
            }
            return found
        } catch (_: Exception) {
            return false
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val isMovieData = data.contains("lk21official")
        val reqHeaders = mapOf(
            "User-Agent" to userAgent,
            "Referer" to if (isMovieData) "$movieUrl/" else "$seriesUrl/"
        )

        val doc = app.get(data, headers = reqHeaders).document

        val playerElements = doc.select("#player-list li a")
        val playerList = if (playerElements.isNotEmpty()) {
            playerElements.mapNotNull { a ->
                val playerUrl = a.attr("data-url").ifBlank { a.attr("href") }
                if (playerUrl.isNotBlank()) {
                    val name = a.attr("data-server").ifBlank { a.text().trim() }.ifBlank { "Server" }
                    Pair(name, playerUrl)
                } else null
            }
        } else {
            val iframeSrc = doc.selectFirst("iframe#main-player")?.attr("src")
                ?: doc.selectFirst("iframe[src*='videonode']")?.attr("src")
            if (!iframeSrc.isNullOrBlank()) {
                listOf(Pair("Main", iframeSrc))
            } else emptyList()
        }

        // Prioritize Hydrax servers first
        val sortedPlayerList = playerList.sortedByDescending { (name, url) ->
            name.contains("hydrax", ignoreCase = true) || url.contains("hydrax", ignoreCase = true)
        }

        var foundAny = false

        for ((serverName, playerUrl) in sortedPlayerList) {
            try {
                val match = Regex("""/iframe3/([^/]+)/([^/?&]+)""").find(playerUrl)
                if (match != null) {
                    val host = match.groupValues[1]
                    val id = match.groupValues[2]

                    val postRes = app.post(
                        "https://videonode.de/api.php",
                        headers = mapOf(
                            "User-Agent" to userAgent,
                            "Content-Type" to "application/x-www-form-urlencoded",
                            "Referer" to playerUrl,
                            "Origin" to "https://videonode.de"
                        ),
                        data = mapOf("host" to host, "id" to id)
                    ).text

                    val embedUrl = try { JSONObject(postRes).optString("embedUrl") } catch (e: Exception) { null }
                    if (!embedUrl.isNullOrBlank()) {
                        if (host.equals("hydrax", ignoreCase = true) || embedUrl.contains("abyssplayer") || embedUrl.contains("playhydrax")) {
                            val hydraxFound = extractHydrax(embedUrl, playerUrl, subtitleCallback, callback)
                            if (hydraxFound) {
                                foundAny = true
                            }
                        } else if (embedUrl.contains("playcdn.de")) {
                            val slug = embedUrl.substringAfterLast("/").substringBefore("?")
                            val verifyRes = app.get(
                                "https://playcdn.de/verify/$slug",
                                headers = mapOf(
                                    "User-Agent" to userAgent,
                                    "Referer" to embedUrl,
                                    "X-Requested-With" to "XMLHttpRequest"
                                )
                            ).text

                            val fileUrl = try { JSONObject(verifyRes).optString("fileUrl") } catch (e: Exception) { null }
                            if (!fileUrl.isNullOrBlank()) {
                                try {
                                    val m3u8Links = com.lagradost.cloudstream3.utils.M3u8Helper.generateM3u8(
                                        this.name,
                                        fileUrl,
                                        "https://playcdn.de/"
                                    )
                                    if (m3u8Links.isNotEmpty()) {
                                        m3u8Links.forEach { callback(it) }
                                    } else {
                                        callback(
                                            newExtractorLink(
                                                this.name,
                                                "$name ($serverName)",
                                                fileUrl,
                                                type = ExtractorLinkType.M3U8
                                            ) {
                                                this.referer = "https://playcdn.de/"
                                            }
                                        )
                                    }
                                } catch (e: Exception) {
                                    callback(
                                        newExtractorLink(
                                            this.name,
                                            "$name ($serverName)",
                                            fileUrl,
                                            type = ExtractorLinkType.M3U8
                                        ) {
                                            this.referer = "https://playcdn.de/"
                                        }
                                    )
                                }
                                foundAny = true
                            }
                        } else {
                            loadExtractor(embedUrl, playerUrl, subtitleCallback, callback)
                            foundAny = true
                        }
                    }
                } else {
                    loadExtractor(playerUrl, data, subtitleCallback, callback)
                    foundAny = true
                }
            } catch (e: Exception) {
                // Abaikan server bermasalah, lanjutkan ke server berikutnya
            }
        }

        return foundAny
    }
}
