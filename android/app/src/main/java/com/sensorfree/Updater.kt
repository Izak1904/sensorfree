package com.sensorfree

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class Update(val version: String, val url: String, val sha256: String) {
    val fileName get() = "SensorFree-$version.apk"
}

/**
 * Busca versiones nuevas en las publicaciones de GitHub y descarga el APK a la carpeta Descargas.
 * No instala nada: Google Play Protect bloquea las apps que se instalan solas, así que
 * el último toque sobre el archivo lo da la persona.
 */
object Updater {
    private const val RELEASES = "https://api.github.com/repos/Izak1904/sensorfree/releases?per_page=10"
    private const val DOWNLOAD_PREFIX = "https://github.com/Izak1904/sensorfree/releases/download/"

    private fun parse(version: String): List<Int>? =
        version.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }.takeIf { it.size == 3 }

    private fun newer(a: List<Int>, b: List<Int>) = (0..2).firstOrNull { a[it] != b[it] }?.let { a[it] > b[it] } ?: false

    /** La versión más nueva que la actual que traiga un APK oficial y su huella. */
    fun pick(json: String, current: String): Update? {
        var bestParts = parse(current) ?: return null
        var best: Update? = null
        val releases = JSONArray(json)
        for (i in 0 until releases.length()) {
            val release = releases.getJSONObject(i)
            if (release.optBoolean("draft")) continue
            val parts = parse(release.optString("tag_name")) ?: continue
            if (!newer(parts, bestParts)) continue
            val assets = release.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val file = assets.getJSONObject(j)
                if (file.optString("name") != "SensorFree.apk") continue
                val url = file.optString("browser_download_url")
                val digest = file.optString("digest")
                if (!url.startsWith(DOWNLOAD_PREFIX) || !digest.startsWith("sha256:")) continue
                bestParts = parts
                best = Update(parts.joinToString("."), url, digest.removePrefix("sha256:"))
            }
        }
        return best
    }

    fun currentVersion(context: Context): String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.0.0"

    private fun connect(address: String): HttpURLConnection {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("User-Agent", "SensorFree")
        check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
        return connection
    }

    /** Solo desde un hilo de fondo. */
    fun check(context: Context): Update? {
        val connection = connect(RELEASES)
        try {
            return pick(connection.inputStream.bufferedReader().readText(), currentVersion(context))
        } finally {
            connection.disconnect()
        }
    }

    /** Antes de Android 10 no se puede escribir en Descargas sin permisos: descarga el navegador. */
    val canDownload get() = Build.VERSION.SDK_INT >= 29

    /** Guarda el APK en Descargas y comprueba su huella. Solo desde un hilo de fondo. */
    fun download(context: Context, update: Update, progress: (Int) -> Unit) {
        check(Build.VERSION.SDK_INT >= 29)
        val resolver = context.contentResolver
        val downloads = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        // Borra descargas anteriores de la propia app para que no se acumulen.
        resolver.delete(downloads, "${MediaStore.Downloads.DISPLAY_NAME} LIKE ?", arrayOf("SensorFree-%.apk"))
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, update.fileName)
            put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val target = resolver.insert(downloads, values)!!
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val connection = connect(update.url)
            try {
                val total = connection.contentLength
                var done = 0
                resolver.openOutputStream(target)!!.use { output ->
                    connection.inputStream.use { input ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            done += read
                            if (total > 0) progress(done * 100L.toInt() / total)
                        }
                    }
                }
            } finally {
                connection.disconnect()
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            check(hash.equals(update.sha256, ignoreCase = true)) {
                L.t("El archivo descargado no coincide con el publicado.", "The downloaded file does not match the published one.")
            }
            resolver.update(target, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(target, null, null)
            throw e
        }
    }

    fun openDownloads(context: Context) = context.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))

    fun openInBrowser(context: Context, update: Update) =
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.url)))
}
