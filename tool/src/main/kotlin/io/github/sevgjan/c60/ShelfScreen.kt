package io.github.sevgjan.c60

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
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
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The shelf (EJECT): tap a tape to put it in the deck, or make a new one. */
class ShelfScreen(sealed: SealedLightActivity, private val deck: DeckViewModel) : SimpleLightScreen<Unit>(sealed) {
    private val scope = kotlinx.coroutines.MainScope()
    private var alive = true
    private var naming = false
    override fun onScreenDestroy() { alive = false; scope.cancel() }

    /** NEW TAPE: name it, choose its songs, and it goes in the deck. */
    private fun newTape() {
        if (naming) return
        naming = true
        editText(title = "Name the new tape", text = "", singleLine = true, submitLabel = "NEXT") { r ->
            naming = false
            // Only for this shelf, still open: a late answer from the keyboard makes nothing.
            if (alive && r is LightTextEditResult.Submitted) {
                deck.newTape(r.text.trim())
                // After the keyboard's screen has closed, or closing it would take this one with it.
                scope.launch { delay(450); navigateTo(screenFactory = { AddScreen(it, deck) }, resultCallback = { goBack(Unit) }) }
            }
        }
    }

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val shelf by deck.shelf.collectAsState()
        LightTheme(colors = themeColors) {
            Column(Modifier.fillMaxSize().background(LightThemeTokens.colors.background)) {
                LightTopBar(
                    leftButton = LightBarButton.LightIcon(icon = LightIcons.BACK, onClick = { goBack(Unit) }),
                    center = LightTopBarCenter.TwoLineDetail("Tapes", "tap one to play it"),
                )
                LightScrollView(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 1f.gridUnitsAsDp())) {
                    shelf.tapes.forEach { t ->
                        Row(
                            Modifier.fillMaxWidth().lightClickable { deck.select(t.id); goBack(Unit) }.padding(vertical = 0.5f.gridUnitsAsDp()),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Canvas(Modifier.fillMaxWidth(0.38f).aspectRatio(1.56f)) { cassette(t.copy(side = 0, posMs = 0), 0f, t.look) }
                            Column(Modifier.weight(1f).padding(start = 0.8f.gridUnitsAsDp())) {
                                LightText(text = t.name, variant = LightTextVariant.Copy, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                LightText(text = if (t.empty) "blank" else "${t.list.size} songs · ${Tape.clock(t.length)}", variant = LightTextVariant.Fine, lighten = true, maxLines = 1)
                                if (t.id == shelf.current) LightText(text = "IN THE DECK", variant = LightTextVariant.Fine, modifier = Modifier.padding(top = 0.2f.gridUnitsAsDp()))
                            }
                        }
                    }
                }
                LightBottomBar(listOf(LightBarButton.Text(text = "NEW TAPE", onClick = ::newTape)))
            }
        }
    }
}
