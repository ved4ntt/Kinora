package app.kinora.player

import app.kinora.core.MediaKind
import app.kinora.core.MimeSniff
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Inet4Address
import java.net.InetAddress
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * How Kinora talks to the servers that host the video files. Streams come from hundreds of small hosts, and the failures that make a source
 * "not play" are mostly network details, not video formats:
 *  - IPv4 first: many hosts publish a broken IPv6 address; a phone on an IPv6 network then waits and times out.
 *  - Lenient certificates (video hosts only, never the account or add-on servers): many hosts use expired or self-signed certificates.
 *    A video stream carries nothing secret, so refusing it only makes a working source fail. Switch it off with [lenientTls].
 *  - Authorization survives a redirect to another host (OkHttp drops it), which signed links often need.
 *  - Links with no ".m3u8" / ".mpd" in them are asked what they are (a 2 KB ranged request), so playlists are not opened as files.
 */
internal object PlaybackNetwork {
    @Volatile var lenientTls = true

    private val trustAll = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private val ipv4First = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> = Dns.SYSTEM.lookup(hostname).sortedBy { it !is Inet4Address }
    }

    val client: OkHttpClient by lazy {
        val b = OkHttpClient.Builder()
            .dns(ipv4First)
            .followRedirects(true).followSslRedirects(true).retryOnConnectionFailure(true)
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).writeTimeout(15, TimeUnit.SECONDS)
        if (lenientTls) {
            val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(trustAll), SecureRandom()) }
            b.sslSocketFactory(ctx.socketFactory, trustAll).hostnameVerifier { _, _ -> true }
        }
        b.build()
    }

    fun clientFor(headers: Map<String, String>): OkHttpClient {
        val auth = headers.entries.firstOrNull { it.key.equals("Authorization", true) }?.value ?: return client
        return client.newBuilder().addNetworkInterceptor { chain ->
            val r = chain.request()
            chain.proceed(if (r.header("Authorization") == null) r.newBuilder().header("Authorization", auth).build() else r)
        }.build()
    }

    /** asks the host what the link is: Content-Type first, then the first bytes of the answer */
    fun probe(url: String, headers: Map<String, String>): MediaKind = try {
        val rb = Request.Builder().url(url).header("Range", "bytes=0-2047")
        for ((k, v) in headers) rb.header(k, v)
        clientFor(headers).newBuilder().callTimeout(8, TimeUnit.SECONDS).build().newCall(rb.build()).execute().use { r ->
            val byType = MimeSniff.fromContentType(r.header("Content-Type"))
            if (byType != MediaKind.UNKNOWN && byType != MediaKind.PROGRESSIVE) byType
            else {
                val buf = ByteArray(1024)
                var n = 0
                r.body?.byteStream()?.use { s -> while (n < buf.size) { val c = s.read(buf, n, buf.size - n); if (c <= 0) break; n += c } }
                MimeSniff.fromBody(String(buf, 0, n, Charsets.ISO_8859_1)).let { if (it != MediaKind.UNKNOWN) it else byType }
            }
        }
    } catch (e: Exception) { MediaKind.UNKNOWN }
}
