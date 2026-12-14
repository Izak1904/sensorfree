package com.glucofree

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class Update(val version: String, val url: String, val sha256: String)

/** Busca versiones nuevas en las publicaciones de GitHub. Android solo instala si la firma coincide. */
object Updater {
    private const val RELEASES = "https://api.github.com/repos/Izak1904/glucofree/releases?per_page=10"
    private const val PREFIX = "https://github.com/Izak1904/glucofree/releases/download/"

    private fun parse(version: String): List<Int>? =
        version.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }.takeIf { it.size == 3 }

    private fun newer(a: List<Int>, b: List<Int>) = (0..2).firstOrNull { a[it] != b[it] }?.let { a[it] > b[it] } ?: false

    /** La versión más nueva que la actual que traiga el APK y su huella. */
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
                val url = file.optString("browser_download_url")
                val digest = file.optString("digest")
                if (file.optString("name") == "Glucofree.apk" && url.startsWith(PREFIX) && digest.startsWith("sha256:")) {
                    bestParts = parts
                    best = Update(parts.joinToString("."), url, digest.removePrefix("sha256:"))
                }
            }
        }
        return best
    }

    private fun <T> get(url: String, read: (HttpURLConnection) -> T): T {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 20_000
            connection.readTimeout = 60_000
            connection.setRequestProperty("User-Agent", "Glucofree")
            check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
            return read(connection)
        } finally {
            connection.disconnect()
        }
    }

    fun currentVersion(context: Context): String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.0.0"

    /** Solo desde un hilo de fondo. */
    fun check(context: Context): Update? = pick(get(RELEASES) { it.inputStream.bufferedReader().readText() }, currentVersion(context))

    /** Descarga, comprueba la huella y entrega el APK al instalador del sistema. Solo en segundo plano. */
    fun install(context: Context, update: Update) {
        val bytes = get(update.url) { it.inputStream.readBytes() }
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        check(hash.equals(update.sha256, ignoreCase = true)) {
            L.t("El archivo descargado no coincide con el publicado.", "The downloaded file does not match the published one.")
        }
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("apk", 0, bytes.size.toLong()).use { out ->
                out.write(bytes)
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            session.commit(PendingIntent.getBroadcast(context, id, Intent(context, InstallReceiver::class.java), flags).intentSender)
        }
    }
}

/** Recibe la respuesta del instalador. No está exportado: ninguna otra app puede llamarlo. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
            context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            val reason = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
            Toast.makeText(context, L.t("No se instaló la actualización. ", "The update was not installed. ") + reason, Toast.LENGTH_LONG).show()
        }
    }
}
