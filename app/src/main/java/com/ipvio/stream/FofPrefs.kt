package com.ipvio.stream

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Fof TV switches (also changeable on the phone settings page, see [SettingsWeb]). */
object FofPrefs {
    private const val NAME = "fof_flags"
    /** Play starts the best addon stream at once instead of showing the list. */
    var oneClick by mutableStateOf(false)
        private set

    /** Movies and series from the IPTV provider in search (off: the Stremio addons are the only source for them). */
    var providerVod by mutableStateOf(false)
        private set

    /** Pictures of episodes not watched yet are blurred (no spoilers); they become sharp once watched. */
    var spoilerPics by mutableStateOf(true)
        private set
    /** Descriptions of episodes not watched yet are hidden. */
    var spoilerText by mutableStateOf(false)
        private set

    /** Clean look (Nuvio style): no full-screen background per card, no dimming or preview, title and year under posters. */
    var cleanLook by mutableStateOf(true)
        private set

    /** Premium look (T-315): Apple TV-style focus, poster previews and a larger picture on Home. On by default. */
    var premium by mutableStateOf(true)
        private set

    fun setFlag(c: Context, key: String, on: Boolean) {
        when (key) {
            "clean_look" -> cleanLook = on
            "premium_look" -> premium = on
            "spoiler_pics" -> spoilerPics = on
            "spoiler_text" -> spoilerText = on
            "provider_vod" -> providerVod = on
            "one_click" -> oneClick = on
            else -> return
        }
        Profiles.sp(c, NAME).edit().putBoolean(key, on).apply()
    }

    /** Provider movies/series wanted? Read straight from the settings (the playlist can load before [init]). */
    fun vodStored(c: Context): Boolean = Profiles.sp(c, NAME).getBoolean("provider_vod", false)

    fun init(c: Context) {
        val p = Profiles.sp(c, NAME)
        spoilerPics = p.getBoolean("spoiler_pics", true)
        // Netflix look (once per profile): background follows the selected title, cards expand into a preview
        // Speed first (measured: the changing background, dimming and growing previews doubled the frame time while
        // scrolling Home). The fast focus comes back once on every profile; the Netflix styling itself stays.
        if (!p.getBoolean("fast_v2", false)) p.edit().putBoolean("clean_look", true).putBoolean("netflix_v1", true).putBoolean("fast_v2", true).apply()
        cleanLook = p.getBoolean("clean_look", true)
        // Premium look is the norm (Med, 25 Dec 2026, T-315 phase G): on unless someone switched it off on this profile
        premium = p.getBoolean("premium_look", true)
        spoilerText = p.getBoolean("spoiler_text", false)
        // Play starts the best confirmed source by itself (once per profile; "Ask me every time" stays available)
        if (!p.getBoolean("one_click_v2", false)) p.edit().putBoolean("one_click", true).putBoolean("one_click_v2", true).apply()
        oneClick = p.getBoolean("one_click", true)
        providerVod = p.getBoolean("provider_vod", false)
    }

    fun setProviderVod(c: Context, on: Boolean) {
        providerVod = on
        Profiles.sp(c, NAME).edit().putBoolean("provider_vod", on).apply()
    }

    fun setOneClick(c: Context, on: Boolean) {
        oneClick = on
        Profiles.sp(c, NAME).edit().putBoolean("one_click", on).apply()
    }
}
