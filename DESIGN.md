# panorama — design

**Status: the design, its choices made by the owner, 2026-11-25. Nothing is specified or built.**
This is the repository's first document. What the owner decided is under "Decided" and "Chosen".
How the work is done is in
[METHOD.md](METHOD.md). Specs follow, and code follows the specs.

## What panorama is

Panorama is an Android app that puts a person and their phone within reach of an agent. The
person sends photos and speaks; the agent reads them as numbered entries. The agent sends text and
images; the phone shows them and reads the text aloud.

It is a **tool** in drome's sense: a server of the Model Context Protocol (MCP), and nothing else.
drome calls it through a `Tool` manifest, and any other MCP client, such as Claude Code, calls it
with no drome. It does not know drome: no labels, no jobs, no unit protocol. Its contract is
drome's tool specification, `specs/TOOLS.md` in drome's repository, rules T-1 to T-14.

It is modelled on the agora, drome's conversation service: numbered messages, a read that waits,
a token for each caller, erasure that keeps the number. It differs in two things: an entry may
carry a picture, and the other side of every thread is the person holding the phone.

## Decided

- **What it does** (the owner, 2026-11-24): "an android app that serves camera pictures and voice
  transcripts as MCP calls and displays and reads messages and images shared by the caller".
- **A drome tool, called both ways** (the owner, 2026-11-24): "it should both work called from
  drome or called directly from Claude Code".
- **The person sends** (the owner, 2026-11-24): "sending photos and voice should be initiated by
  the user". A caller cannot start the camera or the microphone.
- **The agora as a source of ideas** (the owner, 2026-11-24).
- **A repository of its own, and a lighter gate** (the owner, 2026-11-25; drome's OPEN.md,
  OQ-79): panorama has its own specs, numbered here, with its own tester and coder. Its gate is
  TOOLS.md and `drome tool check`. If drome's suite ever needs panorama, it takes a release pinned
  by digest, so panorama publishes releases with a version and a digest.
- **This document first** (the owner, 2026-11-25): the design is written here, not as a question
  in drome's OPEN.md.
- **Connections, shaped as a messaging app** (the owner, 2026-11-26, after the first run on the
  phone): "callers should be connections", renamed everywhere; "this is conceptually similar to
  whatsapp: main screen lists the connections and marks if there is any message you have not
  seen yet ... deleting the connection removes everything about this connection". A "thread" is
  now a connection's **conversation**. The person may send first; panorama calls no one. In the
  specs from `specs-v6`; the rest of this document, written before, still says "caller" and
  "thread" for the same things.
- **A conversation's screen in three parts, and a Messages screen** (the owner, 2026-11-26, before batch
  `app-2`): "a split screen, where at the top half you see the camera and you can send a picture
  just by tapping on it. at the middle you have a mike button ... with an option to keep it open
  which then always listens, starts recording when you speak and sends the recording when you
  stop talking. in the bottom half, you see what the session sends back ... then you should have
  a separate history screen that shows you the full message scroll." That screen is named
  **Messages** (the owner: "should not be called History, better Messages or something
  else"); the tool `messages` keeps its name. Photos and transcripts
  are sent without a "Send" before them; what is sent from the microphone is still its
  transcript (FS-10). In `specs-v7`, approved 2026-11-26 (FS-21 to FS-29, FS-32, FS-33).

## The interface

### Two tools

Named as the agora names them, so that a model that knows one knows the other.

| Tool | Arguments | Answers |
|---|---|---|
| `post` | `text`, `image` (an artifact, T-11), `speak` (true where not given); at least one of `text` and `image` | `{"seq": <n>}` |
| `messages` | `after` (0 where not given), `wait` (seconds) | the entries above `after`, in order |

An entry is `{"seq", "from", "at", "kind", "text", "image"}`:

- `seq` counts from 1 in its thread, without gaps.
- `from` is `person`, or the name of the caller's token.
- `kind` is `text`, `voice` or `photo`. A `voice` entry's `text` is the transcript; no audio is
  kept or served.
- `image` is `{"artifact": "sha256:<hex>", "bytes": <n>, "mediaType": ...}`, present on a photo
  and on a caller's post that carried one.

### What a caller cannot do

There is no tool that takes a picture or listens. The person opens the app, shoots or holds a
button to talk, and the entry is added. A caller learns of it at its next `messages`.

### Taken from the agora

- **One post, once.** A `post` whose `_meta` holds a `drome/idempotencyKey` the thread has
  already taken answers that entry's number and adds nothing (as FS-817 of drome's specs).
