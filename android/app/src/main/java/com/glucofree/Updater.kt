package com.glucofree

import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

data class Update(val version: String, val page: String)

/**
 * Busca versiones nuevas en las publicaciones de GitHub. La app no descarga ni instala nada:
 * abre la página oficial para que la persona decida.
 */
object Updater {
    private const val RELEASES = "https://api.github.com/repos/Izak1904/glucofree/releases?per_page=10"
    private const val PAGE = "https://github.com/Izak1904/glucofree/releases/tag/"

    private fun parse(version: String): List<Int>? =
        version.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }.takeIf { it.size == 3 }

    private fun newer(a: List<Int>, b: List<Int>) = (0..2).firstOrNull { a[it] != b[it] }?.let { a[it] > b[it] } ?: false

    /** La versión más nueva que la actual que traiga un APK. */
    fun pick(json: String, current: String): Update? {
        var bestParts = parse(current) ?: return null
        var best: Update? = null
        val releases = JSONArray(json)
        for (i in 0 until releases.length()) {
            val release = releases.getJSONObject(i)
            if (release.optBoolean("draft")) continue
            val tag = release.optString("tag_name")
            if (!tag.matches(Regex("[A-Za-z0-9.-]+"))) continue
            val parts = parse(tag) ?: continue
            if (!newer(parts, bestParts)) continue
            val assets = release.optJSONArray("assets") ?: continue
            if ((0 until assets.length()).none { assets.getJSONObject(it).optString("name") == "Glucofree.apk" }) continue
            bestParts = parts
            best = Update(parts.joinToString("."), PAGE + tag)
        }
        return best
    }

    fun currentVersion(context: Context): String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.0.0"

    /** Solo desde un hilo de fondo. */
    fun check(context: Context): Update? {
        val connection = URL(RELEASES).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 20_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", "Glucofree")
            check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
            return pick(connection.inputStream.bufferedReader().readText(), currentVersion(context))
        } finally {
            connection.disconnect()
        }
    }

    fun open(context: Context, update: Update) =
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.page)))
}
