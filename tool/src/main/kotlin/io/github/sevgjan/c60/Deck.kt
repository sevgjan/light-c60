package io.github.sevgjan.c60

import android.view.KeyEvent
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.viewModelScope
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.audio.LightAudio
import com.thelightphone.sdk.audio.LightAudioItem
import com.thelightphone.sdk.audio.LightAudioPlayback
import com.thelightphone.sdk.audio.LightAudioPlayer
import com.thelightphone.sdk.audio.LightAudioSource
import com.thelightphone.sdk.audio.LightMediaMetadata
import com.thelightphone.sdk.audio.LightPlayerSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sin

class TapeStore(private val ds: DataStore<Preferences>) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun load(): Shelf {
        val p = ds.data.first()
        p[SHELF]?.let { s -> runCatching { json.decodeFromString(Shelf.serializer(), s) }.getOrNull()?.let { return it } }
        // 0.1.0 kept one tape and a global design.
        val look = p[LOOK]?.let { n -> Look.entries.firstOrNull { it.name == n } } ?: Look.Classic
        p[OLD]?.let { s -> runCatching { json.decodeFromString(Shelf.Companion.OldTape.serializer(), s) }.getOrNull()?.let { return Shelf.fromOld(it, look) } }
        return Shelf()
    }

    suspend fun save(s: Shelf) = ds.edit { it[SHELF] = json.encodeToString(Shelf.serializer(), s) }

    private companion object { val SHELF = stringPreferencesKey("shelf"); val OLD = stringPreferencesKey("tape"); val LOOK = stringPreferencesKey("look") }
}

/**
 * The deck, and the shelf of tapes beside it. Playback is one detached player holding the songs of
 * the side under the head, so it carries on with the screen off; where the head is on the side is
 * kept with the tape. At the end of side A it winds on, turns the tape over and plays side B.
 */
class DeckViewModel(private val store: TapeStore, private val audio: LightAudio, private val mixer: Mixer) : LightViewModel<Unit>() {
    val volume = VolumeKeys(audio)
    val shelf = MutableStateFlow(Shelf())
    val playing = MutableStateFlow(false)
    val paused = MutableStateFlow(false)
    val winding = MutableStateFlow(0)

    /** While the cassette turns over, the side that was showing; [flips] counts the turns. */
    val flipFrom = MutableStateFlow<Tape?>(null)
    val flips = MutableStateFlow(0)

    val tape: Tape get() = shelf.value.now

    private var player: LightAudioPlayer? = null
    private var queued: String? = null
    private var whirr: FloatArray? = null
    private var clack: FloatArray? = null
    private var windStopAt = 0L
    private var job: Job? = null
    private val opening = Mutex()

    init {
        viewModelScope.launch { shelf.value = store.load() }
        viewModelScope.launch(Dispatchers.Default) { whirr = whirrSound(mixer.rate); clack = clackSound(mixer.rate) }
        viewModelScope.launch {
            while (isActive) {
                delay(250)
                val p = player ?: continue
                // Not while the tape is being wound: the player is paused and would put the head back.
                if (!playing.value || paused.value || job?.isActive == true || winding.value != 0) continue
                val t = tape
                if (queued == key(t)) {
                    val idx = p.currentMediaItemIndex.value
                    if (idx >= 0) set(t.copy(posMs = t.startOf(idx) + p.positionMs.value))
                }
                if (p.playbackState.value.toString().contains("Ended", ignoreCase = true)) sideEnded()
            }
        }
    }

    private fun set(t: Tape) { shelf.value = shelf.value.with(t) }
    private fun save() { val s = shelf.value; viewModelScope.launch { store.save(s) } }
    private fun key(t: Tape) = "${t.id}:${t.side}:${t.songs().joinToString("|") { it.path }.hashCode()}"
    private fun items(t: Tape) = t.songs().map { LightAudioItem(LightAudioSource.FileSource(File(it.path)), LightMediaMetadata(title = it.title, artist = it.artist, album = t.name)) }

    /** The one detached player; quick presses wait for the first to open it rather than opening a second. */
    private suspend fun handle(): LightAudioPlayer? = opening.withLock {
        player?.let { return@withLock it }
        val p = runCatching { audio.newPlayer(LightPlayerSpec(playback = LightAudioPlayback.Detached)) }.getOrNull() ?: return@withLock null
        if (!p.awaitReady()) { p.release(); return@withLock null }
        player = p
        p
    }

