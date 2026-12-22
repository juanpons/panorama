# panorama — functional specs

**Status: approved by the owner, 2026-11-25: part 1 as `specs-v1`; "Starting the service" and
part 2 as `specs-v2`; BS-1's table as `specs-v3`; the token's header, the tools' answers and the
person's side's status, found by part 1's tester, as `specs-v4`; the phone run's connections and
reset (FS-30, FS-17, FS-18) and the photo's pixels (FS-22), as `specs-v5`.** **Approved by the
owner, 2026-11-26, as `specs-v6`, after the run of batch `app-1`: "callers" are renamed "connections" and
"threads" "conversations" throughout; removing a connection removes everything of it (FS-3,
FS-19); the main screen lists the connections, marking those with entries not yet seen
(FS-31); the notification follows the network (FS-20, issue #7); the person may send first
(FS-24).** **Approved by the owner, 2026-11-26, as `specs-v7`, before batch `app-2`: a conversation's screen in
three parts, the camera above, the talk button and "Keep listening" between, and the
connection's latest post below, with the full conversation on a Messages screen of its own
(FS-21 to FS-29, FS-32, FS-33).** **Approved by the owner, 2026-11-26, as `specs-v8`, after the run of batch
`app-2`: "Listen" in place of holding a button, ended by a pause (FS-23); erasing asks once
(FS-27); a text is shown under a picture (FS-33); an arrow back at each screen's top left
(FS-34); the icon in drome's terracotta (FS-35).** **Approved by the owner, 2026-11-26, as `specs-v9`: texts in boxes with rounded corners,
pictures square, and "Messages" the size of "Listen" (FS-21).** **Approved by the owner, 2026-11-26, as `specs-v10`: panorama's settings
lead to Android's settings for it (FS-36).** **Approved by the owner, 2026-11-26, as `specs-v11`: the main screen titled as
drome is (FS-37); the icon's terracotta is drome's own `#D45929` (FS-35).** **Approved by the
owner, 2026-11-26, as `specs-v13`: a link in a post shown as a link, and not
read aloud (FS-38).** **Approved by the owner, 2026-11-26, as `specs-v14`: "Keep listening" goes on
while another app is in front (FS-32, FS-28, FS-39); a picture shared to panorama is sent to a
conversation (FS-40).** **Approved by the owner, 2026-11-26, as `specs-v15`, after the run of
`listen-share`: away from its screen "Keep listening" stops after two minutes of silence, and
its notification stands alone with its "Stop" (FS-39); the share's list says how to send
(FS-40).** **Approved by the owner, 2026-11-26, as `specs-v16`: away from its screen "Keep listening" stops
after one minute of silence (FS-39); a share goes to the conversation opened last, and asks only
when there is none (FS-40).** **Approved by the owner, 2026-11-27, as `specs-v17`:
panorama's template and skill for drome, served as resources (FS-41, FS-42), judged by `drome
tool check` (FS-1), and drome installing the phone's panorama (FS-43).** **Approved by the owner, 2026-11-27, as
`specs-v18` ("Yes, approve it"), after batch `plugin`'s run: `post`'s risk class is `message-person`,
not `send-outside` (FS-43, "Decided in part 1").** What
panorama must do, one requirement at a time. [DESIGN.md](/DESIGN.md) says why; this file says
what passes. The scenarios are in [BEHAVIOUR-SPECS.md](BEHAVIOUR-SPECS.md).

## How a requirement is written

Each requirement has a number, `FS-n`, that is never reused, a statement in the present tense, a
**Verify** line saying what is done and what passes it, and the **Scenarios** that run it. A
requirement belongs to part 1, the service, or part 2, the app ([METHOD.md](/METHOD.md), "The two
parts").

"TOOLS.md" is drome's tool specification, `specs/TOOLS.md` in drome's repository; its rules are
cited by number, T-1 to T-16, and not repeated here.

## Terms

- **Connection**: a program the person has let reach the phone: an MCP client that holds a token
  panorama made for it, under a name. A drome job is one; a Claude Code session is one. (Called
  a "caller" before `specs-v6`.)
- **Person**: whoever holds the phone. There is one.
- **Conversation**: the entries one connection and the person exchange, as a chat in a
  messaging app is. Each connection has one, named as the connection is, and it ends when the
  connection is removed. (Called a "thread" before `specs-v6`.)
- **Entry**: one thing posted to a conversation: a text, a voice transcript or a photo from the
  person, or a text with or without an image from the connection.
- **The person's side**: how the person's entries reach the service. In the app it is the app's
  own screens. In the core run with no phone it is a second address, described below, so that a
  test can stand in for the person.

## Starting the service, with no phone

What a test reads to reach a service it started. Added 2026-11-25, for `specs-v2`, before the
first test session, so that no step has to guess it.

- **The program** is `panorama`, built from `core/`. A test takes it from the environment
  variable `PANORAMA_BIN`, or else from `core/build/install/panorama/bin/panorama`.
- **`panorama serve --http <address> [--person <address>] --state <directory>`** creates the
  state directory when it is not there. An address is `<host>:<port>`; with the port 0 the
  system chooses one. Once it answers requests, it writes to standard output the line
  `listening <host>:<port>`, and with `--person` the line `person <host>:<port>` after it, each
  with the port in use. It ends, within 5 seconds, when it is sent SIGTERM.
- **`panorama connection add <name>`, `panorama connection remove <name>` and `panorama person token`**,
  each with `--state <directory>`, act on that directory while a service runs on it or while none
  does, and exit 0, or 1 with a line on standard error saying why. A name is 1 to 64 of the
  characters `a-z`, `0-9` and `-`; `person` is not a connection's name; a name already added, or one
  not there to remove, exits 1. `person token` writes a new token each time, and the one before
  it is refused from then on. `connection add` and `person token` write the token alone, one word
  on one line, to standard output.
- **A token is sent** in the header `Authorization: Bearer <token>`: a connection's to `/mcp` and to
  the artifact routes, the person's to the person's side.
- **What a tool answers** is in the result's `structuredContent`: `post`, `{"seq": <n>}`;
  `messages`, `{"entries": [...]}`, the list empty where there is none.
- **A tool's error** is a result with `isError: true` whose `structuredContent` holds `error`,
  the word this file gives (`bad-arguments`, `message-too-long`, `artifact-not-found`,
  `not-an-image`), and whose first text block begins with that word.

## The person's side, with no phone

`panorama serve` given `--person <address>` answers there, and nowhere else, to requests whose
`Authorization` carries the person's token, which `panorama person token --state <directory>`
writes. A request that is taken is answered with the status 200 and the JSON below:

| Request | Does | Answers |
|---|---|---|
| `GET /person/conversations` | lists the conversations | `{"conversations": [{"connection", "last"}]}` |
| `GET /person/conversations/<connection>/entries?after=<seq>` | the conversation's entries above `after` | `{"entries": [...]}`, a connection's entry with its `speak` |
| `POST /person/conversations/<connection>/entries` `{"kind": "text" or "voice", "text"}` | adds the person's text, or a transcript | `{"seq"}` |
| `POST /person/conversations/<connection>/photos`, the body an image | adds the person's photo | `{"seq", "artifact"}` |
| `POST /person/conversations/<connection>/entries/<seq>/erase` | erases that entry | `{"seq", "erased": true}` |
| `POST /person/connections/<name>` | adds the connection, as `panorama connection add` does | `{"connection", "token"}`; 409 for a name already added, 400 for one that is no name |
| `DELETE /person/connections/<name>` | removes the connection and everything of it, as `panorama connection remove` does | `{"connection", "removed": true}`; 404 where there is none |
| `POST /person/reset` | removes every connection, conversation, entry and artifact; the person's token stays | `{"reset": true}` |

The last three are there for a test of a service it did not start, the app on a phone (FS-17):
with them and the person's token alone, a test adds its connections and gives each scenario a
service that holds nothing (FS-30).

## Part 1 — The service

#### FS-1 — `panorama serve` is a tool server that keeps the tool specification

`panorama serve --http <address> --state <directory>` is an MCP server at that address under
`/mcp` listing the tools `post` and `messages`; `drome tool check`, given a connection's token as its
credential, passes every rule of TOOLS.md from T-1 to T-12, T-14, T-15 and T-16 against it.

- **Verify:** run `drome tool check` against a started `panorama serve`, a connection's token in
  `DROME_TOOL_CREDENTIAL`: once plainly, once with `--call messages` and a `wait` of 120, and
  once with `--call post --artifact image`. Passes if no run writes `fail`, and T-1 to T-12,
  T-14, T-15 and T-16 are each `pass` in at least one of them; fails otherwise. T-15 and T-16
  added for `specs-v17`, with the pin moved to a drome whose check has them.
- **Scenarios:** BS-1.

#### FS-2 — A connection is who its token names

`panorama connection add <name> --state <directory>` writes a new token for the connection `<name>` to
standard output, once; a request whose `Authorization` carries no token so made is answered with
the HTTP status 401, at `/mcp` and at the artifact routes alike; and the state directory holds
no token, only what a token is checked against.

- **Verify:** add `ana`; call `messages` with her token, with no token and with `x`; search the
  state directory's files for her token. Passes if the first is answered, the other two get 401,
  and no file holds the token; fails otherwise.
- **Scenarios:** BS-2.

#### FS-3 — A removed connection is gone, with everything of it

After `panorama connection remove <name> --state <directory>`, a request with that connection's
token is answered 401; its conversation, its entries and its artifacts are removed, the
person's side lists no conversation of that name, and the state directory holds none of its
texts or its artifacts' bytes. A connection added afterwards under the same name has a new,
empty conversation, numbered from 1.

- **Verify:** `ana` posts `gone with ana` and a PNG she sent; she is removed; she calls
  `messages`; the person's side lists the conversations; search the state directory's files for
  `gone with ana` and for the PNG's bytes; `ana` is added again and reads from 0. Passes if the call gets 401, the list
  has no `ana`, no file holds either, and the new `ana` is given no entries; fails otherwise.
- **Scenarios:** BS-3.

#### FS-4 — Each connection has a conversation of its own

A connection's `post` and `messages` act on its own conversation and no other: no argument names a conversation,
and nothing one connection posted or was sent by the person is given to another.

- **Verify:** `ana` and `ben` each post one text, and the person adds a text to `ana`'s conversation;
  each reads from 0. Passes if `ana` is given her post and the person's text, numbered 1 and 2,
  and `ben` his own post alone, numbered 1; fails otherwise.
- **Scenarios:** BS-4.

#### FS-5 — Entries are numbered in the order they were added, each once

An entry's number is the next whole number after its conversation's last, from 1, whoever added it;
a `post` whose `_meta` holds a `drome/idempotencyKey` the conversation has already taken answers that
entry's number and adds nothing.

- **Verify:** `ana` posts 50 texts while the person adds 50 to her conversation, and `ana` sends one
  of hers twice with one key. Passes if the conversation holds 100 entries numbered 1 to 100 with none
  repeated, and the resent post answered the number of its first; fails otherwise.
- **Scenarios:** BS-5.

#### FS-6 — `post` adds a text, an image, or both

`post` with a `text`, an `image`, or both adds an entry to the connection's conversation and answers
`{"seq": <n>}`; with neither, it is answered with the error `bad-arguments`; and with a `text`
longer than 65,536 bytes of UTF-8, with the error `message-too-long`, giving both numbers. A
refused `post` adds nothing.

- **Verify:** on a fresh conversation each time, `ana` posts `hello`; an image she sent, with no text;
  a text with that image; nothing; a text of 65,537 bytes; one of 65,536. Passes if the first
  three and the last are numbered 1, the fourth is refused `bad-arguments` and the fifth
  `message-too-long` naming 65,537 and 65,536, each refusal leaving the conversation empty; fails
  otherwise.
- **Scenarios:** BS-6.

#### FS-7 — An entry says whether it is to be read aloud

A connection's entry holds `speak`, true where `post` did not give it, and the person's side gives
it with the entry; `messages` does not.

- **Verify:** `ana` posts `one`, and `two` with `speak` false; the person's side reads her
  conversation, and she reads it. Passes if the person's side gives `speak` true for 1 and false for
  2, and her own read gives no `speak`; fails otherwise.
- **Scenarios:** BS-7.

#### FS-8 — `messages` gives what was added after a number

`messages` answers the entries of the connection's conversation above the number `after`, 0 where not
given, in order, each with `seq`, `from` (`person`, or the connection's name), `at`, `kind` (`text`,
`voice` or `photo`), and its `text`, its `image`, or both.

- **Verify:** `ana` posts `a`; the person adds the text `b` and the transcript `c`; `ana` reads
  after 1. Passes if she is given 2, from `person`, of kind `text`, and 3, from `person`, of
  kind `voice`, each with a time and its text; fails otherwise.
- **Scenarios:** BS-8.

#### FS-9 — A read waits for the next entry

`messages` with `wait` and nothing above `after` is answered, to a call that declares MCP's
tasks, with a task that completes at the conversation's next entry, with that entry; to a call that
does not, the read is held for `wait` seconds, 300 at most, and answered with what was added or
with none.

- **Verify:** two reads of `ana`'s conversation after its last number with `wait: 2`, one declaring
  tasks, one not; the person adds a text 4 s later. Passes if the first is a task that is
  `working` at 3 s and `completed` with the text after it was added, and the second is answered
  at 2 s with no entries; fails otherwise.
- **Scenarios:** BS-9.

#### FS-10 — A voice entry holds its transcript and no sound

An entry of kind `voice` holds the transcript as its `text`; the service takes no audio, and
its state holds none.

- **Verify:** send the person's side an entry of kind `voice` with the text `turn left`, and
  another whose body carries a field `audio`. Passes if the first is read by the connection as kind
  `voice` with that text, and the second is refused 400 and adds nothing; fails otherwise.
- **Scenarios:** BS-10.

#### FS-11 — A photo is an artifact, and is shown in the answer

A photo the person adds is an entry of kind `photo` whose `image` is `{"artifact":
"sha256:<hex>", "bytes": <n>, "mediaType": <type>}`, the digest and size of the bytes as the
person's side gave them; `GET /artifacts/<hex>` with the connection's token answers those bytes; and
the `messages` result that gives the entry also holds, in its `content`, an image block for it:
a JPEG whose longer side is at most 1,568 pixels. A result holds image blocks for its newest
four photos at most.

- **Verify:** the person adds a JPEG of 4,000 by 3,000 pixels to `ana`'s conversation; she reads, and
  fetches the artifact; then the person adds five more and she reads after 1. Passes if the
  entry's `image` names the SHA-256 and the size of the bytes added, the fetch answers them, the
  first result holds one image block of 1,568 by 1,176 pixels, and the second holds five entries
  and four blocks, those of the newest four; fails otherwise.
- **Scenarios:** BS-11, BS-17.

#### FS-12 — An image a connection posts is an artifact it sent first

`post` with `image` as `{"artifact": "sha256:<hex>", "bytes": <n>}` adds an entry naming it when
the connection has `PUT` those bytes to `/artifacts/<hex>` and they are a JPEG or a PNG; a digest
the service does not hold for that connection is answered with the error `artifact-not-found`; and
bytes that are neither are answered with the error `not-an-image`, whose `_meta` holds
`drome/complaint` with that artifact's digest (T-11).

- **Verify:** `ana` sends a PNG and posts it; posts a digest never sent; sends 100 bytes of text
  and posts them. Passes if the first is numbered and the person's side gives the entry with its
  `image`, the second is refused `artifact-not-found`, and the third `not-an-image` with the
  complaint naming its digest; fails otherwise.
- **Scenarios:** BS-12.

#### FS-13 — The artifact routes keep what is sent, to the connection it belongs to

Under the endpoint, with a connection's token: `PUT /artifacts/<hex>` stores the body, answers 400
storing nothing when the body's SHA-256 is not `<hex>`, and 413 storing nothing for a body over
32 MiB; `HEAD` and `GET /artifacts/<hex>` answer 200, and `GET` the bytes, for an artifact that
connection sent or an unerased entry of its conversation names, and 404 for any other.

- **Verify:** `ana` sends an image, and a body under another digest's address; `ben` asks for
  `ana`'s image by its digest, with `HEAD` and with `GET`; the person adds a photo to `ana`'s
  conversation and `ben` asks for it; `ana` sends a body of 32 MiB and one byte. Passes if the first
  `PUT` is stored and read back by `ana`, the second answers 400 and a `HEAD` for it 404, each
  of `ben`'s requests answers 404, and the last `PUT` answers 413 with a `HEAD` for it 404;
  fails otherwise.
- **Scenarios:** BS-13, BS-18.

#### FS-14 — The person erases an entry, and its number stays

An entry erased on the person's side loses its text and its image for good: `messages` then
gives that number with `erased: true` and neither, the numbers after it are unchanged, its
artifact is no longer served unless another entry that is not erased names it, and the state
directory holds neither the text nor the image's bytes.

- **Verify:** the person adds `a`, `secret` and a photo to `ana`'s conversation, and erases 2 and 3;
  `ana` reads from 0 and fetches the photo's artifact; search the state directory's files for
  `secret` and for the photo's bytes. Passes if the read gives 1, then 2 and 3 with `erased` and
  no text or image, the fetch answers 404, and no file holds either; fails otherwise.
- **Scenarios:** BS-14.

#### FS-15 — What the service holds is there after a restart

Entries, their numbers, the connections and the artifacts a conversation names are still there after
`panorama serve` is stopped and started on the same state directory.

- **Verify:** `ana` posts a text and an image, and the person adds a photo; stop and start the
  service; `ana` reads from 0 and fetches both artifacts. Passes if the three entries are given
  with their numbers and both fetches answer their bytes; fails otherwise.
- **Scenarios:** BS-15.

#### FS-16 — The person's side is not reached from the connections' address

The routes under `/person` are answered at the `--person` address alone, to the person's token
alone: at the connections' address they answer 404, and at the person's address a connection's token, or
none, is answered 401.

- **Verify:** ask `GET /person/conversations` at the connections' address with the person's token, and at
  the person's address with `ana`'s token, with none, and with the person's. Passes if the first
  answers 404, the next two 401, and the last lists the conversations; fails otherwise.
- **Scenarios:** BS-16.

#### FS-30 — The person's side adds and removes connections, and empties the service

At the person's side, `POST /person/connections/<name>` adds a connection as `panorama connection add` does
and answers its token, once; `DELETE /person/connections/<name>` removes it as `panorama connection
remove` does; and `POST /person/reset` removes every connection, conversation, entry and artifact, so that
a connection added afterwards under a name used before has an empty conversation numbered from 1. The
person's token is not changed by any of them.

- **Verify:** through the person's side, add `cy`; `cy` posts `hello` with the token answered;
  add `cy` again; remove `cy`, who calls `messages`; add `cy` again and reset; list the conversations;
  call `messages` with `ana`'s token; add `cy` once more, who posts `again`. Passes if the first
  post is numbered 1, the second adding gets 409, the removed connection gets 401, the list after
  the reset is empty, `ana` gets 401, and the last post is numbered 1 in a conversation holding it
  alone; fails otherwise.
- **Scenarios:** BS-32.

#### FS-41 — panorama serves its template for drome

The service declares MCP's `resources` capability, and to a connection's token `resources/list`
lists the resource `drome://tool.yaml` of type `application/yaml`, and `resources/read` of it
answers one text whose bytes are those of [`specs/drome/tool.yaml`](drome/tool.yaml) at the
commit the service was built from: panorama's template, the `Tool` manifest of TOOLS.md's T-15,
naming `messages`, which reads, and `post`, which acts.

- **Verify:** `ana` lists the resources and reads `drome://tool.yaml`; compare the text with the
  file. Passes if the list holds the resource with that type and the text is byte for byte the
  file's; fails otherwise. `drome tool check` judges the template itself (FS-1, T-15).
- **Scenarios:** BS-43.

#### FS-42 — panorama serves its skill for drome

To a connection's token `resources/list` lists the resource `skill://panorama/SKILL.md` of type
`text/markdown`, and `resources/read` of it answers one text whose bytes are those of
[`specs/drome/skills/panorama/SKILL.md`](drome/skills/panorama/SKILL.md) at the commit the
service was built from; it lists no other resource under `skill://`, and no resource but these
two.

- **Verify:** `ana` lists the resources and reads `skill://panorama/SKILL.md`; compare the text
  with the file. Passes if the list holds that resource with that type and `drome://tool.yaml`,
  and nothing else, and the text is byte for byte the file's; fails otherwise. `drome tool
  check` judges the skill itself (FS-1, T-16).
- **Scenarios:** BS-43.

### Decided in part 1

The owner's decisions are in [DESIGN.md](/DESIGN.md), "Decided" and "Chosen". Settled at this
part's writing, by the session that wrote it, and approved by the owner with the rest:

- **The command line is the agora's**: `serve --http --state`, and `connection add` where the agora
  has `participant add`.
- **A connection is removed, with everything of it** (FS-3): a token on a phone must be
  endable, and removing it removes all it held, as deleting a chat does (the owner, 2026-11-26:
  "deleting the connection removes everything about this connection"; before `specs-v6` the
  conversation stayed).
- **The limits**: 65,536 bytes for a text, as the agora's default; 300 s for a held read, as the
  agora's; 32 MiB for an artifact; 1,568 pixels and four image blocks for an answer.
- **An artifact is its connection's** (FS-13): a digest alone does not open another connection's photo.
- **A waiting read's task does not outlive a restart**, as the agora's does not: the connection asks
  again.
- **panorama brings its template and its skill** (FS-41, FS-42), so that a drome installs it in
  one call and its owner writes no manifest: the owner on drome's OQ-79, 2026-11-25, "the Tool
  server can somehow include the drome manifest template and the skill for this tool, and the
  installation of the tool in drome can read it", served as resources (11a). They are files,
  not code: panorama still calls nothing of drome's.
- **The two files are in `specs/`** (FS-41, FS-42), approved with the specs and served byte for
  byte, so that what a session is told is what the owner approved, and a build cannot change
  it. A change to either is a change to the specs, and with drome keeping them by digest, a
  new version of panorama for a drome that installed it (METHOD.md, "Releases").
- **The template** names `post`'s risk class `message-person`, its compensation none, with the
  reason that a post cannot be unsent, and its idempotency
  key `supported`, which FS-5 keeps. It names no `timeoutSeconds`: a waiting `messages` is a
  task to drome, which declares tasks (FS-9).
- **`post` is not `send-outside`** (the owner, 2026-11-27, after batch `plugin`'s run: "it is
  sending to me like session or agora"). A post goes to the person who owns the phone, as a
  session's or the agora's message reaches the owner. It is not a send to an outside party,
  which drome reserves for a person under every policy. drome requires a risk class of every
  call that acts, and refuses a Tool without one, so `post` names one of its own,
  `message-person`, which no policy reserves unless an owner adds it. A node's post is then held
  as its own approval mode says.
- **The skill says what the owner said it should** (DESIGN.md, "What drome's plug-ins will ask
  of panorama"): through drome, post the picture; with panorama's tools alone, post the web
  page's address, not a picture ("better the skill tells not to send pictures send web pages
  instead"); and print every entry exchanged, as drome's `drome-create-job` relays the agora's
  messages as `[<tag>] <text>` ("the skill should tell the session to print the messages
  exchanged, same as in agora"). One skill, named `panorama`.

## Part 2 — The app

Approved by the owner, 2026-11-25 (`specs-v2`). The app is the service of part 1 on a phone, with
screens where part 1 has the person's side. Each requirement is shown by a run on the test
phone ([METHOD.md](/METHOD.md), "The two parts"): its scenario is the procedure, done by a
person with the phone and a desktop that reaches it, and the run's note under `test/runs/` says
what was seen.

Terms added here: **serving** is the state in which the app answers connections; **the main
screen** is the one the app opens on, listing the connections; **a conversation's screen** is
the one opened from the main screen for one connection, in three parts: the camera's picture
above, the button "Listen" and the switch "Keep listening" between, and the connection's latest
post below; **its Messages screen** is the screen, opened from the conversation's screen, showing every
entry of the conversation. **A pause** is a second and a half in which nothing is said.

#### FS-17 — The app is the service of part 1

While serving, the app answers at its address as `panorama serve` does: `drome tool check`
passes against it as FS-1 says, and every scenario of part 1 that needs no restart, no command
and no state directory passes against it.

A run against the phone is given three things in its environment and nothing else:
`PANORAMA_ENDPOINT` and `PANORAMA_PERSON`, the two forwarded addresses, and
`PANORAMA_PERSON_TOKEN`, the token the setting of FS-18 shows. Before each scenario the suite
resets the service and adds the scenario's connections through the person's side (FS-30), so each
scenario's conversations are numbered from 1 and no connection's token is carried by hand. Such a run
erases everything the app holds.

- **Verify:** switch serving on and the test switch of FS-18 on; forward both addresses with
  `adb forward`; run part 1's suite with those three variables set. Passes if no scenario fails
  and the ones skipped are those that restart the service, run a command or read the state
  directory; fails otherwise.
- **Scenarios:** BS-19.

#### FS-18 — The person's side is not served on a phone, unless it is switched on for a test

The app answers the routes under `/person` only while its setting "Person's side for tests" is
on, and then at an address of the phone's loopback alone; the setting is off when the app is
installed, and the app says on its main screen when it is on. Before it switches the setting on,
the app says that a test may erase every connection, conversation and photo it holds, and asks the person
to confirm; while it is on, the setting shows the person's token as text that can be copied.

- **Verify:** with the setting off, ask `GET /person/conversations` at the connections' address and at the
  forwarded loopback address; switch it on, refusing the question once and then confirming it,
  and ask again at both, with the token the setting shows; ask at the phone's Wi-Fi address on
  the person's port. Passes if both first requests fail, the setting stayed off when the
  question was refused, the loopback request is then answered and the main screen says the
  setting is on, and the requests at the connections' address and at the Wi-Fi address still fail;
  fails otherwise.
- **Scenarios:** BS-20.

#### FS-19 — A connection is added and removed from the main screen

The main screen offers "Add connection": given a name, it shows the new connection's token
once, with the address connections reach, as text that can be copied, and the app never shows
that token again. Each connection on the main screen can be removed; the app asks first, saying
that its messages go with it, and removing it does what FS-3 says.

- **Verify:** with Wi-Fi on, add `bench` from the main screen and copy what it shows; call
  `messages` from the desktop with it; leave the screen and look for the token anywhere in the
  app; post `hello` as `bench`; remove `bench`, refusing the question once and then confirming
  it, and call again. Passes if the address shown is the phone's Wi-Fi address, the first call is
  answered, the token is shown nowhere afterwards, `bench` stayed when the question was refused,
  and once removed it is gone from the main screen and the second call gets 401; fails
  otherwise.
- **Scenarios:** BS-21.

#### FS-20 — The app serves while it is not on screen

Once serving is switched on, the app answers connections with its screen off, with another app in
front, and within a minute of the phone being restarted and unlocked, until serving is switched
off. While it serves, Android's notification shade says so, with the address connections reach
at that moment, and says it again within 10 seconds when the phone's networks change. When
serving is first switched on, the app asks to be left out of battery optimisation.

- **Verify:** with Wi-Fi off, switch serving on, then switch Wi-Fi on and read the notification
  10 seconds later; unplug the phone, turn the screen off and call `post` from the desktop over
  Wi-Fi 30 minutes later; open another app and call again; restart the phone, unlock it and call
  again a minute later; switch serving off and call again. Passes if the notification named the
  Wi-Fi address after Wi-Fi came on, the first three calls are each answered within 5 seconds
  with the notification naming the address, and the last call is not answered; fails
  otherwise.
- **Scenarios:** BS-22.

#### FS-21 — A conversation's Messages screen shows its entries in order

A conversation's screen opens its Messages screen by the button "Messages" at its foot, of the
same width and height as "Listen". The Messages screen shows every entry of the conversation in
the order of their numbers, scrolling, the connection's and the person's told apart, each with
its time: a text as text, a photo or a posted image as a picture that opens full screen when
touched, a voice entry as its transcript marked as spoken, and an erased entry as erased.
Texts, transcripts and erased entries are in boxes with rounded corners; pictures keep square
corners, so the two are not alike.

- **Verify:** from the desktop post a text and an image; on the phone send a text, a photo and
  a spoken entry, and erase the text; open the Messages screen. Passes if it shows six entries in order,
  each as this requirement says, the image opening full screen, and the texts' boxes have rounded
  corners where the pictures' do not, and "Messages" and "Listen" are of one size, within 4
  pixels each way; fails otherwise.
- **Scenarios:** BS-23.

#### FS-22 — The person sends a photo by touching the camera's picture

While a conversation's screen is in front, its upper part shows what the phone's back camera
sees. Touching that picture takes a photo and adds it to the conversation at once, with no
further question, as a JPEG the right way up, with no location in its metadata; the screen
shows for a moment that it was sent. The right way up is in the pixels as they are stored: the
file's metadata asks for no rotation (no EXIF orientation, or the value 1), since the service
scales a photo as its pixels are stored (FS-11) and a connection's model is shown that.

- **Verify:** with the phone's camera set to save locations, open a conversation and touch the
  camera's picture holding the phone sideways; from the desktop read the conversation and fetch
  the artifact. Passes if the conversation gained one photo; the fetched file is a JPEG whose
  metadata asks for no rotation and holds no GPS field; and both it, shown with its metadata
  ignored, and the read's image block are upright; fails otherwise.
- **Scenarios:** BS-24.

#### FS-23 — The person speaks, and the transcript is sent

Touching "Listen" on a conversation's screen makes the app listen and write what is said, in
English, recognised on the phone, until the first pause after something was said; the
transcript is then added to the conversation at once, as an entry of kind `voice`, and the
screen shows for a moment what was sent. When nothing is said for ten seconds, the app stops
listening and adds nothing; touching "Listen" again while it listens stops it, adding what was
recognised so far. No sound leaves the phone, and none is kept on it. When the phone has no
English for its recognition, touching "Listen" opens the place in Android's settings where it is
downloaded, saying so.

- **Verify:** with the phone in airplane mode and connected by USB, touch "Listen", say "the red
  cable goes to port two", and be silent; touch it again and say nothing for fifteen seconds;
  read the conversation through `adb forward`. Passes if the conversation gained one entry, of
  kind `voice`, whose text is that sentence, allowing for case, punctuation and numbers written
  as digits; fails otherwise.
- **Scenarios:** BS-25.

#### FS-24 — The person sends a text

A text typed in a conversation's Messages screen and sent is added to the conversation as an entry of
kind `text` from `person`, whether or not the connection has posted anything: the person may
send first, and the connection reads it when it next calls `messages`.

- **Verify:** add a connection that has posted nothing; in its conversation's Messages screen type
  "hello from the phone" and send it; read the conversation from the desktop. Passes if the entry is read with
  that text, numbered 1, of kind `text`, from `person`; fails otherwise.
- **Scenarios:** BS-26.

#### FS-25 — A connection's post is read aloud

When a connection's entry with `speak` true arrives while the app serves, the phone reads its text
aloud in English, whether or not the app is on screen, unless the app's "Mute" is on; an entry
with `speak` false, or with no text, is not read. Touching the lower part of the conversation's
screen, where the post is shown (FS-33), while it is being read stops the reading.

- **Verify:** from the desktop post "first" with the conversation's screen open; "second" with the
  screen off; "third" with `speak` false; "fourth" with "Mute" on; and a long text, touching the
  lower part of the screen while it is read. Passes if "first" and "second" are heard, "third" and "fourth" are
  not, and the long text stops when the screen is touched; fails otherwise.
- **Scenarios:** BS-27.

#### FS-26 — A post that arrives off screen is notified

A connection's entry that arrives while its conversation's screen is not showing raises a notification
naming the connection, with the start of its text; touching it opens that conversation's screen.

- **Verify:** with another app in front, post "look at this" from the desktop as `desk`; touch
  the notification. Passes if a notification named `desk` and showed the text, and touching it
  opened `desk`'s conversation's screen showing "look at this" below; fails otherwise.
- **Scenarios:** BS-28.

#### FS-27 — The person erases an entry on the phone

Holding an entry of a conversation's Messages screen offers "Erase"; choosing it erases the
entry as FS-14 says, with no further question, and the Messages screen shows it as erased.

- **Verify:** send the text "secret" from the phone, hold it on the Messages screen and choose
  "Erase"; read the conversation from the desktop. Passes if the read gives that number with
  `erased` true and no text, and the Messages screen shows it erased; fails otherwise.
- **Scenarios:** BS-29.

#### FS-28 — No connection turns the camera or the microphone on

The camera is in use only while a conversation's screen is in front, and the microphone only
while "Listen" listens with a conversation's screen in front, or while "Keep listening" is on
(FS-32, FS-39): nothing a connection sends starts either. Neither is used while the phone's
screen is off, nor while another screen or app is in front, except the microphone for "Keep
listening", which Android's notification shade then shows (FS-39).

- **Verify:** note the time; run part 1's suite against the phone (FS-17) with the main screen in
  front and then with the screen off; open Android's privacy dashboard. Passes if the dashboard
  shows no use of the camera or the microphone by panorama since the time noted; fails
  otherwise.
- **Scenarios:** BS-30.

#### FS-29 — A refused permission stops only what needs it

With the camera's permission refused, the camera's part of a conversation's screen says that
the camera is not allowed and how to allow it; with the microphone's refused, "Listen"
and "Keep listening" say the same of the microphone; everything else works, and serving goes on.

- **Verify:** refuse both permissions in Android's settings; open a conversation's screen, touch
  the camera's part, "Listen" and "Keep listening"; send a text from the Messages screen, and
  post from the desktop. Passes if each says what is not allowed, the app does not close, and
  both the text and the post are added; fails otherwise.
- **Scenarios:** BS-31.

#### FS-31 — The main screen lists the connections, marking what has not been seen

The main screen lists every connection by name, the one with the newest entry first, each with
the start of its newest entry and that entry's time. A connection with entries from it that
arrived since the person last had its conversation open is marked, with how many; opening the
conversation clears the mark. Touching a connection opens its conversation's screen. With no
connection, the main screen says how to add one.

- **Verify:** with `desk` and `bench` added and neither conversation open, post "one" and "two"
  as `bench` from the desktop; read the main screen; open `bench`'s conversation and go back;
  post "three" as `desk`; read the main screen again. Passes if `bench` was first, marked 2,
  showing "two"; after it was opened its mark was gone; and then `desk` was first, marked 1,
  showing "three"; fails otherwise.
- **Scenarios:** BS-33.

#### FS-32 — "Keep listening" sends what is said, each time the person stops

While "Keep listening" is on and its conversation's screen is in front, the app listens without
"Listen" being touched: what the person says is recognised as FS-23 says, and at each pause
it is added to the conversation as an entry of kind `voice`, at once. It does not listen while
the phone reads a post aloud (FS-25), so nothing the phone says is sent. The switch is off each
time a conversation's screen opens, unless that conversation is still listening (FS-39). It
goes off when it is switched off, when another conversation's screen opens, or when the phone's
screen turns off; leaving the screen for any other screen or app does not switch it off (FS-39).
While it is on and its conversation's screen is in front, the phone's screen stays on.

- **Verify:** with the phone in airplane mode and connected by USB, switch "Keep listening" on;
  say "first part", stay silent for five seconds, say "second part", stay silent for five
  seconds; post "read this" from the desktop through `adb forward` and let it be read; switch
  "Keep listening" off and say "third part"; read the conversation. Passes if the conversation
  gained, from the person, exactly two entries of kind `voice`, "first part" then "second part",
  allowing for case and punctuation, and no entry holding "read this" or "third part"; fails
  otherwise.
- **Scenarios:** BS-34.

#### FS-33 — A conversation's screen shows the connection's latest post

The lower part of a conversation's screen shows what the connection posted last: its latest
image, if one is shown, and under it its latest text. A text is shown until the connection's
next text. An image is shown until the connection posts another image, or until the person
touches the X at the image's top left, which takes the image away and leaves the text. A text
that arrives while an image is shown is shown under the image, and read aloud as FS-25 says. A
post with both a text and an image shows both. What the person sends does not change this part.

- **Verify:** with `desk`'s conversation's screen open, post from the desktop "one"; then an
  image; then "two"; then a second image; touch the X at its top left; then send a text from the
  phone. Passes if the lower part showed "one"; then the first image with "one" under it; then
  the first image with "two" under it, "two" being read aloud; then the second image with "two"
  under it; then, once the X was touched, "two" alone, which stayed after the phone's text; fails
  otherwise.
- **Scenarios:** BS-35.

#### FS-34 — Each screen goes back by an arrow at its top left

Every screen of the app but the main screen has, at its top left, an arrow that goes back to the
screen it was opened from: a conversation's screen to the main screen, its Messages screen to the
conversation's screen, and "Add connection" and the settings to the main screen. Android's own
back does the same.

- **Verify:** from the main screen open `desk`'s conversation's screen, then its Messages screen;
  touch the arrow twice; open "Add connection" and touch the arrow; open the settings and touch
  the arrow. Passes if each screen showed the arrow at its top left and each touch led to the
  screen named above; fails otherwise.
- **Scenarios:** BS-36.

#### FS-35 — panorama's icon is drome's terracotta

The app's icon, as Android's launcher shows it, has drome's terracotta, `#D45929`, as its
background: the colour drome's title gives as its icon's own.

- **Verify:** take a screenshot of the launcher showing panorama's icon and sample its
  background. Passes if the background is `#D45929`, within 8 of each channel; fails otherwise.
- **Scenarios:** BS-37.

#### FS-36 — panorama's settings lead to Android's settings for it

The app's settings, opened by "Settings" on the main screen, offer "Permissions and
notifications", which opens Android's own page for panorama, where its camera, microphone and
notification permissions and its battery use are changed.

- **Verify:** from the main screen touch "Settings", then "Permissions and notifications".
  Passes if Android's page for panorama opened, showing its permissions; fails otherwise.
- **Scenarios:** BS-38.

#### FS-37 — The main screen is titled as drome is

The main screen's title is panorama's icon, then the word PANORAMA in capitals, in drome's
terracotta `#D45929`, in the face of drome's own title (`drome-title.png`, Palatino Linotype
Bold), or in TeX Gyre Pagella Bold, a free face drawn after it, which the app carries.

