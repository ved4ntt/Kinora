package app.kinora.ui

import android.content.Intent
import androidx.core.content.FileProvider
import app.kinora.data.AndroidServices
import app.kinora.data.PlatformServices
import java.io.File
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

actual fun clearInstallers(svc: PlatformServices) { File((svc as AndroidServices).ctx.cacheDir, "updates").deleteRecursively() }

actual suspend fun fetchText(url: String): String = withContext(Dispatchers.IO) { URL(url).readText() }

actual suspend fun downloadAndInstall(svc: PlatformServices, url: String, name: String, onProgress: (Float) -> Unit) {
    val ctx = (svc as AndroidServices).ctx
    val dir = File(ctx.cacheDir, "updates")
    dir.listFiles()?.filter { it.name != name }?.forEach { it.delete() } // keep a finished download so it is not fetched twice
    dir.mkdirs()
    val file = File(dir, name)
    withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection()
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
    }
    // Android shows its own "Update this app?" screen (and asks once to allow installs from Kinora)
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".updates", file)
    ctx.startActivity(
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
