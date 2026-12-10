package io.github.sevgjan.c60

import android.Manifest
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.checkPermission
import com.thelightphone.sdk.rememberPermissionRequestLauncher
import com.thelightphone.sdk.shared.LightServiceMethod
import com.thelightphone.sdk.shared.asKotlinResult
import com.thelightphone.sdk.textentry.LightTextEditResult
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightScrollView
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Choosing songs for the tape in the deck. ALBUMS, ARTISTS and SONGS (A to Z) arrange what's on the
 * phone; FIND looks for a word in titles, artists and albums. Tap a song to put it on the end of the
 * tape (tap it again to take it off); open an album or artist to add it all, in order.
 */
class AddScreen(sealed: SealedLightActivity, private val deck: DeckViewModel) : SimpleLightScreen<Unit>(sealed) {
    private enum class Tab(val label: String) { Albums("ALBUMS"), Artists("ARTISTS"), Songs("SONGS") }

    private var songs by mutableStateOf(Library.last)
    private var scanned by mutableStateOf(false)
    private var allowed by mutableStateOf(true)
    private var status by mutableStateOf("")
    private var shown by mutableIntStateOf(0)
    private var tab by mutableStateOf(Tab.Albums)
    private var album by mutableStateOf<String?>(null)
    private var artist by mutableStateOf<String?>(null)
    private var query by mutableStateOf<String?>(null)
    // Each list keeps its place while an album or artist is open.
    private val places = Tab.entries.associateWith { ScrollState(0) }

    override fun willShow() { shown++ }

    private fun toggle(s: Song) {
        val t = deck.tape
        if (t.has(s.path)) { deck.change { it.remove(s.path) }; status = ""; return }
        if (t.add(s) == null) { status = "No room left on the tape for that one (${Tape.clock(s.ms)})."; return }
        deck.change { it.add(s) ?: it }
        status = ""
    }

    /** Adds all of [list] that isn't on the tape yet, in order; if it's all there already, takes it off. */
    private fun addAll(list: List<Song>) {
        val t = deck.tape
        if (list.all { t.has(it.path) }) { deck.change { tape -> list.fold(tape) { acc, s -> acc.remove(s.path) } }; status = ""; return }
        val after = t.fill(list)
        deck.change { it.fill(list) }
        val missed = list.count { !after.has(it.path) }
        status = if (missed > 0) "The tape is full: $missed ${if (missed == 1) "song didn't" else "songs didn't"} fit." else ""
    }

    private fun find() = editText(title = "Find a song, artist or album", text = query.orEmpty(), singleLine = true, submitLabel = "FIND") { r ->
        if (r is LightTextEditResult.Submitted) { query = r.text.trim().ifEmpty { null }; album = null; artist = null }
    }

