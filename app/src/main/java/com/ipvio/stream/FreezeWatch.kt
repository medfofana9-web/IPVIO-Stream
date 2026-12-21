package com.ipvio.stream

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Main-thread freeze watch (release builds too): a background thread checks every 500 ms that the main thread still
 * runs its queue. When it has been stuck for [FreezeLogic.FREEZE_MS], the main thread's stack is read every 500 ms until
 * it runs again, and a report goes to the problem list: the most common location as the name ("freeze: tab0 ·
 * HomeScreen.kt:812 …"), plus how long it lasted, how often each location was seen, the raw frames, memory and the
 * last steps ([ReportCtx]); at most one per location a day (see [AutoReport]). Only class, method and line are sent –
 * never data, titles or addresses. R8 renames library classes in release builds; tools/auto_reports.py turns the raw
 * frames back into source lines with the build's mapping file (kept by release.yml).
 * The same thread drives [ReportCtx.tick] and [IdleDraw.check].
 *
 * This is what turns "Home froze for 3.4 s" (frame metrics) into the code that blocked it.
 */
object FreezeWatch {
    @Volatile private var lastBeat = SystemClock.uptimeMillis()
    @Volatile private var running = false
    @Volatile private var inFront = true
    @Volatile private var hiddenAt = 0L
    @Volatile private var shownAt = 0L

    /**
     * The activity came to the front (onStart) or left it (onStop). A TV going to standby trims memory and stops the
     * window; Android then does slow framework work on the main thread (#103-#105: 7-12 s in
     * `WindowManagerGlobal.trimMemory` / `destroyHardwareResources`) that nobody sees and that is not the app's code.
     */
    fun front(on: Boolean) {
        if (on) shownAt = SystemClock.uptimeMillis() else hiddenAt = SystemClock.uptimeMillis()
        inFront = on
    }

    /** The app was not in front during a stall that started at [since] (uptime), see [FreezeLogic.hidden]. */
    fun hiddenSince(since: Long): Boolean = FreezeLogic.hidden(inFront, hiddenAt, since, shownAt)

    fun install(c: Context) {
        if (running) return
        running = true
        val app = c.applicationContext
        val main = Handler(Looper.getMainLooper())
        val beat = Runnable { lastBeat = SystemClock.uptimeMillis() }
        Thread({
            var reportedFor = 0L
            while (running) {
                main.post(beat)
                val sleptFrom = SystemClock.uptimeMillis()
                try { Thread.sleep(500) } catch (_: InterruptedException) { return@Thread }
                // The whole process was paused (Android freezes a stopped app; uptime keeps counting): the main thread
                // was not stuck, it was frozen with us. Start measuring again from now (#77: "155 s in performRestart").
                if (FreezeLogic.paused(SystemClock.uptimeMillis() - sleptFrom)) { lastBeat = SystemClock.uptimeMillis(); continue }
                runCatching { ReportCtx.tick(app) }
                runCatching { IdleDraw.check(app) }
                val beatAt = lastBeat
                val stuck = SystemClock.uptimeMillis() - beatAt
                // One report per freeze (the same freeze is seen on every check while it lasts)
                if (stuck >= FreezeLogic.FREEZE_MS && reportedFor != beatAt) {
                    reportedFor = beatAt
                    val screen = if (AppNav.playing) "player" else "tab" + NavState.tab
                    val where = ReportCtx.where()
                    val steps = ReportCtx.steps()
                    val ambient = Ambient.on
                    // Sample the stuck main thread every 500 ms until it runs again (at most 12 s): one look at 2 s can
                    // catch the end of the freeze instead of its cause
                    val samples = ArrayList<List<StackTraceElement>>()
                    var looks = 0
                    var paused = false
                    while (true) {
                        val t = runCatching { Looper.getMainLooper().thread.stackTrace.toList() }.getOrDefault(emptyList())
                        if (t.isNotEmpty()) looks++
                        if (t.isNotEmpty() && !FreezeLogic.idle(t)) samples.add(t)
                        if (lastBeat != beatAt || SystemClock.uptimeMillis() - beatAt > 12_000) break
                        val from = SystemClock.uptimeMillis()
                        try { Thread.sleep(500) } catch (_: InterruptedException) { return@Thread }
                        if (FreezeLogic.paused(SystemClock.uptimeMillis() - from)) { paused = true; break }
                    }
                    val total = SystemClock.uptimeMillis() - beatAt
                    val ended = lastBeat != beatAt
                    // Paused with the process while sampling: the length would count the pause, not a freeze
                    if (paused) { lastBeat = SystemClock.uptimeMillis(); continue }
                    // Only idle samples: the main thread was already free again (no real freeze, e.g. "ActivityThread.main")
                    if (samples.isEmpty()) continue
                    // Mostly waiting for work on the screensaver or in the background: the queue was held up while the TV
                    // went dark, not by the app's code (#121-#127)
                    if (FreezeLogic.waiting(looks - samples.size, looks, ambient, FreezeLogic.hidden(inFront, hiddenAt, beatAt, shownAt))) continue
                    // Framework-only work while the app went to the background (standby, another app): not seen by
                    // anyone and not the app's code. The stop may wait for the main thread, so give it a moment first.
                    if (FreezeLogic.noAppFrames(samples)) {
                        if (ended) try { Thread.sleep(1_000) } catch (_: InterruptedException) { return@Thread }
                        if (FreezeLogic.hidden(inFront, hiddenAt, beatAt, shownAt)) continue
                    }
                    val sums = samples.map { FreezeLogic.summarize(it) }.filter { it.isNotEmpty() }
                    val top = sums.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: continue
                    val topTrace = samples[sums.indexOf(top).coerceAtLeast(0)]
                    val secs = (total / 100) / 10.0
                    val line = "Freeze " + secs + " s on " + screen + ": " + top
                    // Diagnostics screen state is written on the main thread, once it runs again
                    main.post { Diag.report(line) }
                    val details = listOf(
                        secs.toString() + " s" + (if (ended) "" else " (still stuck)") + " on " + where,
                        samples.size.toString() + " samples: " + ReportLogic.hot(sums),
                        "raw: " + FreezeLogic.raw(topTrace),
                        ReportCtx.mem(app), "steps: " + steps
                    ).joinToString(" · ")
                    AutoReport.issue(app, "freeze", "$screen · $top", details)
                }
            }
        }, "fof-freeze-watch").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }
}

/** Pure part (tested in FreezeLogicTest). */
object FreezeLogic {
    const val FREEZE_MS = 2_000L

    /**
     * A 500 ms sleep of the watch thread that took [sleptMs]: true when it overslept by about a freeze length, i.e. the
     * whole process was paused (cached-app freezer after the TV went to standby or another app came up), not the main
     * thread alone. Such a gap must not be reported as a freeze of whatever the main thread runs first afterwards.
     */
    fun paused(sleptMs: Long): Boolean = sleptMs >= 500 + FREEZE_MS

    private val SKIP = listOf("java.", "javax.", "sun.", "dalvik.", "libcore.", "kotlin.", "kotlinx.coroutines.",
        "android.os.", "com.android.internal.", "java.lang.reflect.")

    /**
     * Where the main thread is stuck: the first app frames (com.ipvio.*), else the first frames that are not the
     * looper/JDK plumbing, as "File.kt:line method" joined by " < " (innermost first). Empty when nothing useful.
     */
    /**
     * The main thread is waiting for work, or is running this watch's own heartbeat: either way the freeze already
     * ended and the sample cannot show what blocked it (#94: "freeze · FreezeWatch$$ExternalSyntheticLambda0 run").
     */
    fun idle(trace: List<StackTraceElement>): Boolean {
        // A native callback out of the queue's poll can briefly show a weak-reference lookup on top (#104:
        // "Reference.getReferent < Reference.get < MessageQueue.nativePollOnce"): still waiting for work
        val top = trace.firstOrNull { !it.className.startsWith("java.lang.ref.") } ?: return false
        // #326: a read between two polls shows "MessageQueue.next" on top (no native frame): the queue is still waiting
        return top.methodName == "nativePollOnce" || top.className.startsWith(BEAT) ||
            (top.className == "android.os.MessageQueue" && top.methodName == "next")
    }

    /** No sample shows the app's own code (com.ipvio.*): only framework or library work blocked the main thread. */
    fun noAppFrames(samples: List<List<StackTraceElement>>): Boolean =
        samples.none { t -> t.any { it.className.startsWith("com.ipvio.") } }

    /**
     * The app was not in front during the freeze that started at [beatAt]: not in front now, it left after it began, or it
     * only came back to the front after it began ([shownAt], #326: a TV waking from standby, 12.7 s mostly waiting for work
     * around `onRestart` while the screen came back).
     */
    fun hidden(inFront: Boolean, hiddenAt: Long, beatAt: Long, shownAt: Long = 0L): Boolean =
        !inFront || hiddenAt >= beatAt || shownAt >= beatAt

    /**
     * A stall nobody was using the app through: on the screensaver ([ambient]) or with the app not in front ([hidden]),
     * and the main thread was waiting for work ([idleLooks] of [looks] stack reads in `nativePollOnce`) more often than
     * it ran anything. Its queue was held up (a TV going dark stops the screen updates the queue waits for), and the
     * few non-idle reads catch whatever short task ran in between (#121-#127: 6-17 s on a Fire TV's screensaver with
     * 1-2 non-idle reads out of up to 24). A stall while someone uses the app, or one that is busy in code, is reported.
     */
    fun waiting(idleLooks: Int, looks: Int, ambient: Boolean, hidden: Boolean): Boolean =
        (ambient || hidden) && looks > 0 && idleLooks * 2 > looks

    private const val BEAT = "com.ipvio.stream.FreezeWatch"

    /**
     * Raw frames for retracing (R8 renames library classes and moves inlined lines): "class.method(File:line)"
     * innermost first, without the looper/JDK plumbing, at most [max].
     */
    fun raw(trace: List<StackTraceElement>, max: Int = 9): String =
        trace.filter { e -> RAW_SKIP.none { e.className.startsWith(it) } }.take(max)
            .joinToString(" < ") { it.className + "." + it.methodName + "(" + (it.fileName ?: "SourceFile") + ":" + it.lineNumber + ")" }

    private val RAW_SKIP = listOf("java.lang.Thread", "dalvik.", "android.os.Looper", "android.os.Handler", "com.android.internal.os.",
        "java.lang.reflect.", "android.app.ActivityThread")

    fun summarize(trace: List<StackTraceElement>, max: Int = 5): String {
        if (trace.isEmpty()) return ""
        val app = trace.filter { it.className.startsWith("com.ipvio.") }
        val useful = app.ifEmpty { trace.filter { e -> SKIP.none { e.className.startsWith(it) } } }
        // The innermost non-app frame tells what kind of work blocked (disk, lock, JSON, layout)
        val top = trace.firstOrNull()?.let { e -> e.className.substringAfterLast('.') + "." + e.methodName }
        val parts = useful.take(max).map { e -> (e.fileName ?: e.className.substringAfterLast('.')) + ":" + e.lineNumber + " " + e.methodName }
        if (parts.isEmpty()) return top.orEmpty()
        return (if (top != null && app.isNotEmpty() && trace.first() !== app.first()) "[$top] " else "") + parts.joinToString(" < ")
    }
}