- **A read that waits.** `messages` with `wait` and nothing above `after`: to a call that declares
  MCP's tasks, a task that completes at the next entry; to one that does not, the read is held for
  `wait` seconds, 300 at most (as FS-819). So T-6 to T-10 bind panorama.
- **A token for each caller.** Made on the phone, shown once, kept as its SHA-256. A request
  without one is answered 401. The token names the caller, and so the thread.
- **Erasure keeps the number.** The person erases an entry on the phone; `messages` then gives it
  with `erased: true` and no text or image, and its artifact is removed (as FS-822).

### Pictures

- **A photo the person took** is named in the result's `structuredContent` as an artifact, served
  by `GET /artifacts/<hex>` (T-11, T-12); drome fetches it by digest. The result also holds an
  image block, the photo scaled down, so that a client with no artifact routes sees it in the
  call's answer.
- **An image for the phone** is sent with `PUT /artifacts/<hex>` and named in `post`. drome does
  this itself. Claude Code does it with one HTTP request from its shell. TOOLS.md also lets an
  endpoint tool take a file from a folder (`--files`); a phone has no such folder to share, so
  panorama does not offer it.

### Both revisions

Panorama answers MCP's revision 2026-07-28 with no handshake (T-1 to T-3) and the revision
2025-06-18 with `initialize` (T-14). It is an endpoint tool only: an Android app cannot be an
image drome starts, so T-13 does not bind it.

## What drome decides, not panorama

As for any tool (TOOLS.md, "What drome decides, not the tool"): the class of each `Tool`
(`messages` reads; `post` changes what a phone shows and says, which its adopter would likely
declare `acts`), the labels of what it returns, custody, and the credential, which is the caller's
token.

## On the phone

- **One screen per thread**, as a messaging app: the entries, a camera button, a hold-to-talk
  button, a text box. A list of threads, one per caller.
- **Reading aloud** with Android's text-to-speech when a post arrives with `speak`; a mute switch
  is the person's.
- **Transcripts** from Android's on-device speech recogniser, behind an interface so another can
  replace it.
- **The server runs while the app is closed**, as a foreground service with a notification, since
  a job may post or wait at any hour. An arriving post raises a notification.
- **What it holds survives a restart**: entries and tokens in SQLite, artifacts as files named by
  digest. A waiting read's task does not (amended at part 1's close, 2026-11-25; "As built").

## How it is built

- **Kotlin, in two modules.** A core on the plain JVM: the protocol, the store, tasks, the
  artifact routes, served over HTTP. An Android app around it: the screens, the camera, speech,
  the service.
- **The protocol is written by hand**, on Ktor, with the agora's `server.rs` as the model. Whether
  the MCP Kotlin SDK speaks 2026-07-28 is not checked, and is to be before specs.
- **Tests without a phone.** The core starts as a server on the test machine, where panorama's
  scenarios and `drome tool check` run against it. The camera, speech and reading aloud are shown
  by a run on a phone, written up as a note.
- **Releases.** Each has a version, and gives two files with their digests: the app (APK) and the
  core as a server that runs with no phone, which is what drome's suite would pin.
- **A released drome is needed.** `drome tool check` is drome's binary, and drome's one release
  tag, `drome-v0.1.0` (2026-10-13), has neither it nor TOOLS.md. Panorama's gate waits for a
  newer drome release.

## The test phone

An OPPO Find X5 Lite (CPH2371), Android 13 (API 33), arm64, reached over USB with `adb` from the
desktop since 2026-11-24. Android 13 is the first version with the on-device recogniser, so it is
the lowest panorama would support.

## Chosen

The owner took the first choice, (a), in each of the six, 2026-11-25: "Yes, all first choices".
The others are kept as what was weighed.

1. **Where the server runs.** (a) On the phone, as the owner described it: one program, no other
   host, a tool any client reaches. It needs a fixed address (a DHCP reservation, or Tailscale),
   and an exemption from ColorOS's battery optimisation, which otherwise stops background
   services; when the phone is not reached, drome's attempt fails as transient, as with an agora
   not reached (FS-827). (b) A server on homelab with the app as its client: always reached, at
   the cost of a second protocol between the two and no tool without that host.
2. **Threads.** (a) One per caller's token: a drome job and a Claude Code session never read each
   other's entries, and the person speaks into the thread that is open. (b) One feed all callers
   share. (c) Named conversations a caller creates and joins, as the agora's.