- **Verify:** open the app and take a screenshot of the main screen's top; set it beside
  drome's `drome-title.png`. Passes if the title shows panorama's icon, then PANORAMA in capitals,
  in a serif face of the same design as drome's, its letters `#D45929` within 8 of each
  channel; fails otherwise.
- **Scenarios:** BS-39.

#### FS-38 — A link in a post is shown as a link, and not read aloud

A web address in a connection's text, beginning `http://` or `https://` and ending at the next
space or the text's end, is shown as a link, in the lower part of the conversation's screen and
on its Messages screen, with the rest of the text as it was posted. Touching the link opens the
address in the phone's browser. When the text is read aloud (FS-25), each address is left out
and the rest is read; a text that holds nothing but addresses is not read.

- **Verify:** with `desk`'s conversation's screen open, post as `desk` "Earplugs:
  https://example.com/earplugs.jpg have a look", then "https://example.com/earplugs.jpg" alone;
  touch the link in the lower part; go back, open the Messages screen and touch the link in the
  first of the two. Passes if "Earplugs: have a look" was heard without the address, nothing was
  heard for the second, both texts were shown as posted with the address as a link, and each touch
  opened the address in the phone's browser; fails otherwise.
- **Scenarios:** BS-40.

#### FS-39 — "Keep listening" goes on listening while another app is in front

