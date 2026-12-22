# panorama — method

**Status: approved by the owner, 2026-11-25.** How panorama is specified, tested, built and
released. It is drome's method (drome's `code/PLAN.md`) made lighter, as the owner chose on
drome's OQ-79: panorama's own specs, numbered here, its own tester and coder, and drome's tool
specification with `drome tool check` as its gate. The owner's choices are at the end.

## What is kept from drome, and what is dropped

Kept, because they are what makes the result trustworthy:

- **Specs before code.** Every requirement (FS) says what passes it; every scenario (BS) is
  Gherkin and tests at least one requirement.
- **Tests before code, by another session.** The tester writes the steps from the specs; the
  coder makes them pass and cannot change them.
- **The owner approves** the specs, the tests and each close. An approval is a tag that never
  moves.
- **Open questions in one file**, `OPEN.md`, decided by the owner before they are specified.

Dropped, because panorama is one small program:

- **No sections and areas.** The specs have two parts (below), and a batch of work is named by
  its tag.
- **No ARCHITECTURE.md.** [DESIGN.md](DESIGN.md) says how it is made, and gains an "As built"
  paragraph at each close.
- **No use-case layer, no wiki.** A close updates `README.md`.

## The two parts

| Part | What it specifies | How it is tested |
|---|---|---|
| **1. The service** | the protocol, tokens and threads, entries, the waiting read, artifacts, erasure, what survives a restart | scenarios against the core, started on the test machine with no phone; and `drome tool check` |
| **2. The app** | the screens, the camera, speech, reading aloud, the background service, notifications | a run on the test phone, by a written procedure, with a note of what was seen |

A requirement of part 2 has a `Verify` line as any other; what runs it is a person with the
phone, or `adb` where it can stand in. Part 1's scenarios are also run against the app on the
phone, through `adb forward`, at each close: the same service must pass on both.

## Layout

```
DESIGN.md  METHOD.md  OPEN.md  README.md
specs/FUNCTIONAL-SPECS.md      FS-1 onwards, each with Verify and its scenarios
specs/BEHAVIOUR-SPECS.md       BS-1 onwards, Gherkin, tagged @FS-n and @part-1 or @part-2
core/                          Kotlin on the JVM: the service
app/                           the Android app around it
test/features/                 generated from BEHAVIOUR-SPECS.md, never edited by hand
test/steps/  test/doubles/     the tester's
test/runs/                     notes of runs on the phone
test/GATE                      the scenarios that are closed
tools/                         the checks, the briefs of the two roles
.gitea/workflows/              CI
```

## The gate

A push to `main`, and a pull request before it merges, must show all of:

1. **The spec checks pass**: numbering, every FS with a scenario, the Gherkin, the features equal
   to the specs.
2. **Every scenario of a closed batch passes** against the core.
3. **`drome tool check` writes no `fail`** against the core, for rules T-1 to T-12 and T-14. The
   check is one drome's, pinned in this repository by `tools/drome.pin`, as drome pins a tool
   (OQ-79, choice 3a): a release by its version and digest once drome has one with the tool
   check, and until then a build of drome's main by its commit and the binary's digest. CI
   refuses a binary whose digest is not the pinned one (`tools/specs/drome_bin.py`); the
   environment variable `DROME_BIN` names another build for a branch or a run by hand.
4. **The coder's own tests pass** (`gradle test`).

Scenarios of the batch being built may fail until it closes. A batch closes when its scenarios
pass, the part-2 run on the phone is noted under `test/runs/`, and the owner says so; its
scenarios are then added to `test/GATE`, by their numbers.

## The sequence for a batch

0. The owner's session writes the specs; the owner approves; they are tagged `specs-v<n>`.
1. The tester generates the features, writes steps and doubles, and opens a pull request from
   `tests/<batch>`. Every scenario fails, and for the right reason. A step that cannot be
   written as the specs say makes the tester stop and ask.
2. The coder builds on `build/<batch>` until the scenarios and the tool check pass, and opens
   one pull request. It changes nothing under `test/`, `specs/`, `tools/`, `.gitea/`, nor this
   file; a check on the pull request refuses one that does.
3. The run on the phone, by the owner's session with the owner holding the phone.
4. The close: "As built" in DESIGN.md, `test/GATE`, `README.md`, and a release where one is due.

## Releases

A release is the tag `panorama-v<version>` on `main`. CI builds from it the app (APK) and the
core as a server that runs with no phone, and the release names each file with its SHA-256.
drome, if its suite ever takes panorama, pins that version and digest.

What a drome keeps by digest when it installs panorama (drome's TOOLS.md, after T-16) changes
only with a new version: each tool's description and parameters, the template
(`specs/drome/tool.yaml`) and the skill (`specs/drome/skills/`). A batch that changes any of
them says so, and its close is followed by a release whose notes say to install panorama again.
drome reads the template and the skill only when it installs, and refuses a call
(`tool-changed`) only when a tool's description or parameters change, so nothing else tells a
drome's owner (found 2026-11-27, after `specs-v18`).

The release workflow (`.gitea/workflows/release.yaml`) builds from the tag and keeps the files
with `SHA256SUMS` as the run's artifact. The owner's session makes the Gitea release from them,
with each file's SHA-256 in its notes. The APK is the debug build, as for the phone runs.

## Bugs and questions

A defect is an issue of this repository on Gitea. A question about what panorama should do is
written in `OPEN.md` first. What panorama needs of drome (a release to pin, a model that is
shown a photo) is asked of drome's coordinating session, and written in drome's OPEN.md by it.

## Chosen

The owner approved this file and took the first choice, (a), in each of the five, 2026-11-25:
"Yes, approve it". The others are kept as what was weighed.

1. **The role accounts.** (a) drome's two, `drome-tester` and `drome-coder`, given access to this
   repository, with clones at `C:\Projects\panorama-tester` and `C:\Projects\panorama-coder`;
   (b) two new accounts for panorama.
2. **The scenarios' language.** (a) `behave` in Python, as drome's: the service is tested from
   outside over HTTP, the tester's way of working carries over, and the same suite runs against
   the phone; (b) tests in Kotlin beside the code, which the coder's language would then judge.
3. **Where CI runs.** The machine is `drome-ci`, for CI and for the role sessions' own runs,
   while `drome-ci-2` carries drome's fixes (the owner, 2026-11-25). (a) On drome's Linux runner, with a JDK and Android's command-line SDK
   installed there, so that every push builds the app as well as the core; (b) the core alone in
   CI, and the app built on the desktop by hand at a release.
4. **Who coordinates.** (a) A session of its own for panorama, working in `C:\Projects\panorama`
   as the owner's session does for drome; (b) drome's coordinating session, for both.
5. **The drome that is pinned.** drome's one release, `drome-v0.1.0`, has no tool check. (a) Ask
   drome's coordinating session for a release once batch fixes-17 closes, and pin it; until then
   `DROME_BIN` names a build of drome's main; (b) build drome from a pinned commit in panorama's
   CI. **Amended the same day**: the owner's answer on a drome release at fixes-17's close was
   "Not yet", with no date, and the owner then chose ("Yes, pin a build") that main's CI is
   judged meanwhile by a build of drome's main pinned by commit and digest, built once and kept
   on the test machine. Also weighed: BS-1 left out of the gate until a release, which would
   weaken the gate while the service is built.
