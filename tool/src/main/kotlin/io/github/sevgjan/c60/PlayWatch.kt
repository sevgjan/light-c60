package io.github.sevgjan.c60

/**
 * Judges, a few times a second while PLAY is down, whether the player is really playing. It may
 * have been paused from outside (lock screen, headset, a call), or have failed; a failure is
 * tried once more before giving up.
 */
class PlayWatch(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    enum class Verdict { Fine, PausedOutside, Retry, GiveUp }

    private var startedAt = now()
    private var stuckSince = 0L
    private var obeyed = false
    private var retried = false

    /** PLAY was just sent to the player; [again] when this is the second try. */
    fun started(again: Boolean) {
        startedAt = now()
        stuckSince = 0
        obeyed = false
        retried = again
    }

    /** Whether the player has had time to do what it was last told. */
    fun settled() = now() - startedAt > SETTLE_MS

    fun look(wanted: Boolean, sounding: Boolean, buffering: Boolean, failed: Boolean): Verdict {
        if (wanted) obeyed = true
        if (sounding) { stuckSince = 0; retried = false; return Verdict.Fine }
        if (!buffering) stuckSince = 0 else if (stuckSince == 0L) stuckSince = now()
        if (!settled()) return Verdict.Fine
        val stuck = stuckSince != 0L && now() - stuckSince > STUCK_MS
        return when {
            failed || stuck || (!wanted && !obeyed) -> if (retried) Verdict.GiveUp else Verdict.Retry
            !wanted -> Verdict.PausedOutside
            else -> Verdict.Fine // held for a moment by another sound; it carries on by itself
        }
    }

    private companion object {
        const val SETTLE_MS = 1_000L
        /** The songs are files on the phone: loading one never takes this long. */
        const val STUCK_MS = 6_000L
    }
}
