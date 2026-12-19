package app.kinora.core

/*
 * Unit tests for the pure core. No test framework needed, so they run with nothing but the Kotlin compiler:
 *   kotlinc <all .kt files of native/shared/src/commonMain/kotlin/core> native/tools/CoreTests.kt -include-runtime -d coretests.jar && java -jar coretests.jar
 * (native/tools/run_core_tests.sh does exactly that.) CI runs them before building the apps.
 */

private var failures = 0
private var passed = 0

private fun check(name: String, ok: Boolean, detail: () -> String = { "" }) {
    if (ok) passed++ else { failures++; println("FAIL  $name  ${detail()}") }
}

private fun <T> eq(name: String, actual: T, expected: T) = check(name, actual == expected) { "expected <$expected> but was <$actual>" }

private val manifestJson = """
{"id":"kinora.xperience","version":"1.2.0","name":"Xperience","description":"streams",
 "resources":["catalog",{"name":"meta","types":["movie","series"],"idPrefixes":["tt"]},{"name":"stream","types":["movie","series"],"idPrefixes":["tt","tmdb:"]}],
 "types":["movie","series"],
 "catalogs":[
  {"type":"movie","id":"netflix.movies","name":"Netflix","extra":[{"name":"skip"}]},
  {"type":"series","id":"netflix.series","name":"Netflix","extra":[{"name":"genre","options":["Drama","Comedy"]},{"name":"skip"}]},
  {"type":"movie","id":"top","name":"Top Movies"},
  {"type":"movie","id":"search","name":"Search","extra":[{"name":"search","isRequired":true}]},
  {"type":"movie","id":"legacy","name":"Legacy","extraSupported":["genre"],"extraRequired":["genre"]},
  {"type":"tv","id":"live","name":"Live"}
 ],"behaviorHints":{"p2p":false,"configurable":true}}
"""

private fun addon(json: String = manifestJson, enabled: Boolean = true) =
    Addon("https://proj.supabase.co/functions/v1/xperience/manifest.json", AddonProtocol.parseManifest(Json.parse(json))!!, enabled, builtIn = true, private = true)

private fun stream(name: String, url: String? = "https://cdn.example/v.mkv", hash: String? = null, addon: String = "a1", size: Long? = null) =
    Stream(name, null, null, url, null, hash, null, null, false, null, null, size, emptyMap(), emptyList(), addon, "A")

fun main() {
    jsonTests(); mimeTests(); m3uTests(); protocolTests(); streamTests(); policyTests(); urlTests(); subtitleTests(); syncTests(); authTests()
    println("core tests: $passed passed, $failures failed")
    if (failures > 0) kotlin.system.exitProcess(1)
}

private fun jsonTests() {
    val j = Json.parse("""{"a":1,"b":[true,null,2.5,"x\u00e9\n"],"c":{"d":"\ud83d\ude00"},"big":12345678901,"e":-3e2}""")
    eq("json int", j.at("a").int(), 1)
    eq("json big", j.at("big").long(), 12345678901L)
    eq("json exp", j.at("e").dbl(), -300.0)
    eq("json string escapes", j.at("b").at(3).str(), "x\u00e9\n")
    eq("json surrogate pair", j.at("c").at("d").str(), "\uD83D\uDE00")
    eq("json null", j.at("b").at(1), null)
    val again = Json.parse(Json.stringify(j))
    eq("json round trip", Json.stringify(again), Json.stringify(j))
    eq("json missing is null", j.at("nope").str(), null)
    eq("json wrong type is null", j.at("a").asObj().size, 0)
    for (bad in listOf("{", "[1,", "{\"a\" 1}", "nul", "\"abc", "[1] x", "")) {
        check("json rejects <$bad>", try { Json.parse(bad); false } catch (e: JsonException) { true })
    }
    eq("json BOM tolerated", Json.parse("\uFEFF{\"a\":1}").at("a").int(), 1)
}