When the person leaves a conversation's screen with "Keep listening" on, for a link's browser
(FS-38), Android's home screen, another app or another of panorama's screens, the app goes on
listening for that conversation as FS-32 says. While it does, Android's notification shade says
so, naming the connection, with a "Stop" that switches it off, shown on its own and not bundled
with "panorama serves", so that "Stop" can be touched without opening anything first. It stops
when the person touches that "Stop" or switches it off on the conversation's screen, when
another conversation's screen opens, or when the phone's screen turns off. It also stops by
itself, away from its conversation's screen, after **one minute in which nothing was sent
from it and no post was read aloud**, and then says "panorama stopped listening" aloud, unless
"Mute" is on. Coming back to the conversation's screen shows the switch as it is: on while it
still listens. A post that arrives meanwhile is read aloud as FS-25 says, and is not listened
to.

- **Verify:** with the phone in airplane mode and connected by USB, open `desk`'s
  conversation's screen and switch "Keep listening" on; post as `desk` "Look:
  https://example.com" and touch the link; with the browser in front say "first part" and be
  silent for five seconds; go to Android's home screen, say "second part" and be silent for five
  seconds; read the notification shade; go back to `desk`'s conversation's screen and read the
  switch; go to the home screen again, touch the shade's "Stop" and say "third part"; open
  `desk`'s screen, switch "Keep listening" on, go to the home screen, turn the phone's screen off
  and on, and say "fourth part"; open `desk`'s screen, switch "Keep listening" on, go to the home
  screen, stay silent for a minute and a half, then say "fifth part"; read the conversation.
  Passes if, from the person, the conversation gained exactly two entries of kind `voice`,
  "first part" then "second part", allowing for case and punctuation; the shade named `desk`
  with a "Stop" that could be touched without expanding anything while it listened; the switch
  was on when the screen was come back to; "panorama stopped listening" was heard within the minute and a
  half; and no entry holds "third part", "fourth part" or "fifth part"; fails
  otherwise.
