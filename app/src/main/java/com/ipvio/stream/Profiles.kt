package com.ipvio.stream

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.width
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

class Profile(val id: Int, val name: String)

/**
 * Profiles separate everything personal: history, resume, favorites, view, player settings and parental control.
 * Playlist, login data, language and refresh schedule are the same for all profiles.
 * Profile 0 uses the previous file names so existing data is preserved.
 */
object Profiles {
    const val MAX = 10
    const val META = "ipvio_profiles"

    /** Files that are separate per profile. */
    private val SCOPED = listOf(
        "ipvio_settings", "ipvio_lib", "ipvio_quality", "ipvio_hist", "ipvio_watch", "ipvio_catfavs",
        "ipvio_variants", "ipvio_guide", "ipvio_browse", "ipvio_cat", "ipvio_general", "ipvio_lang",
        "ipvio_chlists", "ipvio_tracks", "ipvio_eprog",
        // Fof TV per-profile stores (deleted with the profile)
        "ipvio_sportfavs", "ipvio_sportleagues", "ipvio_sporthub", "fof_flags", "fof_gameday", "fof_sport", "fof_catalog_items", "fof_taste", "fof_intro_marks_v1",
        "fof_subsync_v2"
    )

    val list = mutableStateListOf<Profile>()
    var active = 0
        private set
    var askAtStart by mutableStateOf(true)
        private set
    private var ready = false

    private fun meta(c: Context) = c.applicationContext.getSharedPreferences(META, Context.MODE_PRIVATE)

    fun init(c: Context) {
        if (ready) return
        ready = true
        val m = meta(c)
        val ids = (m.getString("ids", "0") ?: "0").split(",").mapNotNull { it.trim().toIntOrNull() }.ifEmpty { listOf(0) }
        list.clear()
        ids.forEach { list.add(Profile(it, m.getString("name_$it", null) ?: defaultName(it))) }
        active = m.getInt("active", 0).takeIf { a -> list.any { it.id == a } } ?: 0
        askAtStart = m.getBoolean("ask", true)
    }

    fun defaultName(id: Int) = if (id == 0) "Hauptprofil" else "Profil ${id + 1}"

    /** Display name: default names are translated, custom names stay as they are. */
    fun displayName(p: Profile): String = if (p.name == defaultName(p.id)) Lang.tr(p.name) else p.name

    /** Settings file of the active profile. */
    fun sp(c: Context, name: String): SharedPreferences {
        init(c)
        return c.applicationContext.getSharedPreferences(scopedName(name, active), Context.MODE_PRIVATE)
    }

    fun scopedName(name: String, id: Int) = if (id == 0) name else name + "_p" + id

    fun activeName(): String = list.firstOrNull { it.id == active }?.name ?: defaultName(0)

    private fun save(c: Context) {
        meta(c).edit().putString("ids", list.joinToString(",") { it.id.toString() })
            .also { e -> list.forEach { e.putString("name_${it.id}", it.name) } }
            .putInt("active", active).putBoolean("ask", askAtStart).commit()
    }

    fun setAsk(c: Context, v: Boolean) { askAtStart = v; save(c) }

    /** On a cold start: show the selection if there are several profiles (except right after a switch). */
    fun needsPicker(c: Context): Boolean {
        init(c)
        val m = meta(c)
        val skip = m.getBoolean("skip", false)
        if (skip) m.edit().putBoolean("skip", false).commit()
        // Right after signing in to an account: always "Who's watching?" once
        val force = m.getBoolean("force", false)
        if (force) m.edit().putBoolean("force", false).commit()
        // Fof TV: the "Who's watching?" welcome shows on every start (also with one profile), unless turned off
        // Not signed in (and "use without an account" not chosen): the welcome / sign-in screen
        FofAccount.init(c)
        val welcome = !FofAccount.signedIn && !SignInGate.skipped(c)
        return force || welcome || (askAtStart && !skip)
    }

    fun add(c: Context): Boolean {
        init(c)
        if (list.size >= MAX) return false
        val id = (list.maxOfOrNull { it.id } ?: 0) + 1
        list.add(Profile(id, defaultName(id)))
        save(c)
        return true
    }