private fun protocolTests() {
    eq("encode id", AddonProtocol.encodeUriComponent("tt0903747:1:2"), "tt0903747%3A1%3A2")
    eq("encode utf8", AddonProtocol.encodeUriComponent("a b&c/\u00e9"), "a%20b%26c%2F%C3%A9")
    eq("encode keeps unreserved", AddonProtocol.encodeUriComponent("A-z_0.9!~*'()"), "A-z_0.9!~*'()")
    eq("decode", AddonProtocol.decodeUriComponent("a%20b%26c%2F%C3%A9"), "a b&c/\u00e9")
    eq("decode at end", AddonProtocol.decodeUriComponent("x%41"), "xA")
    eq("normalize stremio://", AddonProtocol.normalizeAddonUrl("stremio://x.com/abc"), "https://x.com/abc/manifest.json")
    eq("normalize keeps manifest", AddonProtocol.normalizeAddonUrl(" https://x.com/m/manifest.json "), "https://x.com/m/manifest.json")
    check("normalize rejects words", try { AddonProtocol.normalizeAddonUrl("cinemeta"); false } catch (e: IllegalArgumentException) { true })
    eq("base", AddonProtocol.baseOf("https://x.com/a/manifest.json?x=1"), "https://x.com/a")
    eq("resource url", AddonProtocol.resourceUrl("https://x.com/a", "catalog", "movie", "top", linkedMapOf("genre" to "Action", "skip" to "20")),
        "https://x.com/a/catalog/movie/top/genre=Action&skip=20.json")
    eq("resource url id", AddonProtocol.resourceUrl("https://x.com/a", "stream", "series", "tt1:2:3"), "https://x.com/a/stream/series/tt1%3A2%3A3.json")
    eq("split id", AddonProtocol.splitVideoId("tt0903747:2:5"), Triple("tt0903747", 2, 5))
    eq("split plain id", AddonProtocol.splitVideoId("tt0111161"), Triple("tt0111161", null, null))
    eq("split tmdb id", AddonProtocol.splitVideoId("tmdb:99:1:2"), Triple("tmdb:99", 1, 2))

    val a = addon()
    eq("manifest name", a.name, "Xperience")
    eq("manifest catalogs", a.manifest.catalogs.size, 6)
    eq("manifest genre options", a.manifest.catalogs[1].genres, listOf("Drama", "Comedy"))
    check("legacy extraRequired", a.manifest.catalogs[4].needsExtra)
    check("supports stream tt", AddonProtocol.supports(a, "stream", "movie", "tt123"))
    check("supports stream tmdb", AddonProtocol.supports(a, "stream", "series", "tmdb:5:1:1"))
    check("no stream for other prefix", !AddonProtocol.supports(a, "stream", "movie", "kitsu:1"))
    check("meta only tt", !AddonProtocol.supports(a, "meta", "movie", "tmdb:1"))
    check("catalog without types", AddonProtocol.supports(a, "catalog", "movie", null))
    check("disabled supports nothing", !AddonProtocol.supports(addon(enabled = false), "stream", "movie", "tt1"))
    check("bad manifest rejected", AddonProtocol.parseManifest(Json.parse("""{"id":"x"}""")) == null)

    // home rows: any number of catalogs, search-only and duplicates removed, order kept, nothing hard-coded
    val other = Addon("https://o.example/manifest.json", AddonProtocol.parseManifest(Json.parse(
        """{"id":"o","name":"O","resources":["catalog"],"types":["movie"],"catalogs":[{"type":"movie","id":"nf","name":"Netflix movies"},{"type":"movie","id":"new","name":"New"}]}"""))!!)
    val rows = AddonProtocol.browsableCatalogs(listOf(a, other))
    eq("row ids", rows.map { it.catalog.id }, listOf("netflix.movies", "netflix.series", "top", "new"))
    eq("row titles", rows.map { it.title }, listOf("Netflix movies", "Netflix series", "Top Movies", "New movies"))
    eq("search catalogs", AddonProtocol.searchCatalogs(listOf(a)).map { it.catalog.id }, listOf("search"))
    val many = (1..60).joinToString(",") { """{"type":"movie","id":"c$it","name":"Row $it"}""" }
    val big = Addon("u", AddonProtocol.parseManifest(Json.parse("""{"id":"big","resources":["catalog"],"types":["movie"],"catalogs":[$many]}"""))!!)
    eq("no row limit", AddonProtocol.browsableCatalogs(listOf(big)).size, 60)

    val meta = AddonProtocol.parseMeta(Json.parse("""{"meta":{"id":"tt1","type":"series","name":"Show","genres":["Drama"],"imdbRating":8.4,
      "cast":["A","B"],"links":[{"name":"Dir","category":"Directors"}],"trailers":[{"source":"abc","type":"Trailer"}],
      "videos":[{"id":"tt1:1:2","title":"Two","season":1,"episode":2},{"id":"tt1:1:1","name":"One","season":1,"episode":1},{"id":"tt1:0:1","season":0,"episode":1}]}}"""), "series")!!
    eq("meta rating from number", meta.preview.imdbRating, "8.4")
    eq("meta directors from links", meta.directors, listOf("Dir"))
    eq("meta seasons skip specials", meta.seasons, listOf(1))
    eq("meta episodes sorted", meta.episodes(1).map { it.title }, listOf("One", "Two"))
    check("meta is series", meta.isSeries)
    val st = AddonProtocol.parseStreams(Json.parse("""{"streams":[{"name":"X","url":"https://h/v.mkv","behaviorHints":{"proxyHeaders":{"request":{"Referer":"https://r/"}},"videoSize":123,"notWebReady":true},
      "subtitles":[{"url":"https://s/a.srt","lang":"eng"}]},{"title":"nothing"},{"infoHash":"abcd","fileIdx":2}]}"""), a)
    eq("streams parsed, empty skipped", st.size, 2)
    eq("stream headers", st[0].requestHeaders, mapOf("Referer" to "https://r/"))
    eq("stream size", st[0].videoSize, 123L)
    check("stream not web ready", st[0].notWebReady)
    check("torrent stream", st[1].isTorrent)
    eq("stream addon id", st[0].addonId, "kinora.xperience")
}

