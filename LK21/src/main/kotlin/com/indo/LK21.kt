package com.indo

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addDuration
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.nicehttp.JsonAsString
import org.json.JSONObject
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
        "$movieUrl/release" to "Daftar Lengkap Film Terbaru"
    )

    private fun formatTitleWithYear(title: String, year: Int?): String {
        val clean = title.replace(Regex("""\s*\(\d{4}\)\s*$"""), "").trim()
        return if (year != null && year > 0) "$clean ($year)" else clean
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = if (page <= 1) "${request.data}/" else "${request.data}/page/$page"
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
            val data = try { JSONObject(apiRes).optJSONArray("data") } catch (_: Exception) { null }
            if (data != null && data.length() > 0) {
                val results = mutableListOf<SearchResponse>()
                for (i in 0 until data.length()) {
                    val item = data.optJSONObject(i) ?: continue
                    val slug = item.optString("slug").trim().removePrefix("/")
                    if (slug.isBlank()) continue

                    val isSeries = item.optString("type").equals("series", ignoreCase = true)
                    val href = if (isSeries) "$seriesUrl/$slug" else "$movieUrl/$slug"

                    val rawTitle = item.optString("title").ifBlank { slug }
                    val year = item.optInt("year").takeIf { it > 0 }
                        ?: Regex("""\((\d{4})\)""").find(rawTitle)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    val cleanTitle = rawTitle.replace(Regex("""\s*\(\d{4}\).*$"""), "").trim().ifBlank { rawTitle }
                    val displayTitle = formatTitleWithYear(cleanTitle, year)

                    val posterPath = item.optString("poster")
                    val posterUrl = fixUrlNull(
                        if (posterPath.isNotBlank() && !posterPath.startsWith("http")) {
                            "${thumbBase.trimEnd('/')}/$posterPath"
                        } else {
                            posterPath.ifBlank { null }
                        }
                    )
                    val rating = item.optDouble("rating").takeIf { !it.isNaN() && it > 0.0 }

                    if (isSeries) {
                        val episodeCount = item.optInt("episode").takeIf { it > 0 }
                            ?: item.optInt("episodes").takeIf { it > 0 }
                            ?: Regex("""(\d+)""").find(item.optString("episode"))?.groupValues?.getOrNull(1)?.toIntOrNull()

                        results.add(newAnimeSearchResponse(displayTitle, href, TvType.TvSeries) {
                            this.posterUrl = posterUrl
                            this.year = year
                            rating?.let { this.score = Score.from10(it) }
                            addSub(episodeCount)
                        })
                    } else {
                        results.add(newMovieSearchResponse(displayTitle, href, TvType.Movie) {
                            this.posterUrl = posterUrl
                            this.year = year
                            this.quality = getQualityFromString(item.optString("quality").ifBlank { null })
                            rating?.let { this.score = Score.from10(it) }
                        })
                    }
                }
                if (results.isNotEmpty()) return results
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
            else -> "${if (isSeries) seriesUrl else movieUrl}/${rawHref.removePrefix("/")}"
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

        val poster = fixUrlNull(
            element.selectFirst("picture source[srcset]")?.attr("srcset")?.substringBefore(" ")?.ifBlank { null }
                ?: element.selectFirst("picture source[data-srcset]")?.attr("data-srcset")?.substringBefore(" ")?.ifBlank { null }
                ?: element.selectFirst("img[itemprop=image], img")?.let { img ->
                    img.attr("src").ifBlank { img.attr("data-src") }.ifBlank { null }
                }
        )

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
                ?: labelEl?.classNames()?.firstOrNull { it.startsWith("label-", ignoreCase = true) }?.substringAfter("-")

            newMovieSearchResponse(displayTitle, href, TvType.Movie) {
                this.posterUrl = poster
                this.year = year
                this.quality = getQualityFromString(qualityText)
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
        val reqHeaders = mapOf(
            "User-Agent" to userAgent,
            "Referer" to if (isMovieUrl) "$movieUrl/" else "$seriesUrl/"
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

        val cleanedTitle = rawTitle
            .replace(Regex("^(?:Lk21\\s*|Nonton\\s*(?:Film|Movie|Series|Drama)?\\s*)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*Sub Indo.*$", RegexOption.IGNORE_CASE), "")
            .trim()

        val year = historyJson?.optInt("year")?.takeIf { it > 0 }
            ?: doc.selectFirst("span.year, [itemprop=datePublished]")?.text()?.trim()?.toIntOrNull()
            ?: doc.selectFirst("div.detail p:matchesOwn((?i)Release|Rilis|Tahun)")?.text()?.let {
                Regex("""(\d{4})""").find(it)?.groupValues?.getOrNull(1)?.toIntOrNull()
            }
            ?: Regex("""\((\d{4})\)""").find(cleanedTitle)?.groupValues?.getOrNull(1)?.toIntOrNull()

        val title = formatTitleWithYear(cleanedTitle, year)

        val poster = fixUrlNull(
            historyJson?.optString("poster")?.ifBlank { null }
                ?: doc.selectFirst("meta[property='og:image']")?.attr("content")?.ifBlank { null }
                ?: doc.selectFirst("figure.poster img, picture img, figure img, .poster img")?.let { img ->
                    img.attr("src").ifBlank { img.attr("data-src") }.ifBlank { null }
                }
        )

        val plot = doc.selectFirst("div.synopsis, [itemprop=description]")?.text()?.trim()
            ?: doc.selectFirst("meta[property='og:description']")?.attr("content")

        val tags = doc.select("main a[href*='/genre/'], .meta-info a[href*='/genre/']")
            .map { it.text().trim() }
            .distinct()

        val score = historyJson?.optDouble("rating")?.takeIf { !it.isNaN() && it > 0.0 }
            ?: doc.selectFirst("[itemprop=ratingValue]")?.text()?.toDoubleOrNull()

        // Pemeran (foto + nama + peran) menggunakan Actor & ActorData bawaan CloudStream
        val actorsList = doc.select(
            ".cast-list li, .cast-item, .actor-card, [itemprop=actor], " +
                "div.detail a[href*='/artist/'], div.detail a[href*='/actor/'], main a[href*='/artist/']"
        ).mapNotNull { el ->
            val actorName = el.selectFirst("[itemprop=name], .name, .actor-name, figcaption, a")?.text()?.trim()
                ?.ifBlank { null }
                ?: el.text().trim().ifBlank { null }
                ?: return@mapNotNull null
            val actorImg = fixUrlNull(
                el.selectFirst("img")?.let { img -> img.attr("data-src").ifBlank { img.attr("src") }.ifBlank { null } }
            )
            val actorRole = el.selectFirst(".character, .role, small")?.text()?.trim()?.ifBlank { null }
            ActorData(Actor(actorName, actorImg), roleString = actorRole)
        }.distinctBy { it.actor.name.lowercase() }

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
            val statusText = listOfNotNull(
                historyJson?.optString("status")?.ifBlank { null },
                doc.select(".movie-info .info-tag span").joinToString(" ") { it.text().trim() }.ifBlank { null },
                doc.selectFirst(".movie-info div.detail p:matchesOwn((?i)Status), div.detail p:matchesOwn((?i)Status)")?.text()
            ).joinToString(" ").lowercase()

            val seriesStatus = when {
                statusText.contains("ongoing") || statusText.contains("lanjut") -> ShowStatus.Ongoing
                statusText.contains("complete") || statusText.contains("tamat") || statusText.contains("ended") -> ShowStatus.Completed
                else -> null
            }

            newTvSeriesLoadResponse(title, resolvedUrl, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.plot = plot
                this.year = year
                this.tags = tags
                this.showStatus = seriesStatus
                if (actorsList.isNotEmpty()) this.actors = actorsList
                score?.let { this.score = Score.from10(it) }
            }
        } else {
            val rawDuration = historyJson?.optString("duration")?.ifBlank { null }
                ?: doc.selectFirst("div.detail p:matchesOwn((?i)Durasi|Duration|Runtime)")?.text()?.substringAfter(":")?.trim()
                ?: doc.selectFirst("[itemprop=duration]")?.text()?.trim()?.ifBlank { null }
                ?: doc.select(".info-tag span, .meta-info span").firstOrNull {
                    it.text().contains(Regex("""\d+:\d+|\d+\s*(?:min|menit|jam|h|m)\b""", RegexOption.IGNORE_CASE))
                }?.text()?.trim()

            // Normalisasi ringan HH:MM / bahasa Indonesia lalu serahkan ke addDuration() bawaan CloudStream
            val durationStr = rawDuration
                ?.replace(Regex("""^(\d{1,2}):(\d{2})(?::\d{2})?$"""), "$1h $2m")
                ?.replace(Regex("""\bjam\b""", RegexOption.IGNORE_CASE), "h")
                ?.replace(Regex("""\bmenit\b""", RegexOption.IGNORE_CASE), "m")

            newMovieLoadResponse(title, resolvedUrl, TvType.Movie, resolvedUrl) {
                this.posterUrl = poster
                this.plot = plot
                this.year = year
                this.tags = tags
                addDuration(durationStr)
                if (actorsList.isNotEmpty()) this.actors = actorsList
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

    /** Resolve absolute, protocol-relative, and page-relative player URLs. */
    private fun resolvePlayerUrl(baseUrl: String, rawUrl: String): String? {
        val candidate = rawUrl.trim().replace("&amp;", "&")
        if (candidate.isBlank() || candidate.startsWith("#") || candidate.startsWith("javascript:", true)) {
            return null
        }
        return try {
            java.net.URL(java.net.URL(baseUrl), candidate).toString()
                .takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
        } catch (_: Exception) {
            null
        }
    }

    private fun isHydraxUrl(url: String): Boolean {
        val value = url.lowercase()
        return value.contains("hydrax") || value.contains("abyssplayer") || value.contains("playhydrax")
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

            val enc = Regex("""(?:const|let|var)\s+datas\s*=\s*[\"']([^\"']+)[\"']""")
                .find(areq)?.groupValues?.getOrNull(1) ?: return false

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
                val type = srcObj.optString("type").ifBlank { "Video" }
                val qualityText = type.lowercase()
                val q = when {
                    qualityText.contains("1080") -> Qualities.P1080.value
                    qualityText.contains("720") -> Qualities.P720.value
                    qualityText.contains("480") -> Qualities.P480.value
                    qualityText.contains("360") -> Qualities.P360.value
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

        // Collect every advertised player instead of falling back to only one iframe.
        val playerElements = doc.select(
            "#player-list a, .player-list a, .players-list a, " +
                "[data-server][data-url], [data-server][href]"
        )
        val discoveredPlayers = mutableListOf<Pair<String, String>>()
        for (a in playerElements) {
            val rawPlayerUrl = a.attr("data-url")
                .ifBlank { a.attr("data-src") }
                .ifBlank { a.attr("href") }
            val resolvedPlayerUrl = resolvePlayerUrl(data, rawPlayerUrl) ?: continue
            val serverName = a.attr("data-server")
                .ifBlank { a.attr("title") }
                .ifBlank { a.text().trim() }
                .ifBlank { "Server" }
            discoveredPlayers.add(serverName to resolvedPlayerUrl)
        }

        // Some layouts expose the player list as several iframes rather than links.
        val iframeElements = doc.select(
            "#main-player[src], #player iframe[src], .player iframe[src], " +
                "iframe[src*='videonode'], iframe[src*='hydrax'], iframe[src*='abyssplayer']"
        )
        for (iframe in iframeElements) {
            val iframeUrl = resolvePlayerUrl(data, iframe.attr("src")) ?: continue
            discoveredPlayers.add("Player" to iframeUrl)
        }

        val playerList = discoveredPlayers.distinctBy { it.second }
        if (playerList.isEmpty()) return false

        // Hydrax is attempted first, but a failure must not block other servers.
        val sortedPlayerList = playerList.sortedByDescending { (serverName, playerUrl) ->
            serverName.contains("hydrax", ignoreCase = true) || isHydraxUrl(playerUrl)
        }

        var emittedLinks = 0
        val emitLink: (ExtractorLink) -> Unit = { link ->
            callback(link)
            emittedLinks += 1
        }

        for ((serverName, playerUrl) in sortedPlayerList) {
            try {
                val match = Regex("""/iframe3/([^/?#]+)/([^/?#&]+)""")
                    .find(java.net.URL(playerUrl).path)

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

                    val embedUrl = try {
                        JSONObject(postRes).optString("embedUrl").takeIf { it.isNotBlank() }
                    } catch (_: Exception) {
                        null
                    }

                    if (!embedUrl.isNullOrBlank()) {
                        val resolvedEmbedUrl = resolvePlayerUrl(playerUrl, embedUrl) ?: embedUrl
                        if (host.equals("hydrax", ignoreCase = true) || isHydraxUrl(resolvedEmbedUrl)) {
                            extractHydrax(resolvedEmbedUrl, playerUrl, subtitleCallback, emitLink)
                        } else if (resolvedEmbedUrl.contains("playcdn.de", ignoreCase = true)) {
                            val slug = resolvedEmbedUrl.substringAfterLast("/").substringBefore("?")
                            if (slug.isNotBlank()) {
                                val verifyRes = app.get(
                                    "https://playcdn.de/verify/$slug",
                                    headers = mapOf(
                                        "User-Agent" to userAgent,
                                        "Referer" to resolvedEmbedUrl,
                                        "X-Requested-With" to "XMLHttpRequest"
                                    )
                                ).text

                                val fileUrl = try {
                                    JSONObject(verifyRes).optString("fileUrl").takeIf { it.isNotBlank() }
                                } catch (_: Exception) {
                                    null
                                }
                                if (!fileUrl.isNullOrBlank()) {
                                    try {
                                        val m3u8Links = com.lagradost.cloudstream3.utils.M3u8Helper.generateM3u8(
                                            this.name,
                                            fileUrl,
                                            "https://playcdn.de/"
                                        )
                                        if (m3u8Links.isNotEmpty()) {
                                            m3u8Links.forEach { emitLink(it) }
                                        } else {
                                            emitLink(
                                                newExtractorLink(
                                                    this.name,
                                                    "PlayCDN ($serverName)",
                                                    fileUrl,
                                                    type = ExtractorLinkType.M3U8
                                                ) {
                                                    this.referer = "https://playcdn.de/"
                                                }
                                            )
                                        }
                                    } catch (_: Exception) {
                                        emitLink(
                                            newExtractorLink(
                                                this.name,
                                                "PlayCDN ($serverName)",
                                                fileUrl,
                                                type = ExtractorLinkType.M3U8
                                            ) {
                                                this.referer = "https://playcdn.de/"
                                            }
                                        )
                                    }
                                }
                            }
                        } else {
                            loadExtractor(resolvedEmbedUrl, playerUrl, subtitleCallback, emitLink)
                        }
                    }
                } else if (isHydraxUrl(playerUrl)) {
                    // Handle direct Hydrax/Abyss iframe URLs that do not use videonode /iframe3/.
                    extractHydrax(playerUrl, data, subtitleCallback, emitLink)
                } else {
                    loadExtractor(playerUrl, data, subtitleCallback, emitLink)
                }
            } catch (_: Exception) {
                // A failed player is isolated; continue trying the remaining players.
            }
        }

        return emittedLinks > 0
    }
}
