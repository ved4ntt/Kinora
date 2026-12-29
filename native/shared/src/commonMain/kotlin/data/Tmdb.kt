package app.kinora.data

import app.kinora.core.Json
import app.kinora.core.asArr
import app.kinora.core.at
import app.kinora.core.int
import app.kinora.core.str

/** Cast with photos from TMDB (the same public key the website already ships). Add-ons only give names. Failures give an empty list. */
class TmdbClient(private val t: HttpTransport) {
    data class Person(val name: String, val role: String?, val photo: String?)

    // TMDB's read-only access token (the API key of the website is the same account): sent as a header instead of in every link
    private val auth = mapOf("Authorization" to "Bearer eyJhbGciOiJIUzI1NiJ9.eyJhdWQiOiI2NzU0YjUwYWY5NTkwY2RiZTlhMWNiZmJkOGI2Mjg4OSIsIm5iZiI6MTc5MjYzNjAwMi4xNTI5OTk5LCJzdWIiOiI2YWQ5NzQ2MjdlNTU2YWMyYzcwMWU5MTkiLCJzY29wZXMiOlsiYXBpX3JlYWQiXSwidmVyc2lvbiI6MX0.6M9xUsG5GnxSzrFWHwDO-tiNI68EwyeZtnCRHObhp9s")
    private val cache = HashMap<String, List<Person>>()

    /** who they are, from TMDB: birthday, birthplace, best known titles, story */
    suspend fun about(name: String): String = try {
        val hit = Json.parseOrNull(t.get("https://api.themoviedb.org/3/search/person?query=" + name.trim().replace(" ", "%20"), auth).body).at("results").asArr().firstOrNull()
        val p = Json.parseOrNull(t.get("https://api.themoviedb.org/3/person/${hit.at("id").int()}", auth).body)
        listOfNotNull(
            p.at("birthday").str()?.let { "Born $it" + p.at("place_of_birth").str()?.let { w -> " in $w" }.orEmpty() },
            hit.at("known_for").asArr().mapNotNull { it.at("title").str() ?: it.at("name").str() }.joinToString(", ").ifBlank { null }?.let { "Known for: $it" },
            p.at("biography").str()?.ifBlank { null },
        ).joinToString("\n\n").ifBlank { "No details available." }
    } catch (e: Exception) { "No details available." }

    suspend fun cast(imdbId: String, type: String): List<Person> {
        if (!imdbId.startsWith("tt")) return emptyList()
        cache["$type|$imdbId"]?.let { return it }
        return try {
            val found = Json.parseOrNull(t.get("https://api.themoviedb.org/3/find/$imdbId?external_source=imdb_id", auth).body)
            val isSeries = type == "series"
            val id = found.at(if (isSeries) "tv_results" else "movie_results").asArr().firstOrNull().at("id").int() ?: return emptyList()
            val credits = Json.parseOrNull(t.get("https://api.themoviedb.org/3/${if (isSeries) "tv" else "movie"}/$id/credits", auth).body)
            credits.at("cast").asArr().mapNotNull { c ->
                val n = c.at("name").str() ?: return@mapNotNull null
                Person(n, c.at("character").str()?.takeIf { it.isNotBlank() }, c.at("profile_path").str()?.let { "https://image.tmdb.org/t/p/w185$it" })
            }.take(24).also { cache["$type|$imdbId"] = it }
        } catch (e: Exception) { emptyList() }
    }
}