private fun streamTests() {
    val i = StreamRanking.analyze(stream("4KHDHub", url = "https://c/v.mkv").copy(title = "Movie.2160p.WEB-DL.DV.HEVC.DDP5.1.Atmos.10bit \uD83D\uDCBE 14.2 GB \uD83D\uDC64 87"))
    eq("height", i.height, 2160); eq("codec", i.codec, Codec.HEVC); eq("hdr", i.hdr, Hdr.DOLBY_VISION); check("10 bit", i.tenBit)
    eq("audio", i.audio, setOf(AudioFormat.ATMOS, AudioFormat.EAC3)); eq("size", i.sizeBytes, 14_200_000_000L); eq("seeders", i.seeders, 87)
    eq("source", i.source, "WEB-DL"); eq("host", i.host, "c")
    check("not cam", !i.cam)
    check("HDTS is cam", StreamRanking.analyze(stream("Movie.1080p.HDTS.x264")).cam)
    check("CAMRip is cam", StreamRanking.analyze(stream("Movie CAMRip 720p")).cam)
    check(".ts container is not cam", !StreamRanking.analyze(stream("Movie.1080p.WEB-DL.x264.ts")).cam)
    check("sample", StreamRanking.analyze(stream("Movie.sample.mkv")).sample)
    eq("4k word", StreamRanking.analyze(stream("Movie 4K HDR")).height, 2160)
    eq("hdr10+", StreamRanking.analyze(stream("1080p HDR10+")).hdr, Hdr.HDR10_PLUS)
    eq("dts-hd", StreamRanking.analyze(stream("1080p BluRay DTS-HD MA 7.1")).audio, setOf(AudioFormat.DTS_HD))
    eq("dd5.1", StreamRanking.analyze(stream("1080p DD5.1")).audio, setOf(AudioFormat.AC3))
    eq("languages", StreamRanking.analyze(stream("1080p Hindi English Multi Audio")).languages, setOf("en", "hi", "multi"))
    eq("MB size", StreamRanking.analyze(stream("720p 700 MB")).sizeBytes, 700_000_000L)
    eq("torrent kind", StreamRanking.analyze(stream("x", url = null, hash = "ab")).kind, SourceKind.TORRENT)

    val android = DeviceCaps(engines = listOf(Engine.MEDIA3, Engine.LIBVLC), hevc = true, tenBit = true, hdr10 = true, dolbyVision = false, av1 = false)
    val windows = DeviceCaps(engines = listOf(Engine.MPV), hdr10 = true, dolbyVision = true, av1 = true)
    val web = DeviceCaps(engines = listOf(Engine.HTML5), hevc = false, tenBit = false)

    val dts = StreamRanking.analyze(stream("Movie.1080p.BluRay.x264.DTS-HD"))
    eq("DTS goes to the fallback engine first", StreamRanking.engineChain(dts, android), listOf(Engine.LIBVLC, Engine.MEDIA3))
    val hevc4k = StreamRanking.analyze(stream("Movie.2160p.HEVC.10bit.DV"))
    eq("4K DV keeps hardware engine first", StreamRanking.engineChain(hevc4k, android), listOf(Engine.MEDIA3, Engine.LIBVLC))
    eq("windows plays everything with mpv", StreamRanking.engineChain(hevc4k, windows), listOf(Engine.MPV))
    eq("web cannot play HEVC", StreamRanking.engineChain(hevc4k, web), emptyList())
    eq("web plays AVC", StreamRanking.engineChain(StreamRanking.analyze(stream("1080p x264 AAC")), web), listOf(Engine.HTML5))
    eq("torrent needs p2p", StreamRanking.engineChain(StreamRanking.analyze(stream("1080p", url = null, hash = "ab")), android), emptyList())
    eq("torrent with p2p", StreamRanking.engineChain(StreamRanking.analyze(stream("1080p", url = null, hash = "ab")), android.copy(p2p = true)).isNotEmpty(), true)
    eq("av1 without hardware falls back to software", StreamRanking.engineChain(StreamRanking.analyze(stream("1080p AV1")), android), listOf(Engine.LIBVLC))

    val list = listOf(
        stream("Movie.2160p.WEB-DL.DV.HEVC.DDP5.1.Atmos 14.2 GB", size = 14_200_000_000L),
        stream("Movie.1080p.BluRay.x264.DTS-HD 6.5 GB", size = 6_500_000_000L),
        stream("Movie.720p.CAM"),
        stream("Movie.1080p 👤 120", url = null, hash = "abc"),
        stream("Movie.480p.WEBRip.x264"),
        stream("Movie.720p.WEB-DL.x264.AAC 2.1 GB", size = 2_100_000_000L),
    )
    val r = StreamRanking.rank(list, RankPrefs(), android)
    check("cam removed", r.none { it.info.cam })
    eq("count after cam removal", r.size, 5)
    check("best is the 1080p BluRay", r[0].info.height == 1080 && r[0].info.source == "BLURAY") { r.joinToString { "${it.info.height}:${it.score}" } }
    check("torrent unplayable and last", !r.last().playable && r.last().info.kind == SourceKind.TORRENT)
    check("480p below floor is not auto picked", StreamRanking.autoPick(r, RankPrefs())!!.info.height >= 720)
    val r4k = StreamRanking.rank(list, RankPrefs(preferredHeight = 2160), android)
    eq("4K first when the user prefers 4K", r4k[0].info.height, 2160)
    val slow = StreamRanking.rank(list, RankPrefs(durationSec = 7200), android.copy(netMbps = 5.0))
    eq("slow connection prefers the 720p that keeps up", slow[0].info.height, 720)
    val prio = StreamRanking.rank(listOf(stream("1080p WEB-DL", addon = "x"), stream("1080p WEB-DL", addon = "trusted")), RankPrefs(addonOrder = listOf("trusted")), android)
    eq("trusted add-on first", prio[0].info.stream.addonId, "trusted")
    val lang = StreamRanking.rank(listOf(stream("1080p WEB-DL English"), stream("1080p WEB-DL Hindi")), RankPrefs(languages = listOf("hi", "en")), android)
    check("preferred language first", lang[0].info.languages.contains("hi"))
    eq("stable for equal scores", StreamRanking.rank(listOf(stream("1080p WEB-DL", addon = "first"), stream("1080p WEB-DL", addon = "second")), RankPrefs(), android).map { it.info.stream.addonId }, listOf("first", "second"))
    check("autoPick of nothing playable is null", StreamRanking.autoPick(StreamRanking.rank(listOf(stream("1080p", url = null, hash = "x")), RankPrefs(), android), RankPrefs()) == null)
}

