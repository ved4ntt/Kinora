package app.kinora.data

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private val shared: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(12, TimeUnit.SECONDS)
        .build()
}

private class OkHttpTransport : HttpTransport {
    override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?, timeoutMs: Long): HttpResult =
        suspendCancellableCoroutine { cont ->
            val rb = Request.Builder().url(url)
            for ((k, v) in headers) rb.header(k, v)
            val m = method.uppercase()
            val payload = if (m == "GET" || m == "HEAD") null else (body ?: "").toRequestBody("application/json".toMediaType())
            rb.method(m, payload)
            val call = shared.newBuilder().callTimeout(timeoutMs, TimeUnit.MILLISECONDS).build().newCall(rb.build())
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { r ->
                        try {
                            val text = r.body?.string().orEmpty()
                            if (cont.isActive) cont.resume(HttpResult(r.code, text, r.header("Content-Type")))
                        } catch (e: IOException) {
                            if (cont.isActive) cont.resumeWithException(e)
                        }
                    }
                }
            })
        }
}

actual fun createTransport(): HttpTransport = OkHttpTransport()