    /** Plays from the head, loading the side into the player if it isn't the one loaded. */
    private suspend fun start() {
        val p = handle() ?: run { playing.value = false; paused.value = false; return }
        val t = tape
        val (i, off) = t.at(t.posMs) ?: run { playing.value = false; paused.value = false; return }
        if (queued != key(t)) { p.setMediaQueue(items(t), i, off); queued = key(t) }
        else if (p.currentMediaItemIndex.value == i) p.seekTo(off)
        else p.setMediaQueue(items(t), i, off)
        p.play()
        playing.value = true
        paused.value = false
    }

    private fun hush() { player?.pause() }

    // --- The keys ---------------------------------------------------------------------------

    /** PLAY latches down. Past the last song it turns the tape over first, or winds back to the start. */
    fun play() {
        if (playing.value) { if (paused.value) pause(); return }
        val t = tape
        if (t.empty) return
        playing.value = true
        paused.value = false
        job?.cancel()
        job = viewModelScope.launch {
            if (t.at(t.posMs) == null) {
                if (t.songs(1 - t.side).isNotEmpty()) { windTo(Tape.SIDE_MS); turn() } else windTo(0)
            }
            start()
        }
    }

    /** PAUSE latches too: the tape stops under the head and PLAY stays down. */
    fun pause() {
        if (!playing.value) return
        if (paused.value) viewModelScope.launch { start() } else { hush(); paused.value = true; save() }
    }

    /** STOP releases PLAY and PAUSE and takes the head back to the start of the song. */
    fun stop() {
        job?.cancel()
        hush()
        val t = tape
        t.at(t.posMs)?.let { (i, _) -> set(t.copy(posMs = t.startOf(i))) }
        playing.value = false
        paused.value = false
        winding.value = 0
        save()
    }

    fun press() = if (playing.value) pause() else play()

    /** FLIP turns the tape over; if it was playing, it carries on with the other side. */
    fun flip() {
        val was = playing.value && !paused.value
        job?.cancel()
        winding.value = 0
        hush()
        job = viewModelScope.launch {
            turn()
            if (was && tape.at(tape.posMs) != null) start() else { playing.value = false; paused.value = false }
        }
    }

    /** One detent of the wheel (or a step of REW / F.FWD) winds twelve seconds of tape, with the sound of it. */
    fun wind(d: Int) {
        job?.cancel()
        val t = tape
        val pos = (t.posMs + d * 12_000L).coerceIn(0, Tape.SIDE_MS)
        set(t.copy(posMs = pos))
        winding.value = d
        windStopAt = System.currentTimeMillis() + 300
        whirr?.let { mixer.play(it, 0.6f) }
        if (playing.value && !paused.value) hush()
        viewModelScope.launch {
            delay(320)
            if (System.currentTimeMillis() >= windStopAt && winding.value == d) {
                winding.value = 0
                // Wound past the last song while playing: on to the end of the side, as if it had played there.
                if (playing.value && !paused.value) { if (tape.at(tape.posMs) == null) sideEnded() else start() }
                save()
            }
        }
    }

    /** Winds to the start of song [index] on side [side], turning the tape over first if it's on the other side. */
    fun windToSong(side: Int, index: Int) {
        if (side !in 0..1) return
        val was = playing.value && !paused.value
        job?.cancel()
        hush()
        job = viewModelScope.launch {
            delay(350) // back on the deck first, to see it
            if (tape.side != side) turn()
            windTo(tape.startOf(index))
            if (was) start() else save()
        }
    }

    // --- Moving the tape ------------------------------------------------------------------------

    /** Fast winding to [target]: quick for a few seconds of tape, a couple of seconds for a whole side. */
    private suspend fun windTo(target: Long) {
        val from = tape.posMs
        val d = target - from
        if (d == 0L) return
        val dur = 450 + 2100 * abs(d) / Tape.SIDE_MS
        val t0 = System.currentTimeMillis()
        var lastWhirr = 0L
        winding.value = d.sign.toInt()
        try {
            while (true) {
                val now = System.currentTimeMillis()
                val f = ((now - t0).toFloat() / dur).coerceIn(0f, 1f)
                val e = if (f < 0.5f) 2 * f * f else 1 - (-2 * f + 2).let { it * it } / 2
                set(tape.copy(posMs = from + (d * e).toLong()))
                if (now - lastWhirr > 260) { whirr?.let { mixer.play(it, 0.5f) }; lastWhirr = now }
                if (f >= 1f) break
                delay(16)
            }
        } finally { winding.value = 0 }
    }