private fun policyTests() {
    eq("404 gone", PlaybackPolicy.classifyHttp(404), FailureKind.GONE)
    eq("403 refused", PlaybackPolicy.classifyHttp(403), FailureKind.REFUSED)
    eq("416 range", PlaybackPolicy.classifyHttp(416), FailureKind.RANGE)
    eq("200 html", PlaybackPolicy.classifyHttp(200, "text/html; charset=utf-8"), FailureKind.NOT_VIDEO)
    eq("200 video fine", PlaybackPolicy.classifyHttp(200, "video/mp4"), FailureKind.UNKNOWN)
    eq("503 network", PlaybackPolicy.classifyHttp(503), FailureKind.NETWORK)
    eq("exoplayer 403", PlaybackPolicy.classifyMessage("Response code: 403"), FailureKind.REFUSED)
    eq("exoplayer decoder", PlaybackPolicy.classifyMessage("MediaCodecVideoRenderer error, format=hevc"), FailureKind.DECODER)
    eq("audio init", PlaybackPolicy.classifyMessage("Audio sink error: truehd not supported"), FailureKind.AUDIO_UNSUPPORTED)
    eq("timeout", PlaybackPolicy.classifyMessage("Read timed out"), FailureKind.TIMEOUT)
    eq("container", PlaybackPolicy.classifyMessage("Could not read container: malformed"), FailureKind.UNSUPPORTED_FORMAT)
    eq("status wins over text", PlaybackPolicy.classifyMessage("whatever", 410), FailureKind.GONE)

    val p = PlaybackPolicy.Planner(listOf(Engine.MEDIA3, Engine.LIBVLC))
    eq("refused 1", p.next(FailureKind.REFUSED), Recovery.RetryHeaders(HeaderVariant.BROWSER))
    eq("refused 2", p.next(FailureKind.REFUSED), Recovery.RetryHeaders(HeaderVariant.MINIMAL))
    check("refused 3 moves on", p.next(FailureKind.REFUSED) is Recovery.NextSource)
    val q = PlaybackPolicy.Planner(listOf(Engine.MEDIA3, Engine.LIBVLC))
    eq("decoder switches engine", q.next(FailureKind.DECODER), Recovery.SwitchEngine(Engine.LIBVLC))
    check("decoder again moves on", q.next(FailureKind.DECODER) is Recovery.NextSource)
    val t = PlaybackPolicy.Planner(listOf(Engine.MPV))
    eq("timeout retry 1", t.next(FailureKind.TIMEOUT), Recovery.RetrySame(600))
    eq("timeout retry 2", t.next(FailureKind.TIMEOUT), Recovery.RetrySame(1200))
    eq("timeout retry 3", t.next(FailureKind.TIMEOUT), Recovery.RetrySame(1800))
    check("timeout then next source", t.next(FailureKind.TIMEOUT) is Recovery.NextSource)
    check("gone skips at once", PlaybackPolicy.Planner(listOf(Engine.MPV)).next(FailureKind.GONE) is Recovery.NextSource)
    eq("rate limit waits once", PlaybackPolicy.Planner(listOf(Engine.MPV)).let { it.next(FailureKind.RATE_LIMITED) }, Recovery.RetrySame(2500))
    check("deadline grows while bytes flow", PlaybackPolicy.startupDeadlineMs(Platform.ANDROID, true) > PlaybackPolicy.startupDeadlineMs(Platform.ANDROID, false))
}

