package app.kinora.core

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/* Sign-in helpers that need no network: reading the answer of "Sign in with Google" and the account id inside an access token. */

data class AuthTokens(val accessToken: String, val refreshToken: String, val expiresAt: Long?)

object AuthLinks {
    /**
     * After Google sign-in the browser returns to the app with the tokens in the link's fragment:
     * kinora://auth#access_token=...&refresh_token=...&expires_in=3600   (or an error=... instead)
     * Returns null when the link carries no tokens.
     */
    fun parseRedirect(url: String, nowSeconds: Long): AuthTokens? {
        val frag = url.substringAfter('#', "").ifEmpty { url.substringAfter('?', "") }
        if (frag.isEmpty()) return null
        val p = HashMap<String, String>()
        for (pair in frag.split('&')) {
            val k = pair.substringBefore('=')
            if (k.isEmpty()) continue
            p[k] = AddonProtocol.decodeUriComponent(pair.substringAfter('=', "").replace('+', ' '))
        }
        val access = p["access_token"] ?: return null
        val refresh = p["refresh_token"] ?: return null
        val expiresAt = p["expires_at"]?.toLongOrNull() ?: p["expires_in"]?.toLongOrNull()?.let { nowSeconds + it }
        return AuthTokens(access, refresh, expiresAt)
    }

    fun redirectError(url: String): String? {
        val frag = url.substringAfter('#', "").ifEmpty { url.substringAfter('?', "") }
        val d = frag.split('&').firstOrNull { it.startsWith("error_description=") } ?: return null
        return AddonProtocol.decodeUriComponent(d.substringAfter('=').replace('+', ' '))
    }

    /** the account id ("sub") and the expiry ("exp", seconds) inside a Supabase access token */
    @OptIn(ExperimentalEncodingApi::class)
    fun jwtClaims(token: String): Map<String, Any?> {
        val part = token.split('.').getOrNull(1) ?: return emptyMap()
        var b64 = part.replace('-', '+').replace('_', '/')
        while (b64.length % 4 != 0) b64 += "="
        return try { Json.parse(Base64.Default.decode(b64).decodeToString()).asObj() } catch (e: Exception) { emptyMap() }
    }
}
