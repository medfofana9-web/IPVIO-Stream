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
}