private fun urlTests() {
    eq("spaces and brackets", StreamUrl.sanitize("https://x.com/a b/[1].mkv"), "https://x.com/a%20b/%5B1%5D.mkv")
    eq("existing escapes kept", StreamUrl.sanitize("https://x.com/a%20b/%41"), "https://x.com/a%20b/%41")
    eq("lone percent", StreamUrl.sanitize("https://x.com/100%"), "https://x.com/100%25")
    eq("accent", StreamUrl.sanitize("https://x.com/caf\u00e9.mkv"), "https://x.com/caf%C3%A9.mkv")
    eq("emoji", StreamUrl.sanitize("https://x.com/\uD83D\uDE00"), "https://x.com/%F0%9F%98%80")
    eq("query kept", StreamUrl.sanitize(" https://x.com/v.mp4?token=a+b&x=1 "), "https://x.com/v.mp4?token=a+b&x=1")
    eq("origin", StreamUrl.origin("https://cdn.example.com:8080/a/b?c"), "https://cdn.example.com:8080")
    eq("original = add-on headers + browser user agent", StreamUrl.headers(HeaderVariant.ORIGINAL, "https://h/v", mapOf("X" to "1")), mapOf("User-Agent" to StreamUrl.BROWSER_UA, "X" to "1"))
    eq("add-on user agent wins", StreamUrl.headers(HeaderVariant.ORIGINAL, "https://h/v", mapOf("user-agent" to "Custom/1"))["user-agent"], "Custom/1")
    check("no second user agent", StreamUrl.headers(HeaderVariant.ORIGINAL, "https://h/v", mapOf("user-agent" to "Custom/1")).keys.count { it.equals("user-agent", true) } == 1)
    val b = StreamUrl.headers(HeaderVariant.BROWSER, "https://h.example/v.mkv", mapOf("referer" to "https://r/"))
    eq("addon header wins over generated", b["referer"], "https://r/"); check("no duplicate referer", b.keys.count { it.equals("referer", true) } == 1)
    check("browser UA", b["User-Agent"]!!.startsWith("Mozilla/5.0"))
    eq("minimal", StreamUrl.headers(HeaderVariant.MINIMAL, "https://h/v", emptyMap()), mapOf("User-Agent" to "Kinora/2"))
}

