package app.kinora.core

/* Stremio add-on protocol: building request links, reading manifests / catalogs / metadata / streams, and turning catalogs into Home rows. */

data class CatalogRef(val addon: Addon, val catalog: Catalog) {
    val key: String get() = AddonProtocol.catalogKey(catalog)
    val title: String get() = AddonProtocol.rowTitle(catalog)
}

object AddonProtocol {

    // ------------------------------------------------------------------ links

    private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_.!~*'()"

    /** same result as JavaScript's encodeURIComponent, so links built here equal the ones the website builds */
    fun encodeUriComponent(s: String): String {
        val sb = StringBuilder()
        for (b in s.encodeToByteArray()) {
            val c = (b.toInt() and 0xFF)
            if (c < 128 && UNRESERVED.indexOf(c.toChar()) >= 0) sb.append(c.toChar())
            else {
                sb.append('%')
                sb.append("0123456789ABCDEF"[c shr 4])
                sb.append("0123456789ABCDEF"[c and 15])
            }
        }
        return sb.toString()
    }

    fun decodeUriComponent(s: String): String {
        val out = ArrayList<Byte>(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length) {
                val h = s.substring(i + 1, i + 3).toIntOrNull(16)
                if (h != null) { out.add(h.toByte()); i += 3; continue }
            }
            if (c.code < 128) out.add(c.code.toByte()) else out.addAll(c.toString().encodeToByteArray().toList())
            i++
        }
        return out.toByteArray().decodeToString()
    }

    /** "stremio://host/..." -> https, and a link without manifest.json gets it. Throws IllegalArgumentException with a message fit for the user. */
    fun normalizeAddonUrl(raw: String): String {
        var u = raw.trim().replace(Regex("^stremio://", RegexOption.IGNORE_CASE), "https://")
        require(Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(u)) { "Enter a full link that starts with https://" }
        if (!u.contains("manifest.json")) u = u.trimEnd('/') + "/manifest.json"
        return u
    }

    fun baseOf(manifestUrl: String): String = manifestUrl.replace(Regex("/manifest\\.json.*$"), "").trimEnd('/')

    fun resourceUrl(base: String, resource: String, type: String, id: String, extra: Map<String, String> = emptyMap()): String {
        val e = if (extra.isEmpty()) "" else "/" + extra.entries.joinToString("&") { encodeUriComponent(it.key) + "=" + encodeUriComponent(it.value) }
        return "$base/$resource/$type/${encodeUriComponent(id)}$e.json"
    }

    /** "tt0903747:2:5" -> (tt0903747, 2, 5); a plain id gives (id, null, null) */
    fun splitVideoId(id: String): Triple<String, Int?, Int?> {
        val p = id.split(':')
        if (p.size >= 3) {
            val ep = p.last().toIntOrNull()
            val se = p[p.size - 2].toIntOrNull()
            if (ep != null && se != null) return Triple(p.dropLast(2).joinToString(":"), se, ep)
        }
        return Triple(id, null, null)
    }

    // ------------------------------------------------------------------ what an add-on can do

    fun supports(a: Addon, resource: String, type: String, id: String?): Boolean {
        if (!a.enabled) return false
        return a.manifest.resources.any { r ->
            if (r.name != resource) return@any false
            val types = r.types ?: a.manifest.types
            val prefixes = r.idPrefixes ?: a.manifest.idPrefixes
            (types.isEmpty() || type in types) && (prefixes == null || id.isNullOrEmpty() || prefixes.any { id.startsWith(it) })
        }
    }

    fun typeLabel(type: String): String = when (type) {
        "movie" -> "Movies"
        "series" -> "Series"
        "anime" -> "Anime"
        "tv" -> "TV"
        else -> type.replaceFirstChar { it.uppercase() }
    }

    /** the same catalog offered by two add-ons (for example "Popular" or "Netflix") is shown once */
    fun catalogKey(c: Catalog): String =
        c.type + "|" + c.name.ifBlank { c.id }.lowercase()
            .replace(Regex("\\b(movies?|series|shows?|tv|catalogs?)\\b"), "")
            .replace(Regex("[^a-z0-9]+"), "")

    fun rowTitle(c: Catalog): String {
        val base = c.name.ifBlank { c.id }
        return if (Regex("\\b(movies?|series|shows?|tv)\\b", RegexOption.IGNORE_CASE).containsMatchIn(base)) base
        else base + " " + typeLabel(c.type).lowercase()
    }

    /**
     * Every catalog that can be shown as a plain Home row, in add-on order then catalog order. There is no fixed number of rows:
     * whatever the installed add-ons (Xperience included) list is returned, minus search-only catalogs and duplicates.
     */
    fun browsableCatalogs(addons: List<Addon>, types: Set<String> = setOf("movie", "series")): List<CatalogRef> {
        val seen = HashSet<String>()
        val out = ArrayList<CatalogRef>()
        for (a in addons) {
            if (!a.enabled) continue
            for (c in a.manifest.catalogs) {
                if (c.type !in types || c.needsExtra) continue
                val ref = CatalogRef(a, c)
                if (seen.add(ref.key)) out.add(ref)
            }
        }
        return out
    }

    fun searchCatalogs(addons: List<Addon>, types: Set<String> = setOf("movie", "series")): List<CatalogRef> {
        val out = ArrayList<CatalogRef>()
        for (a in addons) {
            if (!a.enabled) continue
            for (c in a.manifest.catalogs) if (c.searchable && c.type in types) out.add(CatalogRef(a, c))
        }
        return out
    }

    // ------------------------------------------------------------------ reading answers

    fun parseManifest(j: Any?): AddonManifest? {
        val id = j.at("id").str() ?: return null
        if (j.at("resources") !is List<*>) return null
        val resources = j.at("resources").asArr().mapNotNull { r ->
            when (r) {
                is String -> ResourceDecl(r, null, null)
                is Map<*, *> -> r.at("name").str()?.let { n ->
                    ResourceDecl(n, r.at("types").strList().ifEmpty { null }, r.at("idPrefixes").strList().ifEmpty { null })
                }
                else -> null
            }
        }
        val catalogs = j.at("catalogs").asArr().mapNotNull { c ->
            val type = c.at("type").str() ?: return@mapNotNull null
            val cid = c.at("id").str() ?: return@mapNotNull null
            val required = c.at("extraRequired").strList().toSet()
            val extra = ArrayList<ExtraProp>()
            for (e in c.at("extra").asArr()) {
                when (e) {
                    is String -> extra.add(ExtraProp(e, e in required, emptyList()))
                    is Map<*, *> -> e.at("name").str()?.let { n ->
                        extra.add(ExtraProp(n, (e.at("isRequired").bool() ?: false) || n in required, e.at("options").strList()))
                    }
                }
            }
            for (n in c.at("extraSupported").strList()) if (extra.none { it.name == n }) extra.add(ExtraProp(n, n in required, emptyList()))
            Catalog(type, cid, c.at("name").str() ?: cid, extra)
        }
        val hints = j.at("behaviorHints")
        return AddonManifest(
            id = id,
            name = j.at("name").str() ?: id,
            version = j.at("version").str() ?: "0",
            description = j.at("description").str().orEmpty(),
            logo = j.at("logo").str(),
            resources = resources,
            types = j.at("types").strList(),
            idPrefixes = j.at("idPrefixes").strList().ifEmpty { null },
            catalogs = catalogs,
            p2p = hints.at("p2p").bool() ?: false,
            adult = hints.at("adult").bool() ?: false,
        )
    }

    fun parsePreview(j: Any?, fallbackType: String = "movie"): MetaPreview? {
        val id = j.at("id").str() ?: return null
        val name = j.at("name").str() ?: j.at("title").str() ?: return null
        return MetaPreview(
            id = id,
            type = j.at("type").str() ?: fallbackType,
            name = name,
            poster = j.at("poster").str(),
            background = j.at("background").str() ?: j.at("backdrop").str(),
            logo = j.at("logo").str(),
            description = j.at("description").str() ?: j.at("overview").str(),
            imdbRating = j.at("imdbRating").str(),
            releaseInfo = j.at("releaseInfo").str(),
            year = j.at("year").str(),
            genres = j.at("genres").strList().ifEmpty { j.at("genre").strList() },
            runtime = j.at("runtime").str(),
        )
    }

    fun parseMetas(j: Any?, fallbackType: String): List<MetaPreview> =
        j.at("metas").asArr().mapNotNull { parsePreview(it, fallbackType) }

    fun parseMeta(j: Any?, fallbackType: String): Meta? {
        val m = j.at("meta")
        val preview = parsePreview(m, fallbackType) ?: return null
        val videos = m.at("videos").asArr().mapNotNull { v ->
            val id = v.at("id").str() ?: return@mapNotNull null
            Video(
                id = id,
                title = v.at("title").str() ?: v.at("name").str() ?: id,
                season = v.at("season").int(),
                episode = v.at("episode").int() ?: v.at("number").int(),
                released = v.at("released").str(),
                thumbnail = v.at("thumbnail").str(),
                overview = v.at("overview").str() ?: v.at("description").str(),
            )
        }
        val links = m.at("links").asArr()
        fun linked(category: String) = links.filter { it.at("category").str().equals(category, ignoreCase = true) }.mapNotNull { it.at("name").str() }
        val trailers = ArrayList<Trailer>()
        for (t in m.at("trailers").asArr()) t.at("source").str()?.let { trailers.add(Trailer(it, t.at("type").str() ?: "Trailer")) }
        for (t in m.at("trailerStreams").asArr()) t.at("ytId").str()?.let { trailers.add(Trailer(it, "Trailer")) }
        return Meta(
            preview = preview,
            videos = videos,
            cast = m.at("cast").strList().ifEmpty { linked("Cast") },
            directors = m.at("director").strList().ifEmpty { linked("Directors") },
            writers = m.at("writer").strList().ifEmpty { linked("Writers") },
            trailers = trailers.distinctBy { it.source },
            country = m.at("country").str(),
            awards = m.at("awards").str(),
        )
    }

    fun parseStreams(j: Any?, addon: Addon): List<Stream> =
        j.at("streams").asArr().mapNotNull { s ->
            if (s !is Map<*, *>) return@mapNotNull null
            val url = s.at("url").str()
            val hash = s.at("infoHash").str()
            val yt = s.at("ytId").str()
            val ext = s.at("externalUrl").str()
            if (url == null && hash == null && yt == null && ext == null) return@mapNotNull null
            val hints = s.at("behaviorHints")
            val headers = LinkedHashMap<String, String>()
            for ((k, v) in hints.at("proxyHeaders").at("request").asObj()) v.str()?.let { headers[k] = it }
            val respHeaders = LinkedHashMap<String, String>()
            for ((k, v) in hints.at("proxyHeaders").at("response").asObj()) v.str()?.let { respHeaders[k] = it }
            val subs = s.at("subtitles").asArr().mapNotNull { x ->
                val u = x.at("url").str() ?: return@mapNotNull null
                SubtitleRef(x.at("id").str(), u, x.at("lang").str() ?: "und")
            }
            Stream(
                name = s.at("name").str(), title = s.at("title").str(), description = s.at("description").str(),
                url = url, ytId = yt, infoHash = hash, fileIdx = s.at("fileIdx").int(), externalUrl = ext,
                notWebReady = hints.at("notWebReady").bool() ?: false,
                bingeGroup = hints.at("bingeGroup").str(),
                filename = hints.at("filename").str(),
                videoSize = hints.at("videoSize").long(),
                requestHeaders = headers, subtitles = subs,
                addonId = addon.id, addonName = addon.name, responseHeaders = respHeaders,
            )
        }

    fun parseSubtitles(j: Any?): List<SubtitleRef> =
        j.at("subtitles").asArr().mapNotNull { x ->
            val u = x.at("url").str() ?: return@mapNotNull null
            SubtitleRef(x.at("id").str(), u, x.at("lang").str() ?: "und")
        }
}