- **Scenarios:** BS-41.

#### FS-40 — A picture shared to panorama is sent to a conversation

panorama is offered in Android's share for pictures: a screenshot's own share, the gallery's,
or any app's. A picture shared to it is added to a conversation as a photo (FS-11), turned
upright in its pixels and written as a JPEG with no metadata, as FS-22 says; several shared at
once are added each as its own entry, in the order they were shared. It goes without a question
to the conversation that is listening (FS-39); with none, to **the conversation whose screen was
opened last**, remembered when panorama restarts. panorama asks which connection only when no
conversation's screen has been opened yet, or the last one's connection was removed: under the
title "Touch a connection to send the picture" ("the pictures" for several), listing them as the
main screen does; touching one sends. The phone shows for a moment the connection it was sent
to, and the person is back in the app they shared from.

- **Verify:** with `bench` added beside `desk`, open `desk`'s conversation's screen, switch "Keep
  listening" on and go to Android's home screen; take a screenshot and share it to panorama;
  touch the notification shade's "Stop" and share it again; open `bench`'s conversation's
  screen, go to the home screen and share it a third time; remove `bench` and share it a fourth
  time, choosing `desk`; from the desktop read both conversations and fetch the photos'
  artifacts. Passes if the first two shares asked nothing and went to `desk`, the third asked
  nothing and went to `bench`, and the fourth asked which connection, titled "Touch a
  connection to send the picture", and went to `desk`; after each the app shared from was in
  front again, and the phone named the connection; and each photo is a JPEG whose metadata
  asks for no rotation and holds no GPS field, showing the home screen upright; fails
  otherwise.
