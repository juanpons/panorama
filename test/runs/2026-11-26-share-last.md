# Run 2026-11-26, batch share-last

- **App:** the debug APK of pull request 15's head `38ef199` (merged as `main` `29eb69f`),
  SHA-256 `c43f59a1eded1d8975230e6f199df3313afd26872de1fb3d18b29db260794dfb`, from CI's
  artifact `app-38ef199…`. Installed with `adb install -r` over the build of
  `fixes-listen-share`.
- **Phone, who:** as in `2026-11-26-listen-share.md`: the OPPO on USB with `adb forward`, the
  coordinating session as the connection `claude`, and the owner. `bench` was added and removed
  by the owner during the run.

Only what `specs-v16` changed was run: BS-41's one minute, and BS-42's shares.

## Scenarios

| Scenario | Result | By | What was seen |
|---|---|---|---|
| BS-41 | seen, for what changed | the owner | see below |
| BS-42 | seen | the owner, adb | see below |

**BS-41.** With "Keep listening" on in `claude`'s conversation and the home screen in front,
the owner stayed silent and heard "panorama stopped listening" after about a minute.

**BS-42.** With "Keep listening" off since then, a screenshot shared to panorama went to
`claude` with no question (entry 50; entry 51 was a retry of the same share). With `bench`
added and its conversation's screen opened last, a share went to `bench` with no question
("sent to bench"; `bench`'s entries went with it when it was removed). With `bench` removed, a
share asked under "Touch a connection to send the picture", and touching `claude` sent it
(entry 52, the main screen showing `claude` alone). The owner: "Done, as expected".

## Faults

None.
