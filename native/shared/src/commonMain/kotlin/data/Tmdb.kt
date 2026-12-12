package app.kinora.data

import app.kinora.core.Json
import app.kinora.core.asArr
import app.kinora.core.at
import app.kinora.core.int
import app.kinora.core.str

/** Cast with photos from TMDB (the same public key the website already ships). Add-ons only give names. Failures give an empty list. */
class TmdbClient(private val t: HttpTransport) {
    data class Person(val name: String, val role: String?, val photo: String?)

    private val key = "6754b50af9590cdbe9a1cbfbd8b62889"
    private val cache = HashMap<String, List<Person>>()

    suspend fun cast(imdbId: String, type: String): List<Person> {
        if (!imdbId.startsWith("tt")) return emptyList()
        cache["$type|$imdbId"]?.let { return it }
        return try {
            val found = Json.parseOrNull(t.get("https://api.themoviedb.org/3/find/$imdbId?external_source=imdb_id&api_key=$key").body)
            val isSeries = type == "series"
            val id = found.at(if (isSeries) "tv_results" else "movie_results").asArr().firstOrNull().at("id").int() ?: return emptyList()
            val credits = Json.parseOrNull(t.get("https://api.themoviedb.org/3/${if (isSeries) "tv" else "movie"}/$id/credits?api_key=$key").body)
            credits.at("cast").asArr().mapNotNull { c ->
                val n = c.at("name").str() ?: return@mapNotNull null
                Person(n, c.at("character").str()?.takeIf { it.isNotBlank() }, c.at("profile_path").str()?.let { "https://image.tmdb.org/t/p/w185$it" })
            }.take(24).also { cache["$type|$imdbId"] = it }
        } catch (e: Exception) { emptyList() }
    }
}
