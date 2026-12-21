package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FreezeLogicTest {
    private fun e(cls: String, m: String, file: String?, line: Int) = StackTraceElement(cls, m, file, line)

    @Test fun appFramesAreReportedInnermostFirstWithTheBlockingCall() {
        val trace = listOf(
            e("java.io.FileInputStream", "readBytes", "FileInputStream.java", 0),
            e("com.ipvio.stream.PlaylistStore", "fromLocal", "PlaylistStore.kt", 812),
            e("com.ipvio.stream.HomeScreenKt", "HomeScreen", "HomeScreen.kt", 190),
            e("android.os.Looper", "loop", "Looper.java", 200)
        )
        val s = FreezeLogic.summarize(trace)
        assertEquals("[FileInputStream.readBytes] PlaylistStore.kt:812 fromLocal < HomeScreen.kt:190 HomeScreen", s)
    }

    @Test fun withoutAppFramesTheFirstNonPlumbingFramesAreUsed() {
        val trace = listOf(
            e("android.os.MessageQueue", "nativePollOnce", "MessageQueue.java", -2),
            e("androidx.compose.ui.platform.AndroidComposeView", "dispatchDraw", null, 10),
            e("android.os.Looper", "loop", "Looper.java", 200)
        )
        assertTrue(FreezeLogic.summarize(trace).startsWith("AndroidComposeView:10 dispatchDraw"))
    }

    @Test fun emptyTraceGivesNothing() {
        assertEquals("", FreezeLogic.summarize(emptyList()))
    }

    @Test fun rawFramesKeepClassAndMethodForRetracing() {
        val trace = listOf(
            e("androidx.compose.runtime.a", "b", "r8-map-id-123", 48),
            e("com.ipvio.stream.ProfileAvatars", "presetFor", "ProfileAvatars.kt", 378),
            e("android.os.Looper", "loop", "Looper.java", 200)
        )
        assertEquals("androidx.compose.runtime.a.b(r8-map-id-123:48) < com.ipvio.stream.ProfileAvatars.presetFor(ProfileAvatars.kt:378)", FreezeLogic.raw(trace))
    }

    @Test fun waitingForWorkIsNoFreeze() {
        assertTrue(FreezeLogic.idle(listOf(e("android.os.MessageQueue", "nativePollOnce", null, -2))))
    }

    @Test fun theWatchOwnHeartbeatIsNoFreezeLocation() {
        // #94: the only sample was the heartbeat itself running, i.e. the main thread was already free again
        assertTrue(FreezeLogic.idle(listOf(
            e("com.ipvio.stream.FreezeWatch\$\$ExternalSyntheticLambda0", "run", null, 0),
            e("android.os.Handler", "dispatchMessage", "Handler.java", 958),
            e("android.os.Looper", "loop", "Looper.java", 200))))
        assertTrue(!FreezeLogic.idle(listOf(e("com.ipvio.stream.SportData", "normLegacy", "SportData.kt", 537))))
    }

    @Test fun aWatchThreadThatOversleptMeansTheProcessWasPaused() {
        assertTrue(!FreezeLogic.paused(500))
        assertTrue(!FreezeLogic.paused(1_900))
        assertTrue(FreezeLogic.paused(2_500))
        assertTrue(FreezeLogic.paused(155_000))
    }

    @Test fun aWeakReferenceLookupOutOfThePollIsStillWaiting() {
        // #104: two samples "Reference.getReferent < Reference.get < MessageQueue.nativePollOnce" reported as a freeze
        assertTrue(FreezeLogic.idle(listOf(
            e("java.lang.ref.Reference", "getReferent", "Reference.java", -2),
            e("java.lang.ref.Reference", "get", "Reference.java", 104),
            e("android.os.MessageQueue", "nativePollOnce", "MessageQueue.java", -2),
            e("android.os.MessageQueue", "next", "MessageQueue.java", 335))))
        assertTrue(!FreezeLogic.idle(listOf(e("java.lang.ref.Reference", "get", "Reference.java", 104))))
    }

    @Test fun frameworkOnlyFreezesWhileGoingToTheBackgroundAreNotReported() {
        // #105: trimMemory → destroyHardwareResources for 10.7 s after the TV went to standby
        val trim = listOf(
            e("android.graphics.HardwareRenderer", "nDestroyHardwareResources", "HardwareRenderer.java", -2),
            e("android.view.WindowManagerGlobal", "trimMemory", "WindowManagerGlobal.java", 570))
        val app = listOf(e("com.ipvio.stream.SportData", "normLegacy", "SportData.kt", 537))
        assertTrue(FreezeLogic.noAppFrames(listOf(trim)))
        assertTrue(!FreezeLogic.noAppFrames(listOf(trim, app)))
        assertTrue(FreezeLogic.hidden(inFront = false, hiddenAt = 100, beatAt = 500))
        assertTrue(FreezeLogic.hidden(inFront = true, hiddenAt = 600, beatAt = 500))
        assertTrue(!FreezeLogic.hidden(inFront = true, hiddenAt = 100, beatAt = 500))
    }

    @Test fun aMostlyIdleStallOnTheScreensaverIsNotAFreeze() {
        // #126: 13.6 s on the screensaver, one non-idle read out of about 24
        assertTrue(FreezeLogic.waiting(idleLooks = 23, looks = 24, ambient = true, hidden = false))
        // #122: 10 non-idle reads out of 24 with the app already stopped
        assertTrue(FreezeLogic.waiting(idleLooks = 14, looks = 24, ambient = false, hidden = true))
    }

    @Test fun aStallWhileSomeoneUsesTheAppOrABusyMainThreadIsStillAFreeze() {
        // In use (not screensaver, in front): reported even when mostly idle
        assertEquals(false, FreezeLogic.waiting(idleLooks = 23, looks = 24, ambient = false, hidden = false))
        // Screensaver, but busy in code (#129-like: 6 of 6 reads in app code)
        assertEquals(false, FreezeLogic.waiting(idleLooks = 0, looks = 6, ambient = true, hidden = false))
        // Half idle (freeze ended while sampling): still reported
        assertEquals(false, FreezeLogic.waiting(idleLooks = 1, looks = 2, ambient = true, hidden = false))
        assertEquals(false, FreezeLogic.waiting(idleLooks = 0, looks = 0, ambient = true, hidden = true))
    }

    @Test fun aStallThatBeganBeforeTheAppCameBackIsHidden() {
        // #326: TV woke from standby, the stall began during onRestart and onStart ran afterwards
        assertTrue(FreezeLogic.hidden(inFront = true, hiddenAt = 100, beatAt = 500, shownAt = 600))
        assertTrue(FreezeLogic.hidden(inFront = true, hiddenAt = 100, beatAt = 500, shownAt = 500))
        // Back in front before the stall began: someone is using the app, still reported
        assertTrue(!FreezeLogic.hidden(inFront = true, hiddenAt = 100, beatAt = 500, shownAt = 300))
        assertTrue(FreezeLogic.waiting(idleLooks = 22, looks = 24, ambient = false,
            hidden = FreezeLogic.hidden(inFront = true, hiddenAt = 100, beatAt = 500, shownAt = 600)))
    }

    @Test fun aReadBetweenTwoPollsIsStillWaiting() {
        // #326: "ActivityThread.main" with only MessageQueue.next on top
        assertTrue(FreezeLogic.idle(listOf(
            e("android.os.MessageQueue", "next", "MessageQueue.java", 337),
            e("android.os.Looper", "loopOnce", "Looper.java", 187),
            e("android.app.ActivityThread", "main", "ActivityThread.java", 7733))))
        assertTrue(!FreezeLogic.idle(listOf(
            e("com.ipvio.stream.Nav", "getHomeSignal", "Nav.kt", 207),
            e("android.os.MessageQueue", "next", "MessageQueue.java", 337))))
    }
}
