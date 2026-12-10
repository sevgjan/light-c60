# C60

A cassette for your own music on the Light Phone III. Record two sides of up to thirty minutes from your songs, then listen in order. There is no skip button: the scroll wheel winds the tape, and winding takes time.

<p align="center">
  <img src="screenshots/playing.png" width="240" alt="Side A playing, the fourth song">
  <img src="screenshots/record.png" width="240" alt="Recording a tape called Late summer">
  <img src="screenshots/sideb.png" width="240" alt="Side B, where side A's tape ended">
</p>

- **The deck keys** at the bottom work like a real deck: **REW** and **F.FWD** wind while you hold them, **PLAY** and **PAUSE** latch down (with a lamp), **STOP** releases them and takes the tape back to the start of the song, **FLIP** turns the tape over and **EJECT** takes the tape out to record it.
- **Record a tape (EJECT):** the tape is listed side by side; below it, the songs you can add. Tap a song to record it onto the tape, tap one on the tape to take it off. Side A fills first, then side B, thirty minutes each, like a C60. **FILL** records everything else in order, folder by folder, and a blank tape filled from one folder takes its name. Tap the name at the top to label it. **ERASE** starts a blank tape.
- **Songs** come from the tool's Music folder, which you fill from a computer through the Tool Manager, and, with music access, from Light's own Music tool and the phone's Music folder.
- **Four cassettes:** tap the name at the top left to switch between Classic, Chrome, Stripes and Clear. The reel with less tape on it turns faster, as on a real deck.
- The big number is where the head is on this side, from 0:00 to 30:00; below it, how much tape is left.
- **Play** with **PLAY** or by pressing the wheel (pressing it again pauses); it keeps playing with the screen off.
- **Wind** by turning the wheel or dragging across the cassette: twelve seconds of tape a click, with the whirr. The counter and both reels move with it, and winding runs from one song into the next.
- **FLIP** turns the cassette over, with the turn and the clack. As on a real cassette, side B starts where side A's tape ended, so flipping half way leaves you half way through side B.
- The volume keys set the media volume while the tool is open, not the ringer.

## Privacy

No account, no tracking, no analytics, no ads and no network access. Your music stays on the phone. Permissions: music access (optional, to use Light's Music tool songs).

## License

MIT, see `LICENSE`.

## Build

This repo holds only the `tool/` module. Copy it into a checkout of [light-sdk](https://github.com/lightphone/light-sdk), replacing its `tool/`, then:

```sh
./gradlew :tool:testDebugUnitTest :tool:assembleRelease
```
