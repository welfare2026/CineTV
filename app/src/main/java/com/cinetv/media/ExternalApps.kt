package com.cinetv.media

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/** Hands a stream or torrent to another installed app (VLC, a torrent client). */
object ExternalApps {

    private const val VLC = "org.videolan.vlc"

    /** Opens a direct video link in VLC, or any video player if VLC isn't installed. Returns an error message or null. */
    fun openInVlc(context: Context, url: String): String? {
        val base = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(url), "video/*")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(Intent(base).setPackage(VLC)); null
        } catch (_: ActivityNotFoundException) {
            try {
                context.startActivity(Intent.createChooser(base, "Play with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); null
            } catch (_: ActivityNotFoundException) {
                "No video player found. Install VLC from the Play Store."
            }
        }
    }

    /**
     * Downloads the small .torrent file and opens it in an installed torrent app
     * (e.g. LibreTorrent), which can stream or download it. VLC cannot open .torrent files.
     */
    suspend fun openTorrent(context: Context, http: OkHttpClient, url: String): String? {
        val file = try {
            withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, "torrents").apply { mkdirs() }
                val name = Uri.parse(url).getQueryParameter("file")?.substringAfterLast('/')
                    ?.replace(Regex("[^A-Za-z0-9._-]"), "_") ?: "movie.torrent"
                val out = File(dir, if (name.endsWith(".torrent")) name else "$name.torrent")
                http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    out.outputStream().use { r.body!!.byteStream().copyTo(it) }
                }
                out
            }
        } catch (e: IOException) {
            return "Couldn't download the torrent file: ${e.message}"
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/x-bittorrent")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent); null
        } catch (_: ActivityNotFoundException) {
            "No torrent app found. Install LibreTorrent from the Play Store, then try again."
        }
    }
}
