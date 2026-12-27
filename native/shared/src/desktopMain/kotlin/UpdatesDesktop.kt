package app.kinora.ui

import app.kinora.data.PlatformServices
import java.io.File
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

actual fun clearInstallers(svc: PlatformServices) {
    File(System.getProperty("java.io.tmpdir")).listFiles()?.filter { it.name.startsWith("Kinora-") && it.name.endsWith(".msi") }?.forEach { it.delete() }
}

actual suspend fun fetchText(url: String): String = withContext(Dispatchers.IO) { URL(url).readText() }

actual suspend fun downloadAndInstall(svc: PlatformServices, url: String, name: String, onProgress: (Float) -> Unit) {
    val file = File(System.getProperty("java.io.tmpdir"), name)
    withContext(Dispatchers.IO) {
        try {
        val connection = URL(url).openConnection()
        connection.connectTimeout = 15_000
        val total = connection.contentLengthLong
        var done = 0L
        if (total > 0 && file.length() == total) return@withContext // already downloaded
        connection.getInputStream().use { input ->
            file.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    done += n
                    if (total > 0) onProgress(done.toFloat() / total)
                }
            }
        }
        check(total <= 0 || done == total) { "incomplete download" }
        } catch (e: java.io.IOException) {
            // some networks block GitHub's download server by DNS: curl (part of Windows) can look it up over HTTPS instead
            file.delete()
            val curl = ProcessBuilder("curl.exe", "-fsSL", "--doh-url", "https://cloudflare-dns.com/dns-query", "-o", file.absolutePath, url)
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            check(curl.waitFor() == 0) { "this network blocks GitHub downloads. Set your DNS to 1.1.1.1 and try again" }
        }
    }
    // the MSI upgrades the installed Kinora in place and asks to close it if needed
    ProcessBuilder("msiexec", "/i", file.absolutePath).start()
}