    /** Adds a profile with a name (from the account); null when there is no room. */
    fun addNamed(c: Context, name: String): Int? {
        if (!add(c)) return null
        val id = list.last().id
        rename(c, id, name)
        return id
    }

    fun rename(c: Context, id: Int, name: String) {
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return
        val n = name.trim().take(20).ifEmpty { defaultName(id) }
        list[i] = Profile(id, n)
        save(c)
    }

    /** Deletes a profile with its data. The main profile and the active profile remain. */
    fun remove(c: Context, id: Int): Boolean {
        if (id == 0 || id == active) return false
        if (!list.removeAll { it.id == id }) return false
        SCOPED.forEach { c.applicationContext.getSharedPreferences(scopedName(it, id), Context.MODE_PRIVATE).edit().clear().commit() }
        save(c)
        return true
    }

    /** Set the active profile (without restart yet; only for the start before the data is loaded). */
    fun select(c: Context, id: Int) {
        init(c)
        if (list.any { it.id == id }) { active = id; save(c) }
    }

    /** Switch profile: the app restarts so all data is loaded cleanly from the new profile. */
    fun switchTo(c: Context, id: Int) {
        init(c)
        if (id == active || list.none { it.id == id }) return
        active = id
        save(c)
        meta(c).edit().putBoolean("skip", true).commit()
        restart(c)
    }

    /** Start again at "Who's watching?" (after signing in: the account's profiles are there now). */
    fun restartToPicker(c: Context) {
        meta(c).edit().putBoolean("force", true).putBoolean("skip", false).commit()
        restart(c)
    }

    /** Start again on the same profile (e.g. to show its taste questions). */
    fun reopen(c: Context) {
        meta(c).edit().putBoolean("skip", true).commit()
        restart(c)
    }

    fun restart(c: Context) {
        val ctx = c.applicationContext
        val next = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: return
        next.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ctx.startActivity(
            Intent(ctx, RestartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("next", next).putExtra("pid", android.os.Process.myPid())
        )
    }
}

/** Runs in its own process: restarts the app and ends the old process. */
class RestartActivity : Activity() {
    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val next = intent.getParcelableExtra<Intent>("next")
        val pid = intent.getIntExtra("pid", -1)
        if (next != null) startActivity(next)
        if (pid > 0) android.os.Process.killProcess(pid)
        finish()
        Runtime.getRuntime().exit(0)
    }
}

/** "Who is watching?" at start if there are several profiles. */
@Composable
fun ProfilePicker(onPick: (Int) -> Unit) {
    val ctx = LocalContext.current
    // Last active profile locked (parental control with PIN)? Then another profile can only be left with the PIN.
    var pending by remember { mutableStateOf<Int?>(null) }
    var pinErr by remember { mutableStateOf<String?>(null) }
    var gate by remember { mutableStateOf<Int?>(null) }
    val pid = pending
    if (pid != null) {
        Box(Modifier.fillMaxSize().background(Bg), contentAlignment = Alignment.Center) {
            Box(Modifier.width(420.dp)) {
                PinPad(
                    "PIN eingeben", "Das zuletzt genutzte Profil ist durch den Jugendschutz gesperrt. Zum Wechseln bitte dessen PIN eingeben.", pinErr,
                    { if (Parental.verifyFor(ctx, Profiles.active, it)) { pending = null; pinErr = null; if (FofAccount.signedIn) gate = pid else onPick(pid) } else pinErr = Parental.pinError() },
                    { pending = null; pinErr = null }
                )
            }
        }
        return
    }
    // Signed in to an account: every profile opens with its own PIN, checked by the server (ProfileGate)
    gate?.let { g -> ProfileGate(g, onOpen = { gate = null; onPick(g) }, onCancel = { gate = null }); return }
    val pick: (Int) -> Unit = { id ->
        if (id != Profiles.active && Parental.profileLocked(ctx, Profiles.active)) pending = id
        else if (FofAccount.signedIn) gate = id
        else onPick(id)
    }
    // Not signed in and not chosen to use the TV without an account: the welcome / sign-in screen first
    FofAccount.init(ctx)
    var skipped by remember { mutableStateOf(SignInGate.skipped(ctx)) }
    if (!FofAccount.signedInState && !skipped) { FofSignInScreen(onSkip = { SignInGate.skip(ctx, true); skipped = true }); return }
    FofWelcome(pick)
}

