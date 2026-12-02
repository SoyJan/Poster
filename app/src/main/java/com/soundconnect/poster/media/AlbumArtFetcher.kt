package com.soundconnect.poster.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class FetchedArtwork(
    val bitmap: Bitmap?,
    val bgStart: Color,
    val bgMid: Color,
    val bgEnd: Color,
    val glowColor: Color
)

/**
 * Fetches album art automatically for Multipoint remote tracks (e.g. laptop playback)
 * using the public iTunes Search API and extracts dynamic Palette colors.
 */
object AlbumArtFetcher {

    private val defaultColors = FetchedArtwork(
        bitmap = null,
        bgStart = Color(0xFF181C24),
        bgMid = Color(0xFF262D3B),
        bgEnd = Color(0xFF141820),
        glowColor = Color(0x477891B9)
    )

    private val cache = object : LinkedHashMap<String, FetchedArtwork>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FetchedArtwork>?): Boolean {
            return size > 28
        }
    }

    suspend fun fetchForTrack(title: String, artist: String): FetchedArtwork = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isEmpty()) return@withContext defaultColors

        val key = "${cleanTitle.lowercase()}|${cleanArtist.lowercase()}"
        synchronized(cache) {
            cache[key]?.let { return@withContext it }
        }

        val result = try {
            val query = if (cleanArtist.isNotEmpty()) "$cleanTitle $cleanArtist" else cleanTitle
            val encoded = URLEncoder.encode(query, "UTF-8")
            val searchUrl = URL("https://itunes.apple.com/search?term=$encoded&media=music&entity=song&limit=1")
            val conn = (searchUrl.openConnection() as HttpURLConnection).apply {
                connectTimeout = 4500
                readTimeout = 4500
                requestMethod = "GET"
            }

            val body = if (conn.responseCode == 200) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
            conn.disconnect()

            val artworkUrl = body?.let { jsonText ->
                val results = JSONObject(jsonText).optJSONArray("results")
                if (results != null && results.length() > 0) {
                    val raw = results.getJSONObject(0).optString("artworkUrl100", "")
                    if (raw.isNotBlank()) raw.replace("100x100bb", "300x300bb") else null
                } else {
                    null
                }
            }

            val bmp = artworkUrl?.let { imgUrl ->
                val imgConn = (URL(imgUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4500
                    readTimeout = 4500
                }
                val decoded = if (imgConn.responseCode == 200) {
                    imgConn.inputStream.use { BitmapFactory.decodeStream(it) }
                } else {
                    null
                }
                imgConn.disconnect()
                decoded
            }

            if (bmp != null) {
                buildArtworkWithPalette(bmp)
            } else {
                defaultColors
            }
        } catch (_: Exception) {
            defaultColors
        }

        synchronized(cache) {
            cache[key] = result
        }
        result
    }

    fun buildArtworkWithPalette(bitmap: Bitmap): FetchedArtwork {
        if (bitmap.isRecycled) return defaultColors
        val safeBitmap = try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
                bitmap.config == Bitmap.Config.HARDWARE
            ) {
                bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return defaultColors
            } else {
                bitmap
            }
        } catch (_: Exception) {
            return defaultColors
        }

        val palette = try {
            Palette.from(safeBitmap).maximumColorCount(12).generate()
        } catch (_: Exception) {
            return defaultColors.copy(bitmap = safeBitmap)
        }

        val darkBase = palette.getDarkMutedColor(
            palette.getDarkVibrantColor(
                palette.getDominantColor(0xFF102A3A.toInt())
            )
        )
        val midBase = palette.getMutedColor(
            palette.getDominantColor(0xFF1C3948.toInt())
        )
        val accentWarm = palette.getLightMutedColor(
            palette.getVibrantColor(0xFFA4866C.toInt())
        )

        val startInt = ColorUtils.blendARGB(darkBase, 0xFF0A0D12.toInt(), 0.34f)
        val midInt = ColorUtils.blendARGB(midBase, 0xFF0D1218.toInt(), 0.42f)
        val endInt = ColorUtils.blendARGB(darkBase, 0xFF080B10.toInt(), 0.46f)
        val glowInt = ColorUtils.setAlphaComponent(accentWarm, 86)

        return FetchedArtwork(
            bitmap = safeBitmap,
            bgStart = Color(startInt),
            bgMid = Color(midInt),
            bgEnd = Color(endInt),
            glowColor = Color(glowInt)
        )
    }
}