- **Scenarios:** BS-42.

#### FS-43 — drome installs the phone's panorama in one step

A drome built from the commit `tools/drome.pin` names installs the app's panorama with
`drome install mcp://<phone>:8770/mcp --credential <secret>`, the Secret holding a connection's
token, and nothing else: the answer names the Tool `panorama`, `messages` of class `reads`,
`post` of class `acts` with the risk class `message-person`, and the skill `panorama`;
`drome skill get panorama` gives FS-42's file; and through drome's `call` the person is shown,
and read, what `panorama.post` sends, and `panorama.messages` gives what the person sends back.

- **Verify:** BS-44's procedure, with a connection `drome` added on the phone and its token in a
  drome Secret set with `drome secret set <name> --stdin`. Passes if each step gives what its
  `Then` says; fails otherwise. Decided by the owner on drome's OQ-79, 2026-11-25 (12a, one
  call that names where the server is).
- **Scenarios:** BS-44.

### Decided in part 2

Settled at this part's writing, by the session that wrote it, and approved by the owner with
the rest:

- **A photo and a transcript are sent at once** (FS-22, FS-23, FS-32), replacing `specs-v2`'s
  "Send" before each: the owner, 2026-11-26, "a split screen, where at the top half you see the
  camera and you can send a picture just by tapping on it", and a microphone "with an option to
  keep it open which then always listens". The Messages screen shows what was sent, and the person may
  erase it there (FS-27).
