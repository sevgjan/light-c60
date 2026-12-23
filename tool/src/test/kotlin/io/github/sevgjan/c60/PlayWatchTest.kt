package io.github.sevgjan.c60

import io.github.sevgjan.c60.PlayWatch.Verdict
import kotlin.test.Test
import kotlin.test.assertEquals

class PlayWatchTest {
    private var t = 1_000L
    private val w = PlayWatch { t }

    @Test
    fun aPauseFromOutsideShowsAsPaused() {
        w.started(again = false)
        t += 2_000
        assertEquals(Verdict.Fine, w.look(wanted = true, sounding = true, buffering = false, failed = false))
        assertEquals(Verdict.PausedOutside, w.look(wanted = false, sounding = false, buffering = false, failed = false))
        // Held by a call or another sound: still wanted, carries on by itself.
        assertEquals(Verdict.Fine, w.look(wanted = true, sounding = false, buffering = false, failed = false))
    }

    @Test
    fun aFailureIsTriedOnceMore() {
        w.started(again = false)
        assertEquals(Verdict.Fine, w.look(wanted = true, sounding = false, buffering = false, failed = true))
        t += 1_500
        assertEquals(Verdict.Retry, w.look(wanted = true, sounding = false, buffering = false, failed = true))
        w.started(again = true)
        t += 1_500
        assertEquals(Verdict.GiveUp, w.look(wanted = true, sounding = false, buffering = false, failed = true))
    }

    @Test
    fun aPlayerThatIgnoresPlayIsReplaced() {
        w.started(again = false)
        t += 1_500
        assertEquals(Verdict.Retry, w.look(wanted = false, sounding = false, buffering = false, failed = false))
    }

    @Test
    fun loadingForeverIsAFailure() {
        w.started(again = false)
        assertEquals(Verdict.Fine, w.look(wanted = true, sounding = false, buffering = true, failed = false))
        t += 5_000
        assertEquals(Verdict.Fine, w.look(wanted = true, sounding = false, buffering = true, failed = false))
        t += 2_000
        assertEquals(Verdict.Retry, w.look(wanted = true, sounding = false, buffering = true, failed = false))
    }
}
