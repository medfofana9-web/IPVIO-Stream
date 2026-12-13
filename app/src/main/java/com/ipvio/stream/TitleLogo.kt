package com.ipvio.stream

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/** Official title logos (the stylized wordmark) from TMDB, English or language-free first. Kept for the session. */
object TitleLogos {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** Text-free backdrops (no language): the show's own wordmark is often painted into the default backdrop. */
    private val clean = java.util.concurrent.ConcurrentHashMap<String, String>()

    suspend fun url(tmdbId: Int, tv: Boolean): String? {
        val k = (if (tv) "t" else "m") + tmdbId
        cache[k]?.let { return it.ifEmpty { null } }
        if (!MetaRepo.enabled()) return null
        load(tmdbId, tv)
        return cache[k]?.ifEmpty { null }
    }

    /** Best-voted backdrop without any text on it, or null when TMDB has none (then the normal backdrop stays). */
    suspend fun cleanBackdrop(tmdbId: Int, tv: Boolean): String? {
        val k = (if (tv) "t" else "m") + tmdbId
        clean[k]?.let { return it.ifEmpty { null } }
        if (!MetaRepo.enabled()) return null
        load(tmdbId, tv)
        return clean[k]?.ifEmpty { null }
    }

    /** One images call fills both the logo and the text-free backdrop. */
    private suspend fun load(tmdbId: Int, tv: Boolean) {
        val k = (if (tv) "t" else "m") + tmdbId
        val res = withContext(Dispatchers.IO) {
            runCatching {
                val url = "https://api.themoviedb.org/3/${if (tv) "tv" else "movie"}/$tmdbId/images?api_key=${Config.TMDB_KEY}&include_image_language=en,null"
                val body = Net.base.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
                    ?: return@runCatching null
                val root = JSONObject(body)
                var best: JSONObject? = null
                val logos = root.optJSONArray("logos")
                if (logos != null) for (i in 0 until logos.length()) {
                    val o = logos.optJSONObject(i) ?: continue
                    if (o.optString("file_path").endsWith(".svg")) continue
                    if (best == null || (o.optString("iso_639_1") == "en" && best.optString("iso_639_1") != "en")) best = o
                }
                var bg: JSONObject? = null
                val bds = root.optJSONArray("backdrops")
                if (bds != null) for (i in 0 until bds.length()) {
                    val o = bds.optJSONObject(i) ?: continue
                    // Text-free only: TMDB marks them with no language (null or empty)
                    val lang = if (o.isNull("iso_639_1")) "" else o.optString("iso_639_1")
                    if (lang.isNotEmpty() || o.optInt("width") < 1280) continue
                    if (bg == null || o.optDouble("vote_average") > bg.optDouble("vote_average")) bg = o
                }
                Pair(
                    best?.optString("file_path")?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/w500$it" },
                    bg?.optString("file_path")?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/w1280$it" }
                )
            }.getOrNull()
        }
        cache[k] = res?.first.orEmpty()
        // A failed call (null) is not cached for the backdrop, so it can be tried again next time
        if (res != null) clean[k] = res.second.orEmpty()
    }
}

/** Hero title: the official logo when TMDB has one, otherwise the title in large type. */
@Composable
fun HeroTitle(item: Item, m: Meta?, size: Int, maxW: Dp, maxH: Dp, center: Boolean = false) {
    val logo by produceState(Catalog.logo(item.id), item.id, m?.tmdbId) {
        value = Catalog.logo(item.id) ?: m?.takeIf { it.tmdbId > 0 }?.let { TitleLogos.url(it.tmdbId, it.isTv) }
    }
    val l = logo
    if (l != null) AsyncImage(l, item.title, Modifier.widthIn(max = maxW).heightIn(max = maxH), contentScale = ContentScale.Fit, alignment = if (center) Alignment.Center else Alignment.CenterStart)
    else Text(raw = true, text = item.title, color = Tok.TextHi, fontSize = spx(size), lineHeight = spx(size),
        fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.5).sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
        textAlign = if (center) androidx.compose.ui.text.style.TextAlign.Center else null)
}