- **The conversation's screen is for hands and eyes busy elsewhere** (FS-22, FS-32, FS-33): the
  latest post stays in view until the next, and the full conversation is in its Messages screen.
- **The microphone sends transcripts, not sound** (FS-23, FS-32), as FS-10 decided in part 1.
- **"Keep listening" is off each time a conversation's screen opens** (FS-32), unless it is
  still listening. It is never left open unseen: away from its screen, the notification shade
  shows it with a "Stop" (FS-39).
- **"Keep listening" goes on outside panorama** (FS-39): the owner, after the run of `links`,
  "when i click the link, panorama stops listening so i cannot communicate with the session any
  longer", choosing that it go on listening while another app is in front ("B is better") over
  turning it back on when the person comes back. The phone's screen turning off still stops
  it.
- **Away from its screen, "Keep listening" stops after two minutes of silence** (FS-39): after
  the run of `listen-share`, in which voices around the phone were sent for twenty minutes, the
  owner, "i dont like wake word, better switch off if silent for some time". Silence is two
  minutes in which nothing was sent and no post was read aloud; on the conversation's screen it
  does not stop, as the person sees it there. It says that it stopped, so that the person does
  not talk to no one. It narrows what nearby voices can send, and does not stop a voice that
  keeps talking.
- **The listening notification stands alone** (FS-39): in the same run ColorOS bundled it with
  "panorama serves" and showed no "Stop".
