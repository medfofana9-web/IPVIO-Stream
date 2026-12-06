package com.ipvio.stream

import android.app.ActivityManager
import android.content.Context
import androidx.media3.exoplayer.DefaultLoadControl
import coil.Coil

/**
 * Adaptation to the device's working memory. Many TV boxes and sticks have only 1 GB RAM:
 * there the image cache and player buffer are kept smaller so the app is not ended by the system.
 * Tiers: 0 = low (< 1.5 GB), 1 = medium (< 3 GB), 2 = high.
 */
object Mem {
    private var cachedTier = -1

    fun totalMb(ctx: Context): Long {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0L
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return mi.totalMem / (1024 * 1024)
    }

    /**
     * Java memory the app plans with. With largeHeap, maxMemory() is about 512 MB even on 2–3 GB TVs, while Android closed
     * the app there at 263–302 MB in total (#55, #68). On those TVs every limit (playlist, TV guide, video buffer, extra
     * playlists) is taken from 192 MB (128 MB at 1.5 GB or less); bigger TVs keep the full heap. Before the tier is known
     * (very early at start) the full heap counts.
     */
    fun planHeap(): Long = planHeapFor(Runtime.getRuntime().maxMemory(), cachedTier)

    fun planHeapFor(maxHeap: Long, tier: Int): Long = when (tier) {
        0 -> minOf(maxHeap, 128L * 1024 * 1024)
        1 -> minOf(maxHeap, 192L * 1024 * 1024)
        else -> maxHeap
    }

    fun tier(ctx: Context): Int {
        if (cachedTier >= 0) return cachedTier
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mb = totalMb(ctx)
        cachedTier = tierFor(mb, am?.isLowRamDevice == true)
        return cachedTier
    }

    fun tierFor(totalMb: Long, lowRamFlag: Boolean): Int = when {
        lowRamFlag || (totalMb in 1..1536) -> 0
        totalMb in 1..3072 -> 1
        else -> 2
    }

    /** Share of the working memory for the image cache (Coil). */
    fun imageCachePercent(tier: Int): Double = when (tier) { 0 -> 0.08; 1 -> 0.13; else -> 0.18 }

    /**
     * Fixed image cache on TVs with 3 GB or less (null = the share above). With the large heap the share is of about
     * 512 MB (66 MB of pictures), while Android closed these TVs at 263-302 MB in total (#55, #68).
     */
    fun imageCacheBytes(tier: Int): Int? = when (tier) { 0 -> 24 * 1024 * 1024; 1 -> 40 * 1024 * 1024; else -> null }

    /** Buffer sizes for the player: (min ms, max ms, start ms, rebuffer ms, byte limit). */
    fun bufferPlan(tier: Int): IntArray = when (tier) {
        // After a stall playback resumes only with a few seconds in the buffer (rebuffer ms); too little means stall, play 1 s, stall again
        // Start (third value): the picture starts once this much is loaded. Kept short so a channel switch or Play feels
        // instant; the rebuffer value after a stall stays high, so a weak stream still does not stutter
        0 -> intArrayOf(10_000, 25_000, 1_000, 5_000, 14 * 1024 * 1024)
        1 -> intArrayOf(20_000, 40_000, 1_200, 6_000, 28 * 1024 * 1024)
        else -> intArrayOf(30_000, 60_000, 1_500, 8_000, -1)
    }

    fun loadControl(ctx: Context, live: Boolean = false): AdaptiveLoadControl {
        val base = bufferPlan(tier(ctx))
        val lvl = BufferLogic.level(AppSettings.bufferMode, AppSettings.bufferLearned)
        val p = BufferLogic.scale(base, lvl)
        // Live: first picture after the short start threshold (TiviMate-like zapping); bigger buffers still apply after it
        if (live) p[2] = BufferLogic.liveStartMs(base[2], lvl)
        val b = DefaultLoadControl.Builder().setBufferDurationsMs(p[0], p[1], p[2], p[3])
        // TVs with 3 GB or less: the buffer grows to 40 MB at most (64 MB counted against the large heap, #68)
        val bytes = BufferLogic.byteLimit(p[4], planHeap(), if (tier(ctx) <= 1) 40L * 1024 * 1024 else 64L * 1024 * 1024)
        if (bytes > 0) b.setTargetBufferBytes(bytes).setPrioritizeTimeOverSizeThresholds(false)
        return AdaptiveLoadControl(b.build())
    }