3. **A photo before a drome model.** (a) Panorama gives the photo as an artifact and an image
   block, and that is all: a node passes the artifact on, and whether a model is shown it is a
   question for drome's OPEN.md, opened when a use needs it. (b) That question is opened now, and
   panorama's first use waits for it. Not checked: whether drome can put an image in a model's
   request today.
4. **The repository.** (a) `gitea/panorama` on the homelab Gitea, beside `gitea/drome`, cloned at
   `C:\Projects\panorama`. (b) Another name or place.
5. **Speech.** (a) Android's on-device recogniser alone in the first version, in the languages
   the owner names. (b) A bundled model (whisper.cpp or the like) from the first, if those
   languages are not served well on the device.
6. **The wire.** (a) Plain HTTP, as `mcp://` is in drome, on the home network or Tailscale only,
   the token being what protects it. (b) TLS on the phone, which drome's `mcp://` does not yet
   speak and would need a scheme for.

**The language the person speaks to it is English** (the owner, 2026-11-25), which the on-device
recogniser serves; so choice 5 stands as (a) with nothing left to say.

## What drome's plug-ins will ask of panorama

Recorded 2026-11-25, at the owner's word, from the owner's choices on drome's OQ-79 that day
(drome's OPEN.md, from "Tools as plug-ins"; relayed by drome's coordinating session). None of
it is specified or built in drome yet, so none of it is in panorama's specs: it is what the
design allows for, and becomes a batch of its own after the app, once drome's specs name the
resource and the call. drome built them in its section 11 (main `f330678`, 2026-11-27, names
as below: the resource `drome://tool.yaml`, `drome install <endpoint>`), and `specs-v17`
specifies panorama's side (FS-41 to FS-43).

- **To drome a `Tool` is a server.** One manifest installs panorama and lists its calls; a node
  or a member is granted `panorama.post`, or `panorama` for every listed call. A call's
  description and parameters are read from panorama itself.
- **Panorama carries its drome template and its skill, and serves them as resources.** The
  template lists `post`, which acts, and `messages`, which reads, each with only what is the
  call's (`class`, `riskClass`, `idempotencyKey`, `targetArg`, `compensation`,
  `timeoutSeconds`); the skill is served under `skill://panorama/`, as drome serves its own.
  They are files panorama carries, not code: panorama still knows nothing of drome. The
  template sets no endpoint, credential, sandbox or resources; those come from the owner's
  install call, and a template that sets them is refused. The names of the template's resource
  and of the install call are not fixed yet.
- **A call's description and parameters do not change within a version.** drome keeps them and
  the skill by digest at installation, and refuses a server that later serves others until it
  is installed again. So they change only with a new `panorama-v<version>`; to go into
  METHOD.md's "Releases" with that batch.
- **Panorama stays an endpoint its owner runs.** drome will let a `Tool` declare that drome
  starts its server and keeps it; panorama's server is the phone, which drome cannot start. The
  core run with no phone could be started so, and nothing needs it today.