    /** Turns the cassette over, and waits for the turn to land. */
    private suspend fun turn() {
        hush()
        flipFrom.value = tape
        flips.value++
        set(tape.flipped())
        save()
        delay(520)
        flipFrom.value = null
    }

    private fun sideEnded() {
        val t = tape
        if (t.side == 0 && t.b.isNotEmpty()) {
            // Auto reverse: wind off the end of side A, turn over, play side B.
            job = viewModelScope.launch { windTo(Tape.SIDE_MS); turn(); start() }
        } else {
            hush()
            set(t.copy(posMs = t.used(t.side)))
            playing.value = false
            paused.value = false
            save()
        }
    }

    /** The cassette landing back in the deck. */
    fun clack() { clack?.let { mixer.play(it, 0.8f) } }

    /** Shows the new side when the turning cassette is edge-on. */
    fun flipShown() { flipFrom.value = null }

    // --- The shelf -------------------------------------------------------------------------------

    /** Puts tape [id] in the deck. */
    fun select(id: Long) {
        if (id == shelf.value.current) return
        job?.cancel(); hush()
        playing.value = false; paused.value = false
        shelf.value = shelf.value.copy(current = id)
        save()
    }

    fun newTape(name: String) {
        job?.cancel(); hush()
        playing.value = false; paused.value = false
        shelf.value = shelf.value.added(name)
        save()
    }

    fun delete(id: Long) {
        if (id == shelf.value.current) { job?.cancel(); hush(); playing.value = false; paused.value = false }
        shelf.value = shelf.value.deleted(id)
        save()
    }

    /**
     * Changes the tape in the deck. The song under the head stays under it if it's still on the
     * same side, and keeps playing.
     */
    fun change(transform: (Tape) -> Tape) {
        val before = tape
        val cur = before.at(before.posMs)?.let { (i, off) -> before.songs()[i].path to off }
        var after = transform(before)
        if (after == before) return
        if (cur != null) {
            val j = after.songs().indexOfFirst { it.path == cur.first }
            after = if (j >= 0) after.copy(posMs = after.startOf(j) + cur.second) else after
        }
        set(after)
        save()
        if (playing.value && !paused.value && key(after) != key(before) && job?.isActive != true) {
            viewModelScope.launch { if (tape.at(tape.posMs) != null) start() else { hush(); playing.value = false } }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val t = WheelKeys.turn(keyCode)
        when { t != 0 -> wind(t); WheelKeys.isPress(keyCode) -> if (event.repeatCount == 0) press(); else -> return volume.onKeyDown(keyCode) }
        return true
    }
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = WheelKeys.isWheel(keyCode) || volume.isVolume(keyCode)
    override fun onCleared() { save(); volume.release(); player?.release(); mixer.release(); super.onCleared() }

    private fun clackSound(rate: Int): FloatArray {
        val n = (rate * 0.09).toInt()
        val r = kotlin.random.Random(7)
        var hp = 0.0; var prev = 0.0
        return FloatArray(n) { i ->
            val t = i.toDouble() / rate
            val x = r.nextDouble() * 2 - 1
            hp = 0.6 * (hp + x - prev); prev = x
            // A plastic tick on top of a soft low knock.
            (hp * 0.55 * kotlin.math.exp(-t * 140) + sin(2 * Math.PI * 140 * t) * 0.5 * kotlin.math.exp(-t * 45)).toFloat()
        }
    }

    private fun whirrSound(rate: Int): FloatArray {
        val n = (rate * 0.32).toInt()
        val out = FloatArray(n)
        val r = kotlin.random.Random(3)
        var lp = 0.0; var bp = 0.0
        for (i in 0 until n) {
            val x = r.nextDouble() * 2 - 1
            lp += 0.25 * (x - lp); bp += 0.5 * (lp - bp)
            val env = minOf(1.0, i / (rate * 0.03)) * minOf(1.0, (n - i) / (rate * 0.08))
            out[i] = ((lp - bp) * 0.9 * env * (0.7 + 0.3 * sin(i * 2 * Math.PI * 38 / rate))).toFloat()
        }
        return out
    }
}