private fun subtitleTests() {
    eq("eng", Subtitles.normalizeLang("eng"), "en"); eq("pt_BR", Subtitles.normalizeLang("pt_BR"), "pt"); eq("fre", Subtitles.normalizeLang("fre"), "fr")
    eq("name", Subtitles.normalizeLang("English"), "en"); eq("und", Subtitles.normalizeLang(null), "und")
    eq("language name", Subtitles.languageName("deu"), "German"); eq("unknown name", Subtitles.languageName("xx"), "Xx")
    eq("label", Subtitles.trackLabel("en", "Commentary", forced = true), "English (forced, Commentary)")
    eq("sniff vtt", Subtitles.sniff("https://x/s", "WEBVTT\n\n00:00"), SubFormat.VTT)
    eq("sniff ass", Subtitles.sniff("https://x/s", "[Script Info]\nTitle: x"), SubFormat.ASS)
    eq("sniff srt", Subtitles.sniff("https://x/s", "1\n00:00:01,000 --> 00:00:02,000\nHi"), SubFormat.SRT)
    eq("sniff by extension", Subtitles.sniff("https://x/s.ass?x=1"), SubFormat.ASS)
    eq("ass prefers libass engines", Subtitles.preferEnginesFor(SubFormat.ASS, listOf(Engine.MEDIA3, Engine.LIBVLC)), listOf(Engine.LIBVLC, Engine.MEDIA3))
    eq("srt keeps order", Subtitles.preferEnginesFor(SubFormat.SRT, listOf(Engine.MEDIA3, Engine.LIBVLC)), listOf(Engine.MEDIA3, Engine.LIBVLC))
}

private fun syncTests() {
    val web = UserData.fromJson(Json.parse("""{"addons":["https://a/manifest.json"],"lib":{"movie|tt1":{"type":"movie","id":"tt1","name":"One","at":100}},
      "dlib":{},"st":{"movie|tt1":"love"},"ew":{"tt2:1:1":1},"prog":{"series|tt2":{"type":"series","id":"tt2","vid":"tt2:1:1","name":"Two","t":120,"d":2400,"at":1000}},
      "dprog":{},"sub":{"lang":"en"},"cfg":{"theme":"dark"},"future":42}"""))
    eq("unknown keys kept", web.other.keys, setOf("cfg", "future"))
    eq("round trip", UserData.fromJson(Json.parse(Json.stringify(web.toJson()))), web)
    eq("progress entry", web.prog["series|tt2"]!!.let { ProgressEntry("series|tt2", it) }.fraction, 0.05f)

    // another device watched further, deleted a library item, and changed a setting
    val cloud = UserData(
        lib = mapOf("movie|tt9" to mapOf("type" to "movie", "id" to "tt9", "at" to 50L)),
        dlib = mapOf("movie|tt1" to 200L),
        prog = mapOf("series|tt2" to mapOf("type" to "series", "id" to "tt2", "vid" to "tt2:1:2", "t" to 300L, "d" to 2400L, "at" to 2000L),
            "movie|tt7" to mapOf("type" to "movie", "id" to "tt7", "t" to 10L, "d" to 100L, "at" to 500L)),
        dprog = mapOf("movie|tt7" to 900L),
        st = mapOf("movie|tt1" to "like", "movie|tt3" to "love"),
        sub = mapOf("lang" to "hi"),
        addons = listOf("https://b/manifest.json"),
    )
    val m = UserData.merge(web, cloud)
    check("deleted on the other device stays deleted", !m.lib.containsKey("movie|tt1"))
    check("new cloud item arrives", m.lib.containsKey("movie|tt9"))
    eq("newer progress wins", m.prog["series|tt2"]!!["vid"], "tt2:1:2")
    check("progress deleted later is not revived", !m.prog.containsKey("movie|tt7"))
    eq("local reaction wins", m.st["movie|tt1"], "love"); eq("cloud-only reaction kept", m.st["movie|tt3"], "love")
    eq("account subtitle choice wins", m.sub["lang"], "hi")
    eq("add-ons are a union", m.addons, listOf("https://a/manifest.json", "https://b/manifest.json"))
    eq("other keys pass through", m.other["future"], 42L)
    eq("merge is stable", UserData.merge(m, cloud), m)

    val t = m.toggleLibrary("movie|tt5", mapOf("type" to "movie", "id" to "tt5"), 3000L)
    check("added", t.inLibrary("movie|tt5")); eq("stamped", t.lib["movie|tt5"]!!["at"], 3000L)
    val u = t.toggleLibrary("movie|tt5", emptyMap(), 4000L)
    check("removed", !u.inLibrary("movie|tt5")); eq("tombstone", u.dlib["movie|tt5"], 4000L)
    check("an older cloud copy does not bring it back", !UserData.merge(u, t).inLibrary("movie|tt5"))
    check("re-adding later works", UserData.merge(u.toggleLibrary("movie|tt5", emptyMap(), 5000L), t).inLibrary("movie|tt5"))

    val cw = UserData(prog = mapOf(
        "movie|a" to mapOf("type" to "movie", "id" to "a", "t" to 100L, "d" to 100L, "at" to 5L),
        "movie|b" to mapOf("type" to "movie", "id" to "b", "t" to 50L, "d" to 100L, "at" to 4L),
        "series|c" to mapOf("type" to "series", "id" to "c", "vid" to "c:1:1", "t" to 99L, "d" to 100L, "at" to 3L),
        "movie|d" to mapOf("type" to "movie", "id" to "d", "t" to 2L, "d" to 100L, "at" to 9L),
    )).continueWatching()
    eq("continue watching", cw.map { it.id }, listOf("b", "c"))
}

