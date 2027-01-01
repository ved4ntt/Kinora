package app.kinora.data

import app.kinora.core.Addon
import app.kinora.core.AddonManifest
import app.kinora.core.AddonProtocol
import app.kinora.core.CatalogRef
import app.kinora.core.Channel
import app.kinora.core.Json
import app.kinora.core.M3u
import app.kinora.core.Meta
import app.kinora.core.MetaPreview
import app.kinora.core.RankPrefs
import app.kinora.core.Ranked
import app.kinora.core.Stream
import app.kinora.core.StreamRanking
import app.kinora.core.UserData
import app.kinora.core.asArr
import app.kinora.core.at
import app.kinora.core.str
import app.kinora.core.strList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Add-ons that ship with Kinora. Only public links live here: tokens never go into the app (Xperience is served by Kinora's own backend). */
object BuiltIns {
    data class Entry(val url: String, val private: Boolean = false)

    val list = listOf(
        Entry("https://v3-cinemeta.strem.io/manifest.json"),
        Entry(KinoraConfig.XPERIENCE_MANIFEST, private = true),
        Entry("https://94c8cb9f702d-tmdb-addon.baby-beamup.club/manifest.json"),
        Entry("https://7a82163c306e-stremio-netflix-catalog-addon.baby-beamup.club/manifest.json"),
        Entry("https://opensubtitles-v3.strem.io/manifest.json"),
    )
}

/**
 * Everything the screens need: add-ons, catalogs, search, details, sources, the library and watch history, and the cloud sync of those.
 * Add-on calls never throw: a slow or broken add-on simply contributes nothing.
 */
class KinoraRepository(private val svc: PlatformServices, val supabase: SupabaseClient, private val scope: CoroutineScope) {
    private val t = svc.transport
    private val store = svc.store

    private val _addons = MutableStateFlow<List<Addon>>(emptyList())
    val addons: StateFlow<List<Addon>> = _addons

    private val _user = MutableStateFlow(UserData.fromJson(Json.parseOrNull(store.get("userdata"))))
    val user: StateFlow<UserData> = _user

    val profileName = MutableStateFlow(store.get("name").orEmpty())
    val avatar = MutableStateFlow(store.get("avatar")?.toIntOrNull() ?: 0)

    /** watch later: kept on this device, newest first */
    val later = MutableStateFlow(store.get("later").orEmpty().split('\n').mapNotNull { l -> l.split('\t').takeIf { it.size == 4 }?.let { MetaPreview(it[1], it[0], it[2], poster = it[3].ifEmpty { null }) } })

    fun toggleLater(m: MetaPreview) {
        later.value = if (later.value.any { it.key == m.key }) later.value.filter { it.key != m.key } else listOf(m) + later.value
        store.put("later", later.value.joinToString("\n") { "${it.type}\t${it.id}\t${it.name}\t${it.poster.orEmpty()}" })
    }

    /** Settings > Home: rows switched off, and how big posters are */
    val hiddenRows = MutableStateFlow(store.get("hiddenRows").orEmpty().split('\n').filter { it.isNotEmpty() }.toSet())
    val posterScale = MutableStateFlow(store.get("posterScale")?.toFloatOrNull()?.coerceAtLeast(1f) ?: 1f)

    fun rowKey(ref: CatalogRef) = ref.addon.url + "|" + ref.catalog.type + "|" + ref.catalog.id

    fun showRow(key: String, show: Boolean) {
        hiddenRows.value = if (show) hiddenRows.value - key else hiddenRows.value + key
        store.put("hiddenRows", hiddenRows.value.joinToString("\n"))
    }

    fun setPosterScale(v: Float) {
        posterScale.value = v
        store.put("posterScale", v.toString())
    }

    private val catalogCache = HashMap<String, Pair<Long, List<MetaPreview>>>()
    private val metaCache = HashMap<String, Meta>()

    // ------------------------------------------------------------------ add-ons

    private fun userAddonUrls(): List<String> =
        (Json.parseOrNull(store.get("addons")).strList() + _user.value.addons).distinct()
            .filter { u -> BuiltIns.list.none { it.url == u } }

    private fun isPrivate(url: String) = url.startsWith(KinoraConfig.SUPABASE_URL)

    private suspend fun headersFor(addon: Addon?): Map<String, String> {
        if (addon == null || !addon.private) return emptyMap()
        val token = supabase.accessToken() ?: return emptyMap()
        return mapOf("Authorization" to "Bearer $token", "apikey" to KinoraConfig.SUPABASE_KEY)
    }

    private fun cachedAddon(url: String, builtIn: Boolean, private: Boolean): Addon? {
        val m = AddonProtocol.parseManifest(Json.parseOrNull(store.get("man:$url"))) ?: return null
        return Addon(url, m, enabled = true, builtIn = builtIn, private = private)
    }

    /** the private sources kept on Kinora's server (CNCVerse, HdHub, PenguPlay, AIOMetadata ...): only their names come to the device, never their links */
    private suspend fun privateSourceUrls(): List<String> {
        val probe = Addon(KinoraConfig.SUPABASE_URL, AddonManifest("s", "s", "", "", null, emptyList(), emptyList(), null, emptyList(), false, false), private = true)
        val ids: List<String> = try {
            val r = t.request("GET", "${KinoraConfig.SUPABASE_URL}/functions/v1/sources/index.json", headersFor(probe), null, 12_000)
            if (r.ok) Json.parseOrNull(r.body).at("sources").asArr().mapNotNull { it.at("id").str() }.also { store.put("srcidx", Json.stringify(it)) }
            else Json.parseOrNull(store.get("srcidx")).strList()
        } catch (e: Exception) { Json.parseOrNull(store.get("srcidx")).strList() }
        return ids.map { "${KinoraConfig.SUPABASE_URL}/functions/v1/sources/$it/manifest.json" }
    }

    /** shows the add-ons from the last run at once, then refreshes every manifest in parallel */
    suspend fun loadAddons() {
        val signedIn = supabase.session.value != null
        val builtIn = BuiltIns.list.filter { signedIn || !it.private }.map { Triple(it.url, true, it.private) }
        val sources = if (signedIn) privateSourceUrls().map { Triple(it, true, true) } else emptyList()
        // private stream sources go right after Cinemeta and Xperience, in front of every other source
        val wanted = builtIn.take(2) + sources + builtIn.drop(2) + userAddonUrls().map { Triple(it, false, isPrivate(it)) }
        _addons.value = wanted.mapNotNull { (u, b, p) -> cachedAddon(u, b, p) }
        coroutineScope {
            wanted.map { (u, b, p) ->
                async {
                    val probe = Addon(u, AddonManifest(u, u, "", "", null, emptyList(), emptyList(), null, emptyList(), false, false), builtIn = b, private = p)
                    val r = try { withTimeoutOrNull(15_000) { t.request("GET", u, headersFor(probe), null, 12_000) } } catch (e: Exception) { null }
                    val m = if (r != null && r.ok) AddonProtocol.parseManifest(Json.parseOrNull(r.body)) else null
                    if (m != null) {
                        store.put("man:$u", r!!.body)
                        val a = Addon(u, m, builtIn = b, private = p)
                        _addons.update { list -> if (list.any { it.url == u }) list.map { if (it.url == u) a else it } else list + a }
                    }
                }
            }.awaitAll()
        }
        val order = wanted.map { it.first }
        _addons.update { list -> list.sortedBy { order.indexOf(it.url) } }
    }

    /** throws IllegalArgumentException with a message fit for the user when the link is not an add-on */
    suspend fun installAddon(raw: String) {
        val url = AddonProtocol.normalizeAddonUrl(raw)
        val r = try { t.request("GET", url, emptyMap(), null, 15_000) } catch (e: Exception) { throw IllegalArgumentException("Could not reach that link") }
        val m = if (r.ok) AddonProtocol.parseManifest(Json.parseOrNull(r.body)) else null
        requireNotNull(m) { "That link is not a Kinora/Stremio add-on" }
        store.put("man:$url", r.body)
        store.put("addons", Json.stringify((userAddonUrls() + url).distinct()))
        _user.update { it.copy(addons = (it.addons + url).distinct()) }
        persistUser()
        _addons.update { list -> list.filter { it.url != url } + Addon(url, m) }
    }

    fun removeAddon(url: String) {
        store.put("addons", Json.stringify(userAddonUrls() - url))
        _user.update { it.copy(addons = it.addons - url) }
        persistUser()
        _addons.update { list -> list.filter { it.url != url || it.builtIn } }
    }

    // ------------------------------------------------------------------ browsing

    private suspend fun json(addon: Addon, resource: String, type: String, id: String, extra: Map<String, String> = emptyMap(), timeout: Long = 15_000): Any? {
        val url = AddonProtocol.resourceUrl(addon.base, resource, type, id, extra)
        val h = headersFor(addon)
        repeat(2) { attempt ->
            val r = try { withTimeoutOrNull(timeout + 2_000) { t.request("GET", url, h, null, timeout) } } catch (e: Exception) { null }
            if (r != null) return if (r.ok) Json.parseOrNull(r.body) else null
            if (attempt == 0) delay(400)
        }
        return null
    }

    fun homeRows(): List<CatalogRef> = AddonProtocol.browsableCatalogs(_addons.value)

    private fun diskKey(ref: CatalogRef) = "cat:" + (ref.addon.url + "|" + ref.catalog.type + "|" + ref.catalog.id).hashCode()

    /** what this row showed last time, available instantly; the screen then refreshes it */
    fun cachedCatalog(ref: CatalogRef): List<MetaPreview>? {
        catalogCache["${ref.addon.url}|${ref.catalog.id}|${ref.catalog.type}|0|null"]?.let { return it.second }
        val j = Json.parseOrNull(store.get(diskKey(ref))) ?: return null
        return j.asArr().mapNotNull { AddonProtocol.parsePreview(it, ref.catalog.type) }.ifEmpty { null }
    }

    private fun saveCatalog(ref: CatalogRef, items: List<MetaPreview>) {
        // only the rows at the top of Home are kept between runs (they are what is seen first)
        val idx = homeRows().indexOfFirst { it.addon.url == ref.addon.url && it.catalog.id == ref.catalog.id && it.catalog.type == ref.catalog.type }
        if (idx !in 0..11) return
        store.put(diskKey(ref), Json.stringify(items.take(24).map {
            mapOf("id" to it.id, "type" to it.type, "name" to it.name, "poster" to it.poster, "background" to it.background, "logo" to it.logo,
                "description" to it.description, "imdbRating" to it.imdbRating, "releaseInfo" to it.releaseInfo, "year" to it.year, "genres" to it.genres, "runtime" to it.runtime)
        }))
    }

    /** Opening the app: add-ons, the first rows and the banner titles load together, so Home is full the moment it appears. Returns image links to warm up. */
    suspend fun preloadHome(rows: Int = 8): List<String> {
        loadAddons()
        val lists = coroutineScope { homeRows().take(rows).map { r -> async { catalog(r) } }.awaitAll() }
        return lists.flatten().flatMap { listOfNotNull(it.background, it.poster) }.distinct().take(28)
    }

    suspend fun catalog(ref: CatalogRef, skip: Int = 0, genre: String? = null): List<MetaPreview> {
        val key = "${ref.addon.url}|${ref.catalog.id}|${ref.catalog.type}|$skip|$genre"
        val hit = catalogCache[key]
        val now = svc.nowMs()
        if (hit != null && now - hit.first < 300_000) return hit.second
        val extra = LinkedHashMap<String, String>()
        if (genre != null) extra["genre"] = genre
        if (skip > 0) extra["skip"] = skip.toString()
        val items = AddonProtocol.parseMetas(json(ref.addon, "catalog", ref.catalog.type, ref.catalog.id, extra), ref.catalog.type)
        if (items.isNotEmpty()) catalogCache[key] = now to items
        if (items.isNotEmpty() && skip == 0 && genre == null) saveCatalog(ref, items)
        return items
    }

    suspend fun searchIn(ref: CatalogRef, q: String): List<MetaPreview> =
        AddonProtocol.parseMetas(json(ref.addon, "catalog", ref.catalog.type, ref.catalog.id, mapOf("search" to q), 8_000), ref.catalog.type)

    suspend fun search(query: String): List<MetaPreview> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val found = coroutineScope {
            AddonProtocol.searchCatalogs(_addons.value).map { ref ->
                async { AddonProtocol.parseMetas(json(ref.addon, "catalog", ref.catalog.type, ref.catalog.id, mapOf("search" to q), 12_000), ref.catalog.type) }
            }.awaitAll()
        }
        return found.flatten().distinctBy { it.key }
    }

    private val channelCache = HashMap<String, List<Channel>>()

    /** the country the Live TV page opens with */
    var liveCountry: String
        get() = store.get("livecountry") ?: "in"
        set(v) { store.put("livecountry", v) }

    /** the channels of one country (public iptv-org playlists); empty when the list cannot be loaded */
    suspend fun channels(country: String): List<Channel> {
        channelCache[country]?.let { return it }
        val r = try { t.request("GET", M3u.playlistUrl(country), emptyMap(), null, 25_000) } catch (e: Exception) { return emptyList() }
        if (!r.ok) return emptyList()
        return M3u.parse(r.body).also { if (it.isNotEmpty()) channelCache[country] = it }
    }

    private val searchCache = HashMap<String, List<MetaPreview>>()

    /**
     * Search that shows results as they arrive: every search catalog is asked at the same time and each answer is added to the list at once
     * (best name matches first), so the first results appear in a fraction of a second and the slower sources fill in behind them.
     */
    fun searchFlow(query: String): Flow<List<MetaPreview>> = channelFlow {
        val q = query.trim()
        if (q.length < 2) { send(emptyList()); return@channelFlow }
        searchCache[q.lowercase()]?.let { send(it); return@channelFlow }
        val acc = ArrayList<MetaPreview>()
        val lock = Mutex()
        val low = q.lowercase()
        fun score(m: MetaPreview): Int { val n = m.name.lowercase(); return if (n == low) 3 else if (n.startsWith(low)) 2 else if (n.contains(low)) 1 else 0 }
        val jobs = AddonProtocol.searchCatalogs(_addons.value).take(10).map { ref ->
            launch {
                val items = AddonProtocol.parseMetas(json(ref.addon, "catalog", ref.catalog.type, ref.catalog.id, mapOf("search" to q), 8_000), ref.catalog.type)
                if (items.isNotEmpty()) lock.withLock {
                    for (i in items) if (acc.none { it.key == i.key }) acc.add(i)
                    send(acc.sortedByDescending { score(it) }) // a stable sort: same score keeps the order of arrival
                }
            }
        }
        jobs.forEach { it.join() }
        searchCache[low] = acc.sortedByDescending { score(it) }
    }

    suspend fun meta(type: String, id: String): Meta? {
        metaCache["$type|$id"]?.let { return it }
        for (a in _addons.value.filter { AddonProtocol.supports(it, "meta", type, id) }) {
            val m = AddonProtocol.parseMeta(json(a, "meta", type, id), type)
            if (m != null) { metaCache["$type|$id"] = m; return m }
        }
        return null
    }

    /** intro, recap and credits timings from IntroDB (reading needs no key): name, start ms, end ms */
    suspend fun segments(videoId: String): List<Triple<String, Long, Long>> {
        val p = videoId.split(":")
        if (p.size != 3 || !p[0].startsWith("tt")) return emptyList()
        val r = try { t.request("GET", "https://api.introdb.app/segments?imdb_id=${p[0]}&season=${p[1]}&episode=${p[2]}", emptyMap(), null, 8_000) } catch (e: Exception) { return emptyList() }
        if (!r.ok) return emptyList()
        val j = Json.parseOrNull(r.body)
        return listOf("intro", "recap", "outro").mapNotNull { n ->
            val a = (j.at(n).at("start_sec") as? Number)?.toDouble() ?: return@mapNotNull null
            val b = (j.at(n).at("end_sec") as? Number)?.toDouble() ?: return@mapNotNull null
            Triple(n, (a * 1000).toLong(), (b * 1000).toLong())
        }
    }

    /** sources arrive one add-on at a time; each emission is everything found so far */
    fun streams(type: String, videoId: String): Flow<List<Stream>> = channelFlow {
        val acc = ArrayList<Stream>()
        val lock = Mutex()
        for (a in _addons.value.filter { AddonProtocol.supports(it, "stream", type, videoId) }) {
            launch {
                val found = AddonProtocol.parseStreams(withTimeoutOrNull(28_000) { json(a, "stream", type, videoId, timeout = 26_000) }, a)
                if (found.isNotEmpty()) lock.withLock { acc.addAll(found); send(acc.toList()) }
            }
        }
    }

    fun rank(streams: List<Stream>, prefs: RankPrefs, netMbps: Double?): List<Ranked> =
        StreamRanking.rank(streams, prefs.copy(addonOrder = prefs.addonOrder.ifEmpty { _addons.value.map { it.id } }), svc.deviceCaps(netMbps))

    // ------------------------------------------------------------------ library, history, sync

    private val tmdb by lazy { TmdbClient(t) }

    /** cast with photos (TMDB); empty when it cannot be found */
    suspend fun cast(m: MetaPreview): List<TmdbClient.Person> = tmdb.cast(m.id, m.type)

    /** download speed in Mbit/s (last measurement is kept between runs); the ranking uses it so it does not pick a source the connection cannot sustain */
    val netMbps = MutableStateFlow(store.get("net")?.toDoubleOrNull())

    suspend fun measureNet() {
        try {
            val t0 = svc.nowMs()
            val r = t.request("GET", "https://speed.cloudflare.com/__down?bytes=3000000", emptyMap(), null, 12_000)
            val secs = (svc.nowMs() - t0) / 1000.0
            if (r.ok && secs > 0.05 && r.body.length > 500_000) {
                val mbps = r.body.length * 8.0 / 1e6 / secs * 0.8 // 20% under what the test saw: real streams never get the whole line
                netMbps.value = mbps
                store.put("net", mbps.toString())
            }
        } catch (e: Exception) { /* keep the last known value */ }
    }

    /** short biography from Wikipedia */
    suspend fun bio(name: String): String {
        val r = try { t.request("GET", "https://en.wikipedia.org/api/rest_v1/page/summary/" + name.trim().replace(" ", "_"), emptyMap(), null, 8_000) } catch (e: Exception) { null }
        val j = if (r != null && r.ok) Json.parseOrNull(r.body) else null
        return j.at("extract").str()?.takeIf { j.at("type").str() != "disambiguation" } ?: "No biography found."
    }

    suspend fun about(name: String): String = tmdb.about(name)

    fun libraryKey(m: MetaPreview) = m.type + m.id

    fun toggleLibrary(m: MetaPreview) {
        val item = mapOf("type" to m.type, "id" to m.id, "name" to m.name, "poster" to m.poster, "background" to m.background, "imdbRating" to m.imdbRating, "year" to (m.year ?: m.releaseInfo))
        _user.update { it.toggleLibrary(libraryKey(m), item, svc.nowMs()) }
        persistUser()
    }

    fun setReaction(m: MetaPreview, reaction: String?) {
        _user.update { u -> u.copy(st = if (reaction == null) u.st - libraryKey(m) else u.st + (libraryKey(m) to reaction)) }
        persistUser()
    }

    fun markEpisode(videoId: String, watched: Boolean) {
        _user.update { u -> u.copy(ew = if (watched) u.ew + (videoId to 1L) else u.ew - videoId) }
        persistUser()
    }

    /** same record the website writes: key = episode id for series, title id for films */
    fun saveProgress(m: MetaPreview, videoId: String?, positionMs: Long, durationMs: Long) {
        if (durationMs <= 0 || positionMs < 0 || m.type == "tv") return
        val entry = mapOf("type" to m.type, "id" to m.id, "vid" to videoId, "name" to m.name, "poster" to m.poster, "label" to "",
            "t" to positionMs / 1000.0, "d" to durationMs / 1000.0)
        _user.update { it.withProgress(videoId ?: m.id, entry, svc.nowMs()) }
        persistUser(push = false)
        pushSoon()
    }

    /** takes a title off Continue watching everywhere: the dated marker stops another device bringing it back */
    fun removeFromContinue(id: String) {
        val now = svc.nowMs()
        _user.update { u -> u.prog.filterValues { it["id"] == id }.keys.fold(u) { acc, key -> acc.removeProgress(key, now) } }
        persistUser()
    }

    private fun persistUser(push: Boolean = true) {
        store.put("userdata", Json.stringify(_user.value.toJson()))
        if (push) pushSoon()
    }

    private var pushJob: Job? = null
    private fun pushSoon() {
        if (supabase.session.value == null) return
        pushJob?.cancel()
        pushJob = scope.launch { delay(3_000); pushNow() }
    }

    private var poller: Job? = null

    private suspend fun pushNow() {
        try {
            if (takeInCloud()) supabase.pushProfile(profileName.value, avatar.value, _user.value)
        } catch (e: Exception) { /* offline: the next change retries */ }
    }

    /** Merges progress and library saved elsewhere (another device or the website). False when the account cannot be read. */
    private suspend fun takeInCloud(): Boolean {
        val cloud = supabase.fetchProfile() ?: return false
        val mine = _user.value
        // only the time-stamped lists are merged here, so nothing removed on this device is brought back
        val merged = UserData.merge(mine, cloud.data)
        _user.value = mine.copy(lib = merged.lib, dlib = merged.dlib, prog = merged.prog, dprog = merged.dprog)
        persistUser(push = false)
        return true
    }

    /** pull the account's data, merge it with this device's, keep and upload the result */
    suspend fun sync() {
        if (supabase.session.value == null) return
        // keeps an open app up to date with what is watched on the website or another device
        if (poller == null) poller = scope.launch {
            while (true) { delay(90_000); if (supabase.session.value != null) runCatching { takeInCloud() } }
        }
        val cloud = try { supabase.fetchProfile() } catch (e: Exception) { null } ?: return
        _user.value = UserData.merge(_user.value, cloud.data)
        if (profileName.value.isBlank() && cloud.name.isNotBlank()) { profileName.value = cloud.name; store.put("name", cloud.name) }
        avatar.value = cloud.avatar.also { store.put("avatar", it.toString()) }
        persistUser(push = false)
        pushNow()
    }

    fun setProfile(name: String, avatarIndex: Int) {
        profileName.value = name; avatar.value = avatarIndex
        store.put("name", name); store.put("avatar", avatarIndex.toString())
        pushSoon()
    }

    fun signOut() {
        supabase.signOut()
        _addons.update { l -> l.filter { !it.private } }
    }
}