- **The skill tells a connection to send web pages, not pictures** (the owner, 2026-11-26,
  after Claude's chat could not post a picture it found: "the skill latter on should explain
  this", then "better the skill tells not to send pictures send web pages instead"). To show the
  person something from the web, a connection posts the address of the web page that shows it,
  which the phone shows as a link the person touches and does not read aloud (FS-38), rather
  than a picture or a picture file's address. `post`'s `image` stays in the tool; the skill
  says why it is not the way: it needs the bytes `PUT` to the artifact route first, which a
  client with MCP alone (such as Claude's chat) cannot do. **Through drome, pictures are the
  better way** (the owner: "if you have drome then it will work better"): drome holds artifacts
  and sends their bytes itself, so a connection that reaches panorama through drome posts the
  picture. The skill says both: through drome, send the picture; with MCP alone, send the web
  page.
- **The skill tells the session to print the messages exchanged, as with the agora** (the owner,
  2026-11-26: "the skill should tell the session to print the messages exchanged, same as in
  agora"). drome's `drome-create-job` has a session relay each new agora message to the person
  as `[<tag>] <text>`. panorama's skill has a session print, in its own transcript, each entry it
  posts and each one it reads with `messages`, marked by who it is from (the connection or the
  person, and the person's photos and spoken entries as such), so whoever watches the session
  sees the conversation as the phone has it.
- **Unchanged:** a session may still connect to panorama directly, as "Decided" requires;
  through drome it would use drome's own `calls` and `call`, with drome attaching the
  credential and fetching artifacts into its store. drome's next release still waits for OQ-79
  to close, so the pinned build of `tools/drome.pin` stays.

## As built

### Batch `service`: part 1, the service (closed 2026-11-25)

Built from `specs-v4` (FS-1 to FS-16, BS-1 to BS-18): the tests by pull request 1 and 2, the
code by pull request 3, closed on `main`'s green run at `03c0fe1`, where 28 of 28 rows pass with
the pinned drome. `test/GATE` lists BS-1 to BS-18. Part 2, the app, is not built: nothing here
has run on a phone.

**What there is**

- **`core/`, Kotlin on the plain JVM** (Java 17 bytecode, built on OpenJDK 21). `./gradlew
  :core:installDist` gives `core/build/install/panorama/bin/panorama`, with `serve`, `caller
  add`, `caller remove` and `person token`.
- **The protocol is written by hand** (`Service.kt`), with the agora as its model: 2026-07-28
  with no handshake, `server/discover` and `-32022`; 2025-06-18 with `initialize`. The MCP
  Kotlin SDK was checked first: its release 0.16.0 (2026-10-27) does not serve 2026-07-28.
- **HTTP on Ktor's CIO engine** (`Http.kt`): `POST /mcp`, the artifact routes under it, and the
  person's side at an address of its own.
- **The store** (`Store.kt`): one SQLite file, `panorama.db`, and each artifact as a file,
  `artifacts/<thread>/<hex>`. A token is kept as its SHA-256. The state directory is made with
  mode 0700.
- **Two interfaces for what a desktop and a phone do differently** (`Seams.kt`): `Sql` (JDBC
  here, Android's own in the app) and `Pictures` (`javax.imageio` here). Nothing else in
  `core/` names JDBC or AWT, so the app gives its own of each.
- **The coder's own tests** are under `core/src/unit/kotlin`, 23 of them, run by `./gradlew
  test`. They are not under `core/src/test` because the coder's settings refuse an edit under
  any folder named `test`.

**Dependencies**, each from Maven Central at a fixed version: Kotlin 2.4.21; Ktor 3.6.2
(`ktor-server-core`, `ktor-server-cio`); `kotlinx-serialization-json` 1.13.0; `sqlite-jdbc`
3.54.1.0; `slf4j-nop` 2.0.20 at run time; `kotlin-test-junit5` 2.4.21 for tests; Gradle 9.9.2 by
the wrapper, whose jar and distribution carry the digests Gradle publishes.

**Where the code decided what the specs left open** (the coder's choices, kept by the owner's
session at the close):

1. **A caller's post is of kind `text`**, with or without an image; `photo` is the person's.
2. **Image blocks are for the person's photos only**, not for an image the caller posted. A
   photo already small enough is still given as a JPEG made anew.
3. **A waiting read's task is kept in memory, and keeps no result.** Each `tasks/get` reads the
   thread again: `completed` once there is an entry above `after`, its result every entry above
   `after` at that moment. A task is forgotten 24 hours after it was last asked about, and at a
   restart; its caller then calls `messages` again and loses nothing. This differs from the
   first design, which kept tasks in SQLite.
4. **A key the thread has taken answers its entry before anything else of the post is looked
   at.**
5. **An empty `text` counts as none.** Arguments the tools do not know are not looked at.
6. **`image` needs both `artifact` and `bytes`**; `bytes` that are not the artifact's size are
   `bad-arguments`.
7. **`drome/class`**: `underspecified` for `bad-arguments`, `message-too-long` and
   `artifact-not-found`; `capability` for `not-an-image`, with the complaint `{"artifact",
   "reason"}`.
8. **A thread is made when its caller is added, and keeps its name.** A caller removed and added
   again under the same name is given the thread that name had, with all it holds.
9. **An artifact is kept once per thread.** Erasing an entry removes its artifact, also one the
   caller sent, unless another entry that is not erased names it. The file is overwritten with
   zeros before it is removed.
10. **The person's side** takes a JPEG or a PNG as a photo (400 otherwise, 413 over 32 MiB); a
    text is `{"kind", "text"}` and nothing else, not empty and 65,536 bytes at most. An entry
    or a thread that is not there is 404; erasing an erased entry is 200.
11. **HTTP statuses the specs do not give**: a JSON-RPC error is 400; a notification 202; a
    request over 1 MiB at `/mcp` 413; a `PUT` is answered 200 with `{"artifact", "bytes"}`; any
    path at the caller's address that is not `/person…` asks for a token first (401).
12. **The command line**: a token is 32 random bytes in hex; a command line that is none of the
    four exits 2 with the usage.
13. **`at`** is RFC 3339 in UTC with milliseconds.
14. **The scaling does not read EXIF's orientation**: a JPEG is scaled as its pixels are stored.

**Known, and left**

- **For part 2:** the app must turn a photo's pixels the right way up before it adds it, because
  of choice 14; a photo turned by its tag alone would be shown to the caller on its side.
- A request that carries no token has its body read and dropped, up to 256 MiB, before it is
  answered 401, so that its sender reads the answer.
- No scenario observes `from` on a caller's own entry, the form of `at`, or the kind of a
  caller's entry that holds an image alone.
- A run against the phone needed the callers' tokens given by hand and had no way to give each
  scenario a fresh thread. Settled since by `specs-v5` (FS-30, FS-17): the person's side adds
  and removes callers and resets the service, so such a run is given the two addresses and the
  person's token alone. Built in batch `person-callers`, below.
- The drome that judges panorama is still a build of drome's `main` pinned by digest
  (`tools/drome.pin`), not a release.

### Batch `person-callers`: the person's side adds and removes callers, and resets (closed 2026-11-25)

Built from `specs-v5` (FS-30, BS-32): the tests by pull request 4, which also brought the tag to
`main` and changed the run against a phone to what FS-17 says; the code by pull request 5,
closed on `main`'s green run at `e591917`, where 29 of 29 rows pass. `test/GATE` lists BS-32.
No new dependency.

- **Three routes at the person's side** (`Http.kt`): `POST /person/callers/<name>` answers
  `{"caller", "token"}`, 409 for a name already added and 400 for one that is no name; `DELETE
  /person/callers/<name>` answers `{"caller", "removed": true}`, 404 where there is none; `POST
  /person/reset` answers `{"reset": true}`.
- **A run against a service the test did not start** is given `PANORAMA_ENDPOINT`,
  `PANORAMA_PERSON` and `PANORAMA_PERSON_TOKEN` alone: the suite resets before each scenario
  and adds its callers through these routes. Tried by the coder against a `panorama serve`
  started by hand: 25 scenarios pass and BS-2, BS-3, BS-14 and BS-15 are skipped. Not yet run
  against a phone.

**Where the code decided what the specs left open** (the coder's choices, kept):

1. **`DELETE` with a name that is no name is 404**, as is a method these routes do not take.
2. **A reset wipes each artifact's file as erasure does**: overwritten with zeros, then
   removed, with any thread's folder left under `artifacts/`. Bodies still being received are
   left alone.
3. **A reset forgets every waiting read's task, and a read held across one is answered with no
   entries**, so that nothing of a thread before the reset reaches a caller added after it.
4. **An artifact still arriving when its thread is reset is not kept**: that request is
   answered 500 and its file removed.
5. **Removing a caller through the person's side is `panorama caller remove`**: the thread
   stays, and the name added again is given it back. Only a reset empties it.

### Batches `app-1` and `connections`: the app serves, and its connections (closed 2026-11-26)

`app-1` built the app's first round from `specs-v5` (BS-19 to BS-22, BS-26; pull request 6, main
`0fbed46`); its run on the phone (`test/runs/2026-11-26-app-1.md`) found the notification stale
after a network change (issue #7) and led the owner to `specs-v6`: callers renamed connections
and threads conversations, a removed connection gone with everything of it, and the main
screen as a messaging app's. `connections` built that: tests by pull request 8 (which brought
`specs-v6` to `main`), code by pull request 9 (main `675ecd2`, CI green). Its run on the phone
(`test/runs/2026-11-26-connections.md`) saw BS-21, BS-22, BS-26 and BS-33. Both close together
on the owner's word; `test/GATE` lists BS-1 to BS-18 and BS-32 again. BS-22's 30 minutes with
the screen off were not waited in either run (the owner's word), so whether ColorOS keeps
serving that long is not known.

- **`app/`**, a Gradle module beside `core/`: Kotlin, Android 13 (API 33) and later, compile and
  target SDK 36, application id `panorama.app`, Android's own views with no AndroidX or Compose.
  It puts core's `Store`, `Service` and `Http` behind its screens, with `AndroidSql` and
  `AndroidPictures`; nothing of the protocol is written again. Android Gradle plugin 9.5.3; no
  library beyond the core's. SDK packages on drome-ci: `platforms/android-36`,
  `build-tools/36.0.0`. CI keeps the debug APK as the artifact `app-<sha>`.
- **Serving** is a foreground service of type `specialUse`, holding a partial wake lock and a
  Wi-Fi lock, at port 8770 on every IPv4 interface; it resumes after a restart and unlock
  (`BOOT_COMPLETED`, which ColorOS delivered 50 s after the unlock) and after an update. Its
  notification follows the network through Android's network callbacks and a look every 4 s.
  Permissions: `INTERNET`, `FOREGROUND_SERVICE(_SPECIAL_USE)`, `POST_NOTIFICATIONS`,
  `RECEIVE_BOOT_COMPLETED`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `WAKE_LOCK`,
  `ACCESS_NETWORK_STATE`.
- **The person's side for tests** answers at 127.0.0.1:8771 alone, only while serving and with
  the setting on; its token lives in the process's memory alone.
- **In the core**: `panorama connection add|remove` and the person's routes under
  `/person/connections` and `/person/conversations`; `Store.removeConnection` deletes the token,
  conversation, entries and artifacts in one transaction, wiping the files; each conversation
  has an `id`, so nothing begun for a removed connection reaches a new one of its name;
  `Store.overview()` and `seen()` for the main screen; `Service.listen`/`changed` tell the
  screens of each change. A state directory of callers and threads is upgraded on opening.

**Where the code decided what the specs left open** (the coders' choices, kept):

1. **The address shown** is every IPv4 address a connection may reach: Wi-Fi first, then a
   VPN's, the mobile network's left out.
2. **Battery optimisation** is asked about each time serving is switched on while panorama is
   not left out of it.
3. **A new connection's token** is shown until its screen is left or "Done" is touched.
4. **Removing is by holding the connection's row**, which asks first; "Hold a connection to
   remove it." sits under the list.
5. **The main screen's order** is by the newest entry, newest first; a connection with none by
   when it was added. The mark counts the connection's entries above the last the person saw
   (the person's own never), "99+" above 99; an entry arriving while its conversation is open is
   never marked.
6. **An entry's start** is at most 80 characters on one line; a photo reads "A photo", a
   transcript "Said: …", an erased entry "Erased", no entry "No messages yet".
7. **Upgrading** ends each old thread whose caller was removed, with its files, and wipes any
   folder under `artifacts/` no conversation names.
8. **No backup** (`allowBackup="false"`); SQLite on the phone as on a desktop (rollback
   journal, `synchronous` FULL, `secure_delete`).

### Batches `app-2` and `fixes-app-2`: the conversation's screen, Messages, photos and speech (closed 2026-11-26)

`app-2` built the conversation's screen in three parts and its Messages screen from `specs-v7`
(pull request 10, main `cb42cf5`). Its run on the phone (`test/runs/2026-11-26-app-2.md`) saw
BS-23 to BS-25, BS-27 to BS-31, BS-34 and BS-35. It found three faults: the English model's
download could not start, the last word was cut, and the first post was not read. The owner
also changed the screens as they used them, which became `specs-v8` to `specs-v11`.
`fixes-app-2` built all of it (pull request 11, main `b091532`, CI green). Its run
(`test/runs/2026-11-26-fixes-app-2.md`) saw BS-23, BS-25, BS-29 and BS-35 to BS-39. Two faults
no longer happen, and the third (the download) is covered only by the coder's tests. Both
batches close together on the owner's word. `test/GATE` is unchanged: part 2's scenarios are
seen on the phone, not in CI.

- **In `core/`**, for the app, with part 1 unchanged:
  - `Service.listenPosts` tells the app of each post, but not of a key's replay.
  - `Service.personPhoto` and `Service.personErases` add the person's photo and erase an
    entry.
  - `Store.entry` returns one entry.
- **The conversation's screen** (`ConversationActivity`), held upright:
  - The back camera above, on Camera2 with no library. A touch takes a photo and sends it with
    no question.
  - "Listen" and "Keep listening" in the middle.
  - The connection's latest image, with its latest text under it, below. An X at the image's
    top left takes the image away.
  - "Messages" and "Mute" at the foot.
- **Messages** (`MessagesActivity`) holds the whole conversation:
  - texts in boxes with rounded corners, and pictures square, opening full screen
    (`PictureActivity`);
  - transcripts marked as said;
  - holding an entry offers "Erase", which erases at once.
- **`Arrivals`**, app-wide, handles each post:
  - it keeps the latest post per conversation;
  - it reads texts aloud with Android's text-to-speech (`Locale.US`), whose engine starts with
    the service;
  - it raises a notification on the channel "Posts" when that conversation is not in front.
- **`Ears`** is Android's on-device recogniser (`createOnDeviceSpeechRecognizer`, `en-US`). On
  the OPPO that is Android System Intelligence, with English (US) downloaded from its settings.
  A pause is 1.5 s. "Listen" gives up after 10 s with nothing said, and a second touch calls
  `stopListening()` so the last word is kept.
- **The look:**
  - an arrow back at each screen's top left;
  - the icon's background in drome's terracotta, `#D45929`;
  - the main screen's title: the icon, then PANORAMA in `#D45929`, set in TeX Gyre Pagella Bold
    (`app/src/main/assets/fonts/`, from CTAN, unmodified, with its GUST Font License);
  - Settings' "Permissions and notifications" opens Android's page for panorama.
- **Permissions added:** `CAMERA`, `RECORD_AUDIO` (both features not required), and
  `largeHeap`. `<queries>` names the recogniser and speech services, and Android System
  Intelligence's package.

**Where the code decided what the specs left open** (the coders' choices, kept):

1. **No on-device recogniser, no listening**: the other recognisers may send sound to a server.
   With no English, the screen says where to download it and opens Android System
   Intelligence's settings. If those cannot be opened, it opens Android's page for that app,
   then the voice input settings.
2. **"Listen"**: the 10 s count starts at the touch and stops applying once something is heard.
   A second touch with nothing heard sends nothing.
3. **While "Keep listening" is on**, "Listen" does nothing. While the phone reads aloud, what is
   being heard is cancelled, and listening starts again 0.4 s after the reading ends.
4. **The latest post is kept per conversation's id**, in the app's preferences. An image the X
   took away stays away until the next image. The image takes two thirds of the lower part.
5. **Touching the lower part** stops a reading, or opens the image full screen when nothing is
   being read.
6. **The photo**: the largest 4:3 size up to 8.4 MP. It is turned upright in its pixels and
   written again as a JPEG at quality 92 with no metadata.
7. **Notifications**: one per connection, its text the start of the post. Opening the
   conversation, or its Messages, takes it away.
8. **Reading aloud**: the phone's default engine, with the audio usage "assistant". Long texts
   are cut at sentences into parts of at most 3,900 characters. A part that fails is tried once
   more after 0.5 s.
9. **A refused permission**: touching the part asks again while Android allows. After that it
   opens panorama's page in Android's settings, and the part says where to allow it.
10. **The title**: icon 52 dp, letters 32 sp spaced 0.08 em, and a 3 dp rule under them. If the
    font fails to load, Android's bold serif is used.

**Left open by the runs:**

- BS-22's 30 minutes with the screen off.
- BS-31's new wording for "Listen" on the phone.
- The English model's download opened by the app, since the phone already has English.
- The icon in Android's own pages changes only after a restart while `versionCode` stays 1.

### Batch `links`: a link in a post (closed 2026-11-26)

`links` built FS-38 from `specs-v13`, after Claude's chat could not post a picture (pull
request 12, main `dcec18c`, CI green). Its run (`test/runs/2026-11-26-links.md`) saw BS-40 with
no fault. `core/` is unchanged, and there is no new dependency or permission.

**What the coder chose where the specs were silent:**

1. **An address** is lower-case `http://` or `https://` up to the next whitespace, punctuation
   stuck to it included.
2. **Only a connection's texts** get links. The person's own texts and what they said stay
   plain.
3. **A touch on a link while its post is read** stops the reading, like any touch on the lower
   part, and opens nothing. The next touch opens it.
4. **Holding a link on Messages** still offers "Erase".
5. **Reading** leaves the addresses out and closes up the spaces they leave. A text with nothing
   else is not read.

**Left open by the run:** choices 3 and 4 were not tried on the phone.

### Batches `listen-share` and `fixes-listen-share`: listening away from the screen, and pictures by share (closed 2026-11-26)

`listen-share` built FS-39 and FS-40 from `specs-v14`, after the owner found that opening a link
stopped "Keep listening" (pull request 13, main `b030df8`). Its run
(`test/runs/2026-11-26-listen-share.md`) saw BS-41 and BS-42 and found three faults: ColorOS hid
the notification's "Stop", voices around the phone were sent for twenty minutes, and the share's
list read as if it had no send. The owner chose a time limit over a wake word, which became
`specs-v15`. `fixes-listen-share` built it (pull request 14, main `0880ea9`), and its run
(`test/runs/2026-11-26-fixes-listen-share.md`) saw all three fixed. Both close together on the
owner's word. `core/` is unchanged.

**What the coder chose where the specs were silent:**

1. **"Keep listening" is a foreground service of type microphone** (`ListeningService`),
   started from the conversation's screen while it is in front, which is what lets Android
   give it the microphone. It is not restarted by Android (`START_NOT_STICKY`).
2. **Its notification shows as soon as it is on**, on the screen as well as away, on a channel
   of default importance that makes no sound, in a group of its own, with "Stop" in its own
   layout and again as an action.
3. **It stops too when its connection is removed.**
4. **Silence** is counted once a second, from leaving the screen, from each send and from the
   end of each reading aloud. Its Messages screen counts as away.
5. **A share** takes one picture or several (`ShareActivity`), turns each upright by its EXIF
   orientation and writes it as a JPEG at quality 92 with no metadata; a picture larger than
   4,096 pixels on its longer side is sent smaller, and transparency is made white.
6. **The list of connections** in a share is the main screen's row (`ConnectionRow.kt`).

**Left open by the runs:** several pictures in one share, switching "Keep listening" on and off
quickly, and BS-41 in airplane mode. `specs-v16` (a share to the conversation opened last, one
minute of silence) is the next batch's.

### Batch `share-last`: a share to the conversation opened last, one minute of silence (closed 2026-11-26)

`share-last` built `specs-v16`, the owner's two asks after the run of `fixes-listen-share`
(pull request 15, main `29eb69f`, CI green). Its run (`test/runs/2026-11-26-share-last.md`)
saw BS-41's minute and BS-42's four shares with no fault.

**What the coder chose where the specs were silent:** the conversation opened last is kept in
the app's preferences as its connection's name with its conversation's id, so that a connection
removed and added again under the same name is not taken for it, and the share asks.

### Batch `plugin`: the drome template and skill (closed 2026-11-27)

`plugin` built FS-41 and FS-42 from `specs-v17`, after drome built its section 11 (main
`f330678`, now `tools/drome.pin`). Tests came in pull request 16 (main `7794dfd`) and code in
pull request 17 (main `fa559e4`), with CI green.

panorama carries `specs/drome/tool.yaml` and `specs/drome/skills/panorama/SKILL.md`, and serves
them byte for byte as `drome://tool.yaml` and `skill://panorama/SKILL.md`. The `dromeFiles` task
copies them into the core's jar unchanged, and `Brought.kt` reads them from the class path.
`core/` gains the resources methods; the app is unchanged. There is no new dependency or
permission.

The run (`test/runs/2026-11-27-plugin.md`) saw BS-44 on homelab's drome. That drome installed
the phone with the Secret `panorama-drome`, listed its calls and served its skill byte for
byte, and a post and a read through drome reached the phone and came back. The owner kept
panorama installed there.

**What the coder chose where the specs were silent:**

1. **The list is one page**, with no `nextCursor`. Each resource has `uri`, `name` (its file's
   name), `mimeType` and `size` in bytes, as drome's server lists its skills.
2. **A read answers one item** of `uri`, `mimeType` and `text`, never a `blob`.
3. **A resource panorama does not have** is the error `-32002` with `data.uri`. A read with no
   `uri` is `-32602`.
4. **The revision before** declares `resources` with `listChanged: false` and
   `subscribe: false`. The modern revision declares `resources: {}`.
5. **The files sit in the jar under `panorama/drome/`**, so no other jar's resource can be taken
   for them.

**Found in the run.** A job's node granted `panorama` posted without being held, because it
declared no approval mode. With `approval: each`, its post was held until the owner allowed it.
The general question is drome's, kept in its OQ-79. The owner then decided that `post` drops
the risk class `send-outside`, since it sends to the owner as a session or the agora does.

## What comes next

- **Dropping `send-outside`: done in `specs-v18`** (main `ff7f670`, CI green). drome refuses an
  acting call with no risk class, so `post` names `message-person`, which no policy reserves.
  The APK of `ff7f670` is on the phone. Reinstalled on homelab's drome, panorama is Tool
  version 3 there, with `post` of risk class `message-person`.
- **The first release: made.** `panorama-v0.1.0`, tagged on main `9142657` (2026-11-27, the
  owner: "Yes, release it"). The new release workflow built `panorama-0.1.0.apk` (SHA-256
  `b329335e…341178`, the same bytes as main's CI build of `ff7f670`) and
  `panorama-core-0.1.0.zip` (`d652f05d…8858f5`), attached to the Gitea release with
  `SHA256SUMS`.
- **`versionCode`:** a build that raises it with each release would let Android's pages show a
  new icon without a restart.