private fun authTests() {
    val t = AuthLinks.parseRedirect("app.kinora.next://auth#access_token=a.b.c&refresh_token=r%2F1&expires_in=3600&token_type=bearer", 1000L)!!
    eq("access token", t.accessToken, "a.b.c"); eq("refresh token decoded", t.refreshToken, "r/1"); eq("expiry from expires_in", t.expiresAt, 4600L)
    eq("expires_at wins", AuthLinks.parseRedirect("x://auth#access_token=a&refresh_token=b&expires_at=77&expires_in=5", 1L)!!.expiresAt, 77L)
    check("no tokens", AuthLinks.parseRedirect("x://auth", 0L) == null)
    eq("error text", AuthLinks.redirectError("x://auth#error=access_denied&error_description=User+cancelled+it"), "User cancelled it")
    val claims = AuthLinks.jwtClaims("h.eyJzdWIiOiJ1MSIsImV4cCI6MjAwMDAwMDAwMH0.s")
    eq("jwt sub", claims["sub"].str(), "u1"); eq("jwt exp", claims["exp"].long(), 2000000000L)
    eq("bad jwt", AuthLinks.jwtClaims("nope"), emptyMap())
    eq("iso epoch", Clock.isoUtc(0L), "1970-01-01T00:00:00.000Z")
    eq("iso leap day 2000", Clock.isoUtc(951782400000L), "2000-02-29T00:00:00.000Z")
    eq("iso 2026", Clock.isoUtc(1796762585354L), "2026-12-08T20:43:05.354Z")
    eq("iso end of leap day", Clock.isoUtc(1709251199999L), "2024-02-29T23:59:59.999Z")
    eq("clock long", Clock.clock(3725), "1:02:05"); eq("clock short", Clock.clock(125), "2:05")
    eq("time left", Clock.left(1200.0, 6600.0), "1h 30m left"); eq("time left short", Clock.left(100.0, 800.0), "11m left")
    eq("runtime min", Clock.parseRuntime("148 min"), 8880); eq("runtime h m", Clock.parseRuntime("2h 28m"), 8880); eq("runtime h", Clock.parseRuntime("2h"), 7200)
    eq("runtime spaced", Clock.parseRuntime("1 h 5 min"), 3900); eq("runtime junk", Clock.parseRuntime("unknown"), null); eq("runtime null", Clock.parseRuntime(null), null)
}

