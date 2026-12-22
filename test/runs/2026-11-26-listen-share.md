# Run 2026-11-26, batch listen-share

- **App:** the debug APK of pull request 13's head `d853a17` (merged as `main` `b030df8`),
  SHA-256 `aec0396eb0af508c5e455b1fadbe9537210a3326dfcd8210fff36947c37122cb`, from CI's artifact
  `app-d853a17…`. Installed with `adb install -r` over the build of `links`.
- **Phone:** OPPO Find X5 Lite (CPH2371), Android 13, ColorOS, on USB. The desktop reached the
  connections' port through `adb forward tcp:8770 tcp:8770`.
- **Who:** the coordinating session, which posted and read as the connection `claude` (the
  token held by Claude's own configuration, never printed), with the owner, who spoke, looked,
  and shared. Claude's chat was connected as the same connection and answered what it read.

Only BS-41 and BS-42 were run, the scenarios this batch adds. The phone was not in airplane
mode. The photos' files were read from the app's storage with `adb exec-out run-as`.

## Scenarios

| Scenario | Result | By | What was seen |
|---|---|---|---|
| BS-41 | seen, with two faults | the owner, adb | see below |
| BS-42 | seen | the owner, adb | see below |

**BS-41.** "Keep listening" was switched on in `claude`'s conversation's screen, and "Look:
https://example.com" was posted (entry 28). The owner touched the link: with the browser in
front, "This page does not look good" was added as a `voice` entry (29), and Claude's chat
answered it. The notification shade showed "Listening for claude"; touching it opened the
conversation, whose switch was still on. Switched off on the screen, "third part" was not sent.
Switched on again, with the home screen in front and the phone's screen turned off (Android
logged `SCREEN_OFF` at 20:37:16) and on, "fourth part" was not sent, and the listening service
was gone. The shade's "Stop" could not be touched (fault 1), and voices around the phone were
sent (fault 2).

**BS-42.** With "Keep listening" on and the home screen in front, a screenshot shared from its
thumbnail's "Share" to panorama was sent with no question (entry 47, "Picture sent to claude");
ColorOS's screenshot editor, the app shared from, was then in front. With it off, a second
screenshot shared the same way asked "Send the picture to", listing `claude`; touching the row
sent it (entry 48), and Photos was then in front. Each is a 1080 × 2400 JPEG with no EXIF (no
rotation asked, no GPS field), only a JFIF and a colour profile block, showing the home screen
upright. The first attempt at the second share ended with nothing sent: the list has only
"Cancel", and touching the row was not found to be the way (fault 3).

## Found

1. **The shade's "Stop" is not shown.** The listening notification carries one action, "Stop"
   (`dumpsys notification`), but ColorOS bundles it with "panorama serves" and shows no action,
   collapsed or expanded. The only ways to stop listening away from the screen were the
   conversation's switch and the phone's screen.
2. **Away from its screen, "Keep listening" sends what anyone near the phone says.** From
   19:15 to 19:35 UTC, sixteen `voice` entries (31 to 46) came from other voices: a person
   speaking to a voice assistant ("Hey Google", "Increase volume", "Volume 20%"), and Spanish
   recognised as English words that make no sense. None was the owner's. Android logged at
   19:41 that its connection to the speech recognition service was lost; nothing was sent
   after, so whether it still listened is not known.
3. **The share's list of connections reads as if it had no send.** "Send the picture to" with a
   list and "Cancel": the owner looked for a "Send", and the first time cancelled.

## Not run

- Sharing several pictures at once.
- Switching "Keep listening" on and off quickly (the coder's warning).
- BS-41 in airplane mode.
