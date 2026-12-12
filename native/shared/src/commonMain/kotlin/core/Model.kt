package app.kinora.core

/* Data model of the Stremio add-on protocol (the protocol Kinora's add-ons speak) and of Kinora's own library data. */

data class ExtraProp(val name: String, val required: Boolean, val options: List<String>)

data class Catalog(val type: String, val id: String, val name: String, val extra: List<ExtraProp>) {
    /** a catalog with a required extra (for example "search") cannot be shown as a plain row */
    val needsExtra: Boolean get() = extra.any { it.required }
    val searchable: Boolean get() = extra.any { it.name == "search" }
    val pageable: Boolean get() = extra.any { it.name == "skip" }
    val genres: List<String> get() = extra.firstOrNull { it.name == "genre" }?.options.orEmpty()
}

data class ResourceDecl(val name: String, val types: List<String>?, val idPrefixes: List<String>?)

data class AddonManifest(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val logo: String?,
    val resources: List<ResourceDecl>,
    val types: List<String>,
    val idPrefixes: List<String>?,
    val catalogs: List<Catalog>,
    val p2p: Boolean,
    val adult: Boolean,
)

/**
 * An installed add-on. [url] is the manifest link. [builtIn] add-ons ship with Kinora; [private] ones are served by Kinora's own backend
 * (the link carries no secret) and are only available to a signed-in account.
 */
data class Addon(
    val url: String,
    val manifest: AddonManifest,
    val enabled: Boolean = true,
    val builtIn: Boolean = false,
    val private: Boolean = false,
) {
    val base: String get() = AddonProtocol.baseOf(url)
    val id: String get() = manifest.id
    val name: String get() = manifest.name
}

data class MetaPreview(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val description: String? = null,
    val imdbRating: String? = null,
    val releaseInfo: String? = null,
    val year: String? = null,
    val genres: List<String> = emptyList(),
    val runtime: String? = null,
) {
    val key: String get() = "$type|$id"
}

data class Video(
    val id: String,
    val title: String,
    val season: Int?,
    val episode: Int?,
    val released: String?,
    val thumbnail: String?,
    val overview: String?,
)

data class Trailer(val source: String, val type: String)

data class Meta(
    val preview: MetaPreview,
    val videos: List<Video>,
    val cast: List<String>,
    val directors: List<String>,
    val writers: List<String>,
    val trailers: List<Trailer>,
    val country: String?,
    val awards: String?,
) {
    val isSeries: Boolean get() = videos.any { it.season != null && it.episode != null }
    val seasons: List<Int> get() = videos.mapNotNull { it.season }.filter { it > 0 }.distinct().sorted()
    fun episodes(season: Int): List<Video> = videos.filter { it.season == season }.sortedBy { it.episode ?: 0 }
}

data class SubtitleRef(val id: String?, val url: String, val lang: String)

data class Stream(
    val name: String?,
    val title: String?,
    val description: String?,
    val url: String?,
    val ytId: String?,
    val infoHash: String?,
    val fileIdx: Int?,
    val externalUrl: String?,
    val notWebReady: Boolean,
    val bingeGroup: String?,
    val filename: String?,
    val videoSize: Long?,
    val requestHeaders: Map<String, String>,
    val subtitles: List<SubtitleRef>,
    val addonId: String,
    val addonName: String,
    /** behaviorHints.proxyHeaders.response: headers the add-on says the answer should be treated as having (for example a corrected Content-Type) */
    val responseHeaders: Map<String, String> = emptyMap(),
) {
    /** all the text a source puts in a stream, used for quality / codec detection */
    val label: String get() = listOfNotNull(name, title, description, filename).joinToString("\n")
    val isDirect: Boolean get() = !url.isNullOrBlank() && (url.startsWith("http://") || url.startsWith("https://"))
    val isTorrent: Boolean get() = !infoHash.isNullOrBlank() && !isDirect
}

/** One item of the user's library / watch history, kept exactly as the website stores it so both stay in sync. */
data class ProgressEntry(val key: String, val raw: Map<String, Any?>) {
    val type: String get() = raw["type"].str().orEmpty()
    val id: String get() = raw["id"].str().orEmpty()
    val videoId: String? get() = raw["vid"].str()
    val name: String get() = raw["name"].str().orEmpty()
    val poster: String? get() = raw["poster"].str()
    val position: Double get() = raw["t"].dbl() ?: 0.0
    val duration: Double get() = raw["d"].dbl() ?: 0.0
    val at: Long get() = raw["at"].long() ?: 0L
    val fraction: Float get() = if (duration > 0) (position / duration).coerceIn(0.0, 1.0).toFloat() else 0f
}