private fun mimeTests() {
    eq("type hls", MimeSniff.fromStreamType("HLS"), MediaKind.HLS); eq("type mpd", MimeSniff.fromStreamType("mpd"), MediaKind.DASH); eq("type none", MimeSniff.fromStreamType(null), MediaKind.UNKNOWN)
    eq("ct apple", MimeSniff.fromContentType("application/vnd.apple.mpegurl; charset=utf-8"), MediaKind.HLS)
    eq("ct dash", MimeSniff.fromContentType("application/dash+xml"), MediaKind.DASH)
    eq("ct video", MimeSniff.fromContentType("video/x-matroska"), MediaKind.PROGRESSIVE)
    eq("ct octet", MimeSniff.fromContentType("application/octet-stream"), MediaKind.PROGRESSIVE)
    eq("ct html is not video", MimeSniff.fromContentType("text/html"), MediaKind.UNKNOWN)
    eq("url m3u8", MimeSniff.fromUrl("https://h/a/master.m3u8?t=1"), MediaKind.HLS)
    eq("url m3u8 in query", MimeSniff.fromUrl("https://h/play?file=x.m3u8&sig=1"), MediaKind.HLS)
    eq("url mpd", MimeSniff.fromUrl("https://h/a/manifest.mpd"), MediaKind.DASH)
    eq("url ism", MimeSniff.fromUrl("https://h/a.ism/manifest"), MediaKind.SMOOTH)
    eq("url mkv", MimeSniff.fromUrl("https://h/a/Movie.2160p.mkv"), MediaKind.PROGRESSIVE)
    eq("url unknown", MimeSniff.fromUrl("https://h/stream/abc123"), MediaKind.UNKNOWN)
    eq("body hls", MimeSniff.fromBody("#EXTM3U\n#EXT-X-VERSION:3"), MediaKind.HLS)
    eq("body dash", MimeSniff.fromBody("<?xml version=\"1.0\"?><MPD xmlns=\"urn:mpeg:dash\">"), MediaKind.DASH)
    eq("body binary", MimeSniff.fromBody("\u001A\u0045\u00DF\u00A3"), MediaKind.UNKNOWN)
    eq("add-on stream type wins", MimeSniff.resolve("hls", mapOf("Content-Type" to "video/mp4"), "https://h/x.mp4"), MediaKind.HLS)
    eq("response header override beats the link", MimeSniff.resolve(null, mapOf("content-type" to "application/x-mpegURL"), "https://h/stream/1"), MediaKind.HLS)
    eq("link decides when nothing else does", MimeSniff.resolve(null, emptyMap(), "https://h/a.m3u8"), MediaKind.HLS)
    eq("plain file", MimeSniff.resolve(null, mapOf("Content-Type" to "video/mp4"), "https://h/stream/1"), MediaKind.PROGRESSIVE)
    eq("mime for hls", MimeSniff.mimeFor(MediaKind.HLS), "application/x-mpegURL"); eq("no mime for files", MimeSniff.mimeFor(MediaKind.PROGRESSIVE), null)
    val st = AddonProtocol.parseStreams(Json.parse("""{"streams":[{"url":"https://h/s/1","behaviorHints":{"proxyHeaders":{"response":{"Content-Type":"application/x-mpegURL"}}}}]}"""), addon())
    eq("response headers parsed", st[0].responseHeaders, mapOf("Content-Type" to "application/x-mpegURL"))

    // 428 (seen on real hosts): a browser user agent is what the host dislikes, so the plain one is tried first
    eq("428 is a header problem", PlaybackPolicy.classifyHttp(428), FailureKind.REFUSED)
    val p = PlaybackPolicy.Planner(listOf(Engine.MEDIA3, Engine.LIBVLC))
    eq("428 tries the plain user agent first", p.next(FailureKind.REFUSED, 428), Recovery.RetryHeaders(HeaderVariant.MINIMAL))
    eq("then the browser look", p.next(FailureKind.REFUSED, 403), Recovery.RetryHeaders(HeaderVariant.BROWSER))
    check("then it moves on", p.next(FailureKind.REFUSED, 403) is Recovery.NextSource)
    eq("403 still tries the browser look first", PlaybackPolicy.Planner(listOf(Engine.MPV)).next(FailureKind.REFUSED, 403), Recovery.RetryHeaders(HeaderVariant.BROWSER))

    val mem = HostMemory(null)
    check("nothing known", mem.variantFor("pengu.uk") == null)
    check("records", mem.record("Pengu.UK", HeaderVariant.MINIMAL)); check("same again is no change", !mem.record("pengu.uk", HeaderVariant.MINIMAL))
    eq("remembers", HostMemory(mem.toJson()).variantFor("pengu.uk"), HeaderVariant.MINIMAL)
    check("forgets when the default works again", mem.record("pengu.uk", HeaderVariant.ORIGINAL)); check("gone", mem.variantFor("pengu.uk") == null)
    check("junk json is ignored", HostMemory("not json").variantFor("x") == null)
}

private fun m3uTests() {
    val list = M3u.parse(
        "#EXTM3U\r\n#EXTINF:-1 tvg-id=\"A.in\" tvg-logo=\"https://x/a.png\" group-title=\"News\",Channel A, HD\r\nhttps://h/a.m3u8\r\n" +
            "#EXTINF:-1 tvg-logo=\"\" group-title=\"\",Plain\n#EXTVLCOPT:http-user-agent=Mozilla/5.0\n#EXTVLCOPT:http-referrer=https://r/\nhttp://h/b.m3u8\n" +
            "#EXTINF:-1,No url\n#EXTINF:-1,Dup\nhttps://h/a.m3u8\nrtmp://not/http\n",
    )
    eq("channels", list.map { it.name }, listOf("Channel A, HD", "Plain"))
    eq("logo", list[0].logo, "https://x/a.png"); eq("group", list[0].group, "News"); eq("empty logo is null", list[1].logo, null)
    eq("vlc options become headers", list[1].headers, mapOf("User-Agent" to "Mozilla/5.0", "Referer" to "https://r/"))
    eq("nothing in, nothing out", M3u.parse(""), emptyList())
    eq("playlist link", M3u.playlistUrl("in"), "https://iptv-org.github.io/iptv/countries/in.m3u")
}