    /** True if the app's Java memory is used by more than [limit] (background work then stops instead of crashing). */
    fun heapTight(limit: Double = 0.75): Boolean {
        val r = Runtime.getRuntime()
        return r.totalMemory() - r.freeMemory() > planHeap() * limit
    }

    /** On memory shortage: empty everything that can be reloaded. */
    fun trim(ctx: Context) {
        runCatching { Coil.imageLoader(ctx).memoryCache?.clear() }
        runCatching { MetaRepo.trim() }
        runCatching { Epg.trim(); EpgFull.trim(); CreditsRepo.trim() }
        // Lists kept only to skip a recompute (they are rebuilt on the next visit)
        runCatching { AreaCache.clear(); LiveBundleLogic.clear() }
    }
}

/**
 * Remembers the last crash (only the kind and the top stack lines, no message texts with addresses),
 * so it can be shown in the diagnostics area.
 */
object CrashLog {
    private const val PREFS = "ipvio_crash"

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                // Deepest cause, own frames first (else the first library frames), plus the message
                var root: Throwable = e
                while (root.cause != null && root.cause !== root) root = root.cause!!
                val own = root.stackTrace.filter { it.className.startsWith("com.ipvio") }.take(4)
                val frames = (own.ifEmpty { root.stackTrace.take(3).toList() })
                    .joinToString(" < ") { (it.fileName ?: it.className.substringAfterLast('.')) + ":" + it.lineNumber }
                val kind = root.javaClass.simpleName + (if (root is OutOfMemoryError) " (Speicher voll)" else "")
                // Report details (key "details", next to "last"): raw frames for retracing, thread, outer exception, context
                val details = runCatching {
                    listOf("raw: " + FreezeLogic.raw(root.stackTrace.toList(), 10), "thread " + t.name.take(30),
                        if (root !== e) "outer " + e.javaClass.simpleName + " at " + FreezeLogic.raw(e.stackTrace.toList(), 3) else "",
                        ReportCtx.all(app)).filter { it.isNotBlank() }.joinToString(" · ")
                }.getOrDefault("")
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString("last", kind + (if (frames.isNotEmpty()) " · " + frames else ""))
                    .putString("details", details)
                    .putLong("at", System.currentTimeMillis()).putBoolean("shown", false).commit()
            }
            prev?.uncaughtException(t, e)
        }
        watchFreezes(app)
        lastExit(app)
    }

    /**
     * Android 11+: why the app's previous run ended. A kill for low memory, a freeze (ANR) or a native crash leaves
     * no Java stack trace, so it is saved here and shown like a crash on this start.
     */
    private fun lastExit(app: Context) {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        runCatching {
            val am = app.getSystemService(android.app.ActivityManager::class.java) ?: return
            val e = am.getHistoricalProcessExitReasons(app.packageName, 0, 1).firstOrNull() ?: return
            val sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (sp.getLong("exitSeen", 0L) == e.timestamp) return
            sp.edit().putLong("exitSeen", e.timestamp).apply()
            val why = when (e.reason) {
                android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "Closed by Android: low memory"
                android.app.ApplicationExitInfo.REASON_ANR -> "Closed by Android: app not responding"
                android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash"
                android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Closed by Android: too much resource use"
                else -> return
            }
            val mb = e.pss / 1024
            // Closed for memory while the app was in the background (another app or the TV's own screensaver was in
            // front): normal Android behaviour, not a crash. No "closed unexpectedly" notice; a light "memory:" report
            // keeps the numbers for the soak test comparison (auto-report 1.3.279: importance 400 = cached).
            if (e.reason == android.app.ApplicationExitInfo.REASON_LOW_MEMORY &&
                e.importance > android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) {
                AutoReport.issue(app, "memory", "closed by Android in the background",
                    "memory $mb MB · rss " + e.rss / 1024 + " MB · importance " + e.importance + " · " +
                        (ReportCtx.snapshotBefore(app, e.timestamp)?.let { "before: $it" } ?: "no snapshot"))
                return
            }
            // What was going on just before (the snapshot [ReportCtx] saves every 30 s): a low-memory close has no stack
            val details = listOfNotNull("rss " + e.rss / 1024 + " MB", "importance " + e.importance,
                ReportCtx.snapshotBefore(app, e.timestamp)?.let { "before: $it" },
                "ram ${Mem.totalMb(app)}MB tier ${Mem.tier(app)}").joinToString(" · ")
            // Keep a freeze location saved by the watcher a moment before (it says where the screen was stuck)
            val prev = sp.getString("last", null)?.takeIf { it.startsWith("Freeze") && e.timestamp - sp.getLong("at", 0L) in 0..120_000 }
            sp.edit().putString("last", "$why (memory $mb MB" + (e.description?.takeIf { it.isNotBlank() }?.take(80)?.let { ", $it" } ?: "") + ")" + (prev?.let { " · $it" } ?: ""))
                .putString("details", details)
                .putLong("at", e.timestamp).putBoolean("shown", false).commit()
        }
    }

    /**
     * A frozen screen is not a crash, so Android closes the app without a stack trace. This watcher pings the main
     * thread every 2 s; when it has not answered for 6 s it saves where the main thread is stuck (own frames only), so
     * the next start can show what froze. Saved once per freeze.
     */
    private fun watchFreezes(app: Context) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        Thread {
            try { freezeLoop(app, main) } catch (_: InterruptedException) { }
        }.apply { name = "freeze-watch"; isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    private fun freezeLoop(app: Context, main: android.os.Handler) {
        run {
            var seen = 0L
            val tick = java.util.concurrent.atomic.AtomicLong(0)
            while (true) {
                val sent = tick.incrementAndGet()
                val at = android.os.SystemClock.uptimeMillis()
                main.post { tick.compareAndSet(sent, -sent) }
                val ambient = Ambient.on
                Thread.sleep(2_000)
                var waited = android.os.SystemClock.uptimeMillis() - at
                // How often the stuck main thread was only waiting for work (see FreezeLogic.waiting, #121)
                var looks = 0
                var idle = 0
                while (tick.get() == sent && waited < 4_000) {
                    Thread.sleep(500); waited = android.os.SystemClock.uptimeMillis() - at
                    if (tick.get() == sent) runCatching { looks++; if (FreezeLogic.idle(android.os.Looper.getMainLooper().thread.stackTrace.toList())) idle++ }
                }
                if (tick.get() == sent && seen != sent) {
                    seen = sent
                    val st = runCatching { android.os.Looper.getMainLooper().thread.stackTrace }.getOrDefault(emptyArray())
                    if (st.isNotEmpty()) { looks++; if (FreezeLogic.idle(st.toList())) idle++ }
                    // Screensaver or background with a mostly idle main thread: not a frozen screen, nothing to save
                    if (!FreezeLogic.waiting(idle, looks, ambient, FreezeWatch.hiddenSince(at))) runCatching {
                        val own = st.filter { it.className.startsWith("com.ipvio") }.take(5).ifEmpty { st.take(4) }
                        val where = own.joinToString(" < ") { (it.fileName ?: it.className.substringAfterLast('.')) + ":" + it.lineNumber }
                        android.util.Log.w("FofFreeze", "main thread stuck: $where")
                        val details = runCatching { "raw: " + FreezeLogic.raw(st.toList()) + " · " + ReportCtx.all(app) }.getOrDefault("")
                        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                            .putString("last", "Freeze (screen stuck 4 s) · $where")
                            .putString("details", details)
                            .putLong("at", System.currentTimeMillis()).putBoolean("shown", false).commit()
                    }
                    while (tick.get() == sent) Thread.sleep(500)
                }
            }
        }
    }

    fun last(ctx: Context): Pair<String, Long>? {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val s = sp.getString("last", null) ?: return null
        return s to sp.getLong("at", 0L)
    }

    /** Details of [last] for the problem report (raw frames, memory, last steps); empty for older entries. */
    fun details(ctx: Context): String = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("details", null).orEmpty()

    /** Last crash not shown yet and less than 30 minutes old; marks it as shown. */
    fun takeRecent(ctx: Context): String? {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (sp.getBoolean("shown", true)) return null
        val at = sp.getLong("at", 0L)
        sp.edit().putBoolean("shown", true).apply()
        if (System.currentTimeMillis() - at > 30 * 60_000L) return null
        return sp.getString("last", null)
    }
}