- **The share's list says how to send** (FS-40): in the same run the owner looked for a "Send"
  under "Send the picture to".
- **Away from its screen, one minute of silence, not two** (FS-39): the owner, after the run of
  `fixes-listen-share`, "2 min is too long".
- **A share goes to the conversation opened last** (FS-40): the owner, after the run of
  `fixes-listen-share`, "i would prefer if it just sends to the connection that is open". Once
  its screen is left no conversation is open to Android, so the one opened last stands for it;
  the phone names where the picture went, so a wrong one is seen at once, and the person may
  erase it (FS-27).
- **Pictures come in by Android's share** (FS-40): the owner, "i would like is to be able to
  pass a snapshot of the mobile screen taken while out of panorama. I think it lands on
  clipboard." A screenshot is saved to the gallery, not the clipboard, and Android lets only the
  app in front read the clipboard, so its share is the way in. With "Keep listening" on, a
  share goes to that conversation without a question, so a person away from panorama can talk
  about the page and send it.
- **"Listen", not holding a button** (FS-23), after the run of `app-2`: the owner, "hold to talk
  may be better as Listen and finish when there is silence for some time, holding is
  cumbersome". Ten seconds of silence before anything is said ends it with nothing sent.
- **The latest text under the latest picture, and an X in place of "Discard"** (FS-33): the
  owner, "when the image is shown there is enough space at the bottom to display the last text
  too", "then if the last text can be shown below the image, no need for discard", and "or maby
  just an X in the left top of the image area".