    /** One level up: out of an album, out of an artist, out of a search, then off this screen. */
    private fun up() {
        when {
            album != null -> album = null
            artist != null -> artist = null
            query != null -> query = null
            else -> goBack(Unit)
        }
        status = ""
    }

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val shelf by deck.shelf.collectAsState()
        val t = shelf.now
        val music = rememberPermissionRequestLauncher(Manifest.permission.READ_MEDIA_AUDIO)
        LaunchedEffect(shown) {
            val ok = checkPermission(Manifest.permission.READ_MEDIA_AUDIO).asKotlinResult.map { it.permissionResult == LightServiceMethod.GetPermission.Result.Granted }.getOrDefault(false)
            allowed = ok
            songs = withContext(Dispatchers.IO) { Library.scan(lightContext.filesDir, ok) }
            scanned = true
            if (!ok && shown <= 1) music?.launch()
        }
        val catalog = remember(songs) { Catalog(songs, Library.roots(lightContext.filesDir)) }
        val openAlbum = album?.let { k -> catalog.album(k) ?: catalog.artist(artist.orEmpty()).firstOrNull { it.key == k } }
        val free = "${Tape.clock(t.free())} free on ${t.name}"
        // What the bottom bar's first button adds, and what the top bar says.
        val (title, group) = when {
            openAlbum != null -> openAlbum.title to openAlbum.songs
            artist != null -> artist!! to catalog.artist(artist!!).flatMap { it.songs }
            query != null -> "\"$query\"" to catalog.find(query!!)
            else -> "Add songs" to emptyList()
        }
        LightTheme(colors = themeColors) {
            Column(Modifier.fillMaxSize().background(LightThemeTokens.colors.background)) {
                LightTopBar(
                    leftButton = LightBarButton.LightIcon(icon = LightIcons.BACK, onClick = ::up),
                    center = LightTopBarCenter.TwoLineDetail(title, free),
                )
                if (album == null && artist == null && query == null && songs.isNotEmpty()) Tabs()
                if (status.isNotEmpty()) LightText(text = status, variant = LightTextVariant.Fine, lighten = true, modifier = Modifier.padding(horizontal = 1f.gridUnitsAsDp(), vertical = 0.3f.gridUnitsAsDp()))
                val place = if (album == null && artist == null && query == null) places.getValue(tab) else remember(album, artist, query) { ScrollState(0) }
                LightScrollView(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 1f.gridUnitsAsDp()), scrollState = place) {
                    when {
                        songs.isEmpty() -> Empty()
                        openAlbum != null -> AlbumSongs(openAlbum, t)
                        artist != null -> catalog.artist(artist!!).forEach { a -> AlbumHeader(a, t); a.songs.forEach { s -> SongLine(s, t, numbered = false) } }
                        query != null -> {
                            val found = group
                            Header(if (found.isEmpty()) "Nothing found" else "${found.size} ${if (found.size == 1) "song" else "songs"}")
                            found.forEach { s -> SongLine(s, t, numbered = false, showAlbum = true) }
                        }
                        tab == Tab.Albums -> catalog.albums.forEach { a -> key(a.key) { AlbumLine(a, t) } }
                        tab == Tab.Artists -> catalog.artists.forEach { (name, list) -> key(name) { ArtistLine(name, list, t) } }
                        else -> {
                            var letter = ""
                            catalog.titles.forEach { s ->
                                val l = Catalog.sortKey(s.title).firstOrNull()?.uppercaseChar()?.let { if (it.isLetter()) it.toString() else "#" } ?: "#"
                                if (l != letter) { letter = l; Header(l) }
                                SongLine(s, t, numbered = false)
                            }
                        }
                    }
                }
                LightBottomBar(
                    listOf(
                        when {
                            group.isNotEmpty() && group.all { t.has(it.path) } -> LightBarButton.Text(text = "TAKE ALL OFF", onClick = { addAll(group) })
                            group.isNotEmpty() -> LightBarButton.Text(text = "ADD ALL", onClick = { addAll(group) })
                            else -> LightBarButton.Text(text = "FIND", onClick = ::find)
                        },
                        LightBarButton.Text(text = "DONE", onClick = { goBack(Unit) }),
                    ),
                )
            }
        }
    }

    @Composable
    private fun Tabs() {
        Row(Modifier.fillMaxWidth().padding(horizontal = 1f.gridUnitsAsDp(), vertical = 0.2f.gridUnitsAsDp())) {
            Tab.entries.forEach { k ->
                Column(Modifier.weight(1f).lightClickable { tab = k; status = "" }, horizontalAlignment = Alignment.CenterHorizontally) {
                    LightText(text = k.label, variant = LightTextVariant.Fine, lighten = k != tab)
                    Box(Modifier.padding(top = 4.dp).width(2.4f.gridUnitsAsDp()).height(3.dp).background(if (k == tab) Color.White else Color.Transparent))
                }
            }
        }
    }

    @Composable
    private fun Empty() {
        val text = when {
            !scanned -> "Finding songs…"
            else -> "No songs yet. On a computer, open the Tool Manager and put music in C60 › Music; folders are kept as albums. Songs in Light’s Music tool show up here too" + (if (!allowed) ", once you allow music access." else ".")
        }
        LightText(text = text, variant = LightTextVariant.Copy, lighten = true, modifier = Modifier.padding(top = 0.8f.gridUnitsAsDp()))
    }

    /** "ADDED" when it's all on the tape, "2 OF 6" when some is. */
    private fun mark(list: List<Song>, t: Tape): String? {
        val n = list.count { t.has(it.path) }
        return when { n == 0 -> null; n == list.size -> "ADDED"; else -> "$n OF ${list.size}" }
    }

    @Composable
    private fun AlbumLine(a: Album, t: Tape) {
        Row(Modifier.fillMaxWidth().lightClickable { album = a.key; status = "" }.padding(vertical = 0.4f.gridUnitsAsDp()), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                LightText(text = a.title, variant = LightTextVariant.Copy, maxLines = 1, overflow = TextOverflow.Ellipsis)
                LightText(text = listOf(a.artist, "${a.songs.size} ${if (a.songs.size == 1) "song" else "songs"}").filter { it.isNotBlank() }.joinToString(" · "), variant = LightTextVariant.Fine, lighten = true, maxLines = 1)
            }
            mark(a.songs, t)?.let { LightText(text = it, variant = LightTextVariant.Fine, modifier = Modifier.padding(start = 0.5f.gridUnitsAsDp())) }
        }
    }

    @Composable
    private fun ArtistLine(name: String, list: List<Song>, t: Tape) {
        val albums = list.map { it.album }.filter { it.isNotBlank() }.distinct().size
        Row(Modifier.fillMaxWidth().lightClickable { artist = name; status = "" }.padding(vertical = 0.4f.gridUnitsAsDp()), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                LightText(text = name, variant = LightTextVariant.Copy, maxLines = 1, overflow = TextOverflow.Ellipsis)
                LightText(text = listOfNotNull(if (albums > 0) "$albums ${if (albums == 1) "album" else "albums"}" else null, "${list.size} ${if (list.size == 1) "song" else "songs"}").joinToString(" · "), variant = LightTextVariant.Fine, lighten = true, maxLines = 1)
            }
            mark(list, t)?.let { LightText(text = it, variant = LightTextVariant.Fine, modifier = Modifier.padding(start = 0.5f.gridUnitsAsDp())) }
        }
    }

    @Composable
    private fun AlbumSongs(a: Album, t: Tape) {
        LightText(
            text = listOf(a.artist, "${a.songs.size} songs", Tape.clock(a.ms)).filter { it.isNotBlank() }.joinToString(" · ").uppercase(),
            variant = LightTextVariant.Fine, lighten = true, modifier = Modifier.padding(top = 0.6f.gridUnitsAsDp(), bottom = 0.1f.gridUnitsAsDp()),
        )
        a.songs.forEachIndexed { i, s -> SongLine(s, t, numbered = true, n = if (s.track > 0) s.track else i + 1, showArtist = s.artist != a.artist) }
        LightText(text = "Tap a song to put it on the end of the tape; tap it again to take it off.", variant = LightTextVariant.Fine, lighten = true, modifier = Modifier.padding(vertical = 0.8f.gridUnitsAsDp()))
    }

    /** An album's name over its songs, in an artist's list; tap it to open the album. */
    @Composable
    private fun AlbumHeader(a: Album, t: Tape) {
        Row(Modifier.fillMaxWidth().lightClickable { album = a.key }, verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) { Header(a.title) }
            mark(a.songs, t)?.let { LightText(text = it, variant = LightTextVariant.Fine, modifier = Modifier.padding(bottom = 0.1f.gridUnitsAsDp())) }
        }
    }

    @Composable
    private fun SongLine(s: Song, t: Tape, numbered: Boolean, n: Int = 0, showAlbum: Boolean = false, showArtist: Boolean = true) {
        val detail = listOfNotNull(if (showArtist) s.artist.ifBlank { null } else null, if (showAlbum) s.album.ifBlank { null } else null, Tape.clock(s.ms)).joinToString(" · ")
        Row(Modifier.fillMaxWidth().lightClickable { toggle(s) }.padding(vertical = 0.4f.gridUnitsAsDp()), verticalAlignment = Alignment.CenterVertically) {
            if (numbered) LightText(text = "$n", variant = LightTextVariant.Copy, lighten = true, modifier = Modifier.width(1.3f.gridUnitsAsDp()))
            Column(Modifier.weight(1f)) {
                LightText(text = s.title, variant = LightTextVariant.Copy, maxLines = 1, overflow = TextOverflow.Ellipsis)
                LightText(text = detail, variant = LightTextVariant.Fine, lighten = true, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (t.has(s.path)) LightText(text = "ADDED", variant = LightTextVariant.Fine, modifier = Modifier.padding(start = 0.5f.gridUnitsAsDp()))
        }
    }
}
