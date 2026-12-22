# Runs on the phone

A scenario of part 2 is a procedure: a person does it with the test phone, and a desktop reaches
the phone over USB. What was seen is written here, one note for each run, and a scenario enters
`test/GATE` only when a note gives it as seen ([METHOD.md](/METHOD.md), "The two parts" and "The
sequence for a batch", step 3).

A run is done by the owner's session with the owner. The session does over `adb` what `adb` can
do, and says so in the note; the owner does the rest: unlocking the phone, speaking, listening,
pointing the camera and turning the phone.

## A note

One file, `<date>-<batch>.md` (`2026-11-26-app-1.md`), written as the run goes and never changed
afterwards: a later run is a new note.

```markdown
# Run <date>, batch <batch>

- **App:** the APK of commit <sha>, SHA-256 <digest>, from CI's run <number>.
- **Phone:** <model>, Android <version>, <what was set for the run>.
- **Desktop:** adb <version>; the forwarded addresses.
- **Who:** <the session>, with the owner.

## Part 1's suite against the phone (BS-19)

<behave's own summary: passed, failed, skipped, and which were skipped>

## Scenarios

| Scenario | Result | By | What was seen |
|---|---|---|---|
| BS-20 | seen / not seen / not run | adb / the owner / both | one line, with a screenshot's name where there is one |

## Not seen, and why

<each scenario that was not seen: what happened instead, and the issue opened for it>

## Notes

<what the run showed that no scenario asks: ColorOS's settings that had to change, timings>
```

- **Seen** is every `Then` of the scenario, as it is written. One that did not hold makes the
  scenario **not seen**, with what happened instead.
- **Screenshots** go under `<date>-<batch>/`, named by scenario (`bs-21-token-shown.png`). One
  that shows a token is not kept: say that it was seen, and leave the picture out.
- **A scenario that is not seen** is an issue of this repository, and the batch is not closed
  on it.