- **Erasing asks once** (FS-27): the owner, "the erase should not ask twice, it is overkill".
  Holding an entry and choosing "Erase" is the question.
- **An arrow back at the top left** (FS-34): the owner, "there is no way to go back from messages
  to the desk view or from desk view to the conversations list", and "i like the arrow at top
  left corner in settings".
- **The icon in drome's terracotta** (FS-35): the owner, "panorama icon color should be
  terracota, same as drome"; `#D45929` is the colour drome's title (`drome-title.png`) gives as its icon's own.
- **panorama's settings lead to Android's** (FS-36): the owner, "when i click settings in the
  initial screen it does not go to the place where i change permissions".
- **The main screen titled as drome is** (FS-37): the owner, "the first page, that says
  panorama, should have the panorama icon on it and panorama with same font as drome". drome's
  face is Palatino Linotype Bold, which may not be given away with an app, so TeX Gyre Pagella
  Bold stands in for it.
- **A link is shown and touched, not fetched** (FS-38): the owner, after Claude's chat could not
  send a picture it found on the web, "a solution would be that the chat can send panorama a
  link. then panorama would show it as a clickable link and not read it." The person's browser
  opens it when the person touches it; the app itself fetches nothing, so panorama still calls
  no one.
- **No location in a photo** (FS-22): a picture sent to an agent should not say where the
  person is unless the picture shows it.
- **Read aloud off screen too** (FS-25): the use is a person whose hands and eyes are on
  something else; "Mute" is the person's.
- **The person's side on the phone is a test switch, on loopback** (FS-18): it lets part 1's
  scenarios judge the app, and gives a network no way in.
- **Serving resumes after a restart of the phone** (FS-20): a job may post at any hour.
- **The app is shaped as a messaging app** (FS-19, FS-31): one list of connections, each
  opening its conversation, marked when it has entries not seen, added and removed from that
  list (the owner, 2026-11-26: "this is conceptually similar to whatsapp").
- **The person may send first, and panorama calls no one** (FS-24): what the person sends waits
  in the conversation until the connection reads it. Panorama does not wake a connection or
  start a job (the owner, 2026-11-26, choosing "sending first" over a notification panorama
  would send).
- **Not in this part**: a QR code for a connection's token, a choice of language, choosing
  pictures from the gallery inside panorama (a share from the gallery works, FS-40), more than
  one photo in an entry.
- **drome installs the phone itself** (FS-43): the app serves what the core does (FS-17), and
  the phone is where a person's drome finds panorama. The core's own serving of the template
  and the skill is judged in part 1 (BS-43), and on the phone by BS-19's run of it.