/**
 * The player's buffer rules plus a wait that can grow during this playback. The learned buffer level (see
 * [BufferLogic.level]) is read only when the player is built, so before this a movie that kept stalling stayed on the
 * same short restart wait until the player was opened again. [extraRebufferMs] makes the player wait for that much more
 * picture after a stall before it plays on, which stops the "stall, play one second, stall again" pattern on a slow
 * connection. The byte limit for the device is unchanged: when the buffer is full by size, playback still starts, so
 * this never needs more memory and never waits forever. Live start (first picture) is unaffected.
 */
class AdaptiveLoadControl(private val base: DefaultLoadControl) : androidx.media3.exoplayer.LoadControl by base {
    @Volatile var extraRebufferMs: Int = 0

    // Forwarded by hand as well as by delegation: these are the calls the player makes (Java default methods)
    override fun onPrepared(playerId: androidx.media3.exoplayer.analytics.PlayerId) = base.onPrepared(playerId)
    override fun onTracksSelected(
        parameters: androidx.media3.exoplayer.LoadControl.Parameters,
        trackGroups: androidx.media3.exoplayer.source.TrackGroupArray,
        trackSelections: Array<out androidx.media3.exoplayer.trackselection.ExoTrackSelection?>
    ) = base.onTracksSelected(parameters, trackGroups, trackSelections)
    override fun onStopped(playerId: androidx.media3.exoplayer.analytics.PlayerId) = base.onStopped(playerId)
    override fun onReleased(playerId: androidx.media3.exoplayer.analytics.PlayerId) = base.onReleased(playerId)
    override fun getAllocator(playerId: androidx.media3.exoplayer.analytics.PlayerId): androidx.media3.exoplayer.upstream.Allocator =
        base.getAllocator(playerId)
    override fun getBackBufferDurationUs(playerId: androidx.media3.exoplayer.analytics.PlayerId): Long = base.getBackBufferDurationUs(playerId)
    override fun retainBackBufferFromKeyframe(playerId: androidx.media3.exoplayer.analytics.PlayerId): Boolean =
        base.retainBackBufferFromKeyframe(playerId)
    override fun shouldContinueLoading(parameters: androidx.media3.exoplayer.LoadControl.Parameters): Boolean =
        base.shouldContinueLoading(parameters)

    override fun shouldStartPlayback(parameters: androidx.media3.exoplayer.LoadControl.Parameters): Boolean {
        val extraUs = extraRebufferMs * 1000L
        if (!BufferLogic.holdLonger(parameters.rebuffering, extraUs, parameters.targetLiveOffsetUs != androidx.media3.common.C.TIME_UNSET)) {
            return base.shouldStartPlayback(parameters)
        }
        // Same decision with less picture counted: the time rule then needs [extraRebufferMs] more, the size rule is untouched
        val p = parameters
        return base.shouldStartPlayback(
            androidx.media3.exoplayer.LoadControl.Parameters(
                p.playerId, p.timeline, p.mediaPeriodId, p.playbackPositionUs,
                (p.bufferedDurationUs - extraUs).coerceAtLeast(0L), p.playbackSpeed, p.playWhenReady, p.rebuffering,
                p.targetLiveOffsetUs, p.lastRebufferRealtimeMs
            )
        )
    }
}
