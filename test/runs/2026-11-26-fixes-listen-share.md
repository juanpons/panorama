# Run 2026-11-26, batch fixes-listen-share

- **App:** the debug APK of pull request 14's head `9053f95` (merged as `main` `0880ea9`),
  SHA-256 `d5325cf79800e9b9f7becccf85a60bb1ef83555838bd4bca39fa3d4f30a4934e`, from CI's
  artifact `app-9053f95…`. Installed with `adb install -r` over the build of `listen-share`.
- **Phone, who:** as in `2026-11-26-listen-share.md`: the OPPO on USB with `adb forward`, the
  coordinating session as the connection `claude`, and the owner.

Only what `specs-v15` changed was run: BS-41's "Stop" and its minutes of silence, and BS-42's
list.

## Scenarios

| Scenario | Result | By | What was seen |
|---|---|---|---|
| BS-41 | seen, for what changed | the owner, adb | see below |
| BS-42 | seen, for what changed | the owner, adb | see below |

**BS-41.** With "Keep listening" on and the home screen in front, the shade showed "Listening
for claude" on its own, its "Stop" seen without expanding anything. Touching it stopped the
listening: "third part" was not sent. Switched on again, with the home screen in front and
silence, "panorama stopped listening" was heard, and "fifth part", said after, was not sent. The
conversation gained nothing after entry 48.

**BS-42.** With "Keep listening" off, a screenshot shared to panorama asked under "Touch a
connection to send the picture"; touching `claude` sent it ("sent"), as entry 49, a JPEG of the
home screen, upright.

## Faults

None. The three found in `2026-11-26-listen-share.md` are fixed.

## Asked by the owner after the run

- "i would prefer if it just sends to the connection that is open": a share goes to the
  conversation opened last (`specs-v16`, FS-40).
- "2 min is too long": one minute of silence away from the screen (`specs-v16`, FS-39).
