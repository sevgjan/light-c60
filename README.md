# C60

A cassette deck for your own music on the Light Phone III. Make tapes of up to an hour, thirty minutes a side, then play them start to finish. There is no skip button: the tape winds, and winding takes a moment.

<p align="center">
  <img src="screenshots/deck.png" width="240" alt="A tape called Sunday morning playing, in the Stripes design">
  <img src="screenshots/roadtrip.png" width="240" alt="A tape called Road trip playing, in the Chrome design">
  <img src="screenshots/shelf.png" width="240" alt="The shelf of tapes, one in each design">
</p>

**Making a tape.** Press **EJECT**: the cassette pops out and your tapes are on the shelf. **NEW TAPE** asks for a name, then shows your music by **ALBUMS**, **ARTISTS** or **SONGS** (A to Z), or **FIND** a word in titles, artists and albums. Tap songs in the order you want them, or open an album or artist and **ADD ALL**; albums keep their track order. **DONE**, and the tape drops into the deck. Tap any tape on the shelf to play it instead.

**Listening.** **PLAY** (or press the wheel) and the tape plays to the end of side A, winds off, turns itself over and plays side B, like an auto-reverse deck. It keeps playing with the screen off.

- **The keys** work like a real deck's: **REW** and **F.FWD** wind while you hold them, **PLAY** and **PAUSE** latch down with a lamp, **STOP** releases them and goes back to the start of the song, **FLIP** turns the cassette over (and keeps playing), **EJECT** opens the shelf.
- **Winding** also works with the scroll wheel or by dragging across the cassette, twelve seconds of tape a click, with the whirr.
- **SONGS** shows the tape's card: side A, side B. Tap a song and the deck winds to it, turning the tape over if it's on the other side.
- **EDIT** (in SONGS): drag the lines to change the order, tap the cross to take a song off (with UNDO), tap the cassette to change its design (Classic, Chrome, Stripes, Clear), tap the name to rename it, or delete the tape.
- **Sides fill themselves.** The songs are one list in the order they play; side A takes them until the next one doesn't fit in thirty minutes, and side B takes the rest. As on a real cassette, side B starts where side A's tape ends, so turning over half way through side A leaves you half way through side B.
- **Songs** come from the tool's Music folder, which you fill from a computer with the Tool Manager (C60 › Music), and, with music access, from Light's Music tool and the phone's Music folder. Albums come from the files' tags, or from their folder when they have none; what each file holds is read once and remembered, so a big library opens quickly.
- The volume keys set the media volume while the tool is open, not the ringer.

## Privacy

No account, no tracking, no analytics, no ads and no network access. Your music stays on the phone. Permissions: music access (optional, for the songs in Light's Music tool and the phone's Music folder) and keeping the phone awake while a tape plays.

## License

MIT, see `LICENSE`.

## Build

This repo holds only the `tool/` module. Copy it into a checkout of [light-sdk](https://github.com/lightphone/light-sdk), replacing its `tool/`, then:

```sh
./gradlew :tool:testDebugUnitTest :tool:assembleRelease
```

---

More tools for the Light Phone III: [lp3.sevgjan.dev](https://lp3.sevgjan.dev)
