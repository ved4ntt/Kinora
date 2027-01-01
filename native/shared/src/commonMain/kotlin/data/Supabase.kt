package app.kinora.data

import app.kinora.core.AuthLinks
import app.kinora.core.AuthTokens
import app.kinora.core.Clock
import app.kinora.core.Json
import app.kinora.core.UserData
import app.kinora.core.at
import app.kinora.core.int
import app.kinora.core.long
import app.kinora.core.str
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class Session(val accessToken: String, val refreshToken: String, val expiresAt: Long, val userId: String, val email: String?)

data class CloudProfile(val name: String, val avatar: Int, val data: UserData)

class AuthException(message: String) : Exception(message)

/**
 * Supabase Auth + the kinora_users row, spoken over plain HTTPS (GoTrue and PostgREST), so there is no extra SDK to license, update or break.
 * The data format is exactly the website's: same table, same JSON.
 */
class SupabaseClient(private val t: HttpTransport, private val store: KeyValueStore, private val nowMs: () -> Long) {
    private val url = KinoraConfig.SUPABASE_URL
    private val key = KinoraConfig.SUPABASE_KEY

    private val _session = MutableStateFlow(loadSession())
    val session: StateFlow<Session?> = _session

    private fun now() = nowMs() / 1000

    private fun loadSession(): Session? {
        val j = Json.parseOrNull(store.get("session")) ?: return null
        val a = j.at("a").str() ?: return null
        val r = j.at("r").str() ?: return null
        return Session(a, r, j.at("e").long() ?: 0L, j.at("u").str() ?: return null, j.at("m").str())
    }

    private fun save(s: Session?) {
        if (s == null) store.remove("session")
        else store.put("session", Json.stringify(mapOf("a" to s.accessToken, "r" to s.refreshToken, "e" to s.expiresAt, "u" to s.userId, "m" to s.email)))
        _session.value = s
    }

    private fun authHeaders(token: String? = null) = buildMap {
        put("apikey", key)
        put("Content-Type", "application/json")
        if (token != null) put("Authorization", "Bearer $token")
    }

    private fun errorText(body: String, fallback: String): String {
        val j = Json.parseOrNull(body)
        return j.at("error_description").str() ?: j.at("msg").str() ?: j.at("message").str() ?: j.at("error").str() ?: fallback
    }

    private fun fromAnswer(body: String): Session? {
        val j = Json.parseOrNull(body)
        val access = j.at("access_token").str() ?: return null
        val refresh = j.at("refresh_token").str() ?: return null
        val exp = j.at("expires_at").long() ?: (now() + (j.at("expires_in").long() ?: 3600L))
        val uid = j.at("user").at("id").str() ?: AuthLinks.jwtClaims(access)["sub"].str() ?: return null
        return Session(access, refresh, exp, uid, j.at("user").at("email").str())
    }

    suspend fun signIn(email: String, password: String): Session {
        val r = t.request("POST", "$url/auth/v1/token?grant_type=password", authHeaders(), Json.stringify(mapOf("email" to email.trim(), "password" to password)))
        if (!r.ok) throw AuthException(errorText(r.body, "Sign-in failed"))
        val s = fromAnswer(r.body) ?: throw AuthException("Sign-in failed")
        save(s)
        return s
    }

    /** returns null when the project asks the user to confirm the e-mail address first */
    suspend fun signUp(email: String, password: String, name: String): Session? {
        val body = Json.stringify(mapOf("email" to email.trim(), "password" to password, "data" to mapOf("name" to name)))
        val r = t.request("POST", "$url/auth/v1/signup", authHeaders(), body)
        if (!r.ok) throw AuthException(errorText(r.body, "Could not create the account"))
        val s = fromAnswer(r.body)
        if (s != null) save(s)
        return s
    }

    fun googleUrl(redirect: String = KinoraConfig.OAUTH_REDIRECT): String {
        // a sign-in reply is only accepted within 10 minutes of starting one here
        store.put("oauthUntil", (now() + 600).toString())
        return "$url/auth/v1/authorize?provider=google&redirect_to=" + app.kinora.core.AddonProtocol.encodeUriComponent(redirect)
    }

    /** called with the link the browser returned to; true when it signed the user in */
    fun completeOAuth(link: String): Boolean {
        if ((store.get("oauthUntil")?.toLongOrNull() ?: 0L) < now()) return false
        val tokens: AuthTokens = AuthLinks.parseRedirect(link, now()) ?: return false
        val claims = AuthLinks.jwtClaims(tokens.accessToken)
        val uid = claims["sub"].str() ?: return false
        save(Session(tokens.accessToken, tokens.refreshToken, tokens.expiresAt ?: claims["exp"].long() ?: (now() + 3600), uid, claims["email"].str()))
        store.remove("oauthUntil")
        return true
    }

    fun signOut() = save(null)

    /** a token that is valid for at least another minute, refreshed when needed; null when signed out */
    suspend fun accessToken(): String? {
        val s = _session.value ?: return null
        if (s.expiresAt - now() > 60) return s.accessToken
        val r = try {
            t.request("POST", "$url/auth/v1/token?grant_type=refresh_token", authHeaders(), Json.stringify(mapOf("refresh_token" to s.refreshToken)))
        } catch (e: Exception) {
            return if (s.expiresAt > now()) s.accessToken else null // offline: keep using a token that has not expired yet
        }
        if (!r.ok) {
            if (r.status == 400 || r.status == 401) save(null) // the refresh token was revoked
            return null
        }
        val n = fromAnswer(r.body) ?: return null
        save(n)
        return n.accessToken
    }

    suspend fun fetchProfile(): CloudProfile? {
        val s = _session.value ?: return null
        val token = accessToken() ?: return null
        val r = t.request("GET", "$url/rest/v1/kinora_users?id=eq.${s.userId}&select=name,avatar,data", authHeaders(token))
        if (!r.ok) return null
        val row = Json.parseOrNull(r.body).at(0) ?: return CloudProfile("", 0, UserData())
        return CloudProfile(row.at("name").str().orEmpty(), row.at("avatar").int() ?: 0, UserData.fromJson(row.at("data")))
    }

    suspend fun pushProfile(name: String, avatar: Int, data: UserData): Boolean {
        val s = _session.value ?: return false
        val token = accessToken() ?: return false
        val row = mapOf("id" to s.userId, "name" to name, "avatar" to avatar, "data" to data.toJson(), "updated_at" to Clock.isoUtc(nowMs()))
        val h = authHeaders(token) + ("Prefer" to "resolution=merge-duplicates,return=minimal")
        return t.request("POST", "$url/rest/v1/kinora_users?on_conflict=id", h, Json.stringify(listOf(row))).ok
    }

    /** GET on one of our edge functions as the signed-in user (ratings, the Xperience proxy ...) */
    suspend fun function(path: String): HttpResult {
        val token = accessToken()
        val h = buildMap {
            put("apikey", key)
            if (token != null) put("Authorization", "Bearer $token")
        }
        return t.request("GET", "$url/functions/v1/$path", h)
    }
}
