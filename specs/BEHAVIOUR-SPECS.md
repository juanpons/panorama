# panorama — behaviour specs

**Status: approved by the owner, 2026-11-25: part 1 as `specs-v1`, part 2 as `specs-v2`; BS-1's
table as `specs-v3`; BS-32 and the changes to BS-19, BS-20 and BS-24 as `specs-v5`.** **Approved
by the owner, 2026-11-26, as `specs-v6`: "connections" and "conversations" in place of "callers" and
"threads" in every scenario; BS-3, BS-21, BS-22 and BS-26 changed; BS-33 added.** **Approved by the
owner, 2026-11-26, as `specs-v7`: BS-23 to BS-29 and BS-31 changed for the conversation's screen in three parts
and its Messages screen; BS-34 and BS-35 added.** **Approved by the owner, 2026-11-26, as `specs-v8`, after the run of
batch `app-2`: BS-25, BS-29, BS-31 and BS-35 changed; BS-36 and BS-37 added.** **Approved by the owner, 2026-11-26, as `specs-v9`: BS-23 changed (rounded boxes, and "Messages" the size of "Listen").** **Approved by the owner, 2026-11-26, as `specs-v10`: BS-38 added.** **Approved by the owner, 2026-11-26, as `specs-v11`: BS-37 changed (`#D45929`); BS-39 added.** **Approved by the owner, 2026-11-26, as `specs-v13`: BS-40 added.** **Approved by the owner, 2026-11-26, as `specs-v14`: BS-41 and BS-42 added.** **Approved by the owner, 2026-11-26, as `specs-v15`, after the run of
`listen-share`: BS-41 and BS-42 changed.** **Approved by the owner, 2026-11-26, as `specs-v16`: BS-41 (one minute) and BS-42 changed.** **Approved by the owner, 2026-11-27, as `specs-v17`: BS-1's first row (T-15, T-16); BS-43 and BS-44 added.** **Approved by the owner, 2026-11-27, as `specs-v18`: BS-44's risk class is `message-person`, and its Tool is named at any version.** One
scenario, `BS-n`, for each thing [FUNCTIONAL-SPECS.md](FUNCTIONAL-SPECS.md) requires, in Gherkin.
The feature files under `test/features/` are generated from the blocks below and never edited by
hand.

## How a scenario is written

- **Tags.** `@BS-n`, never reused; `@FS-n` for each requirement it tests; `@part-1` or `@part-2`
  on the feature.
- **Outside only.** A step does what a connection or the person can do: an MCP request, an artifact
  route, the person's side, a command of `panorama`, a look at the state directory's files. No
  step reads the service's database.
- **One wording per step.** A step said once is said the same way everywhere.
- **Names.** `ana` and `ben` are connections, each added before the scenario with a token of its
  own. "The person" acts through the person's side with the person's token.

## Part 1 — The service

```gherkin
@part-1
Feature: The service

  Background:
    Given a panorama serving on a fresh state directory, with the connections "ana" and "ben"

  @BS-1 @FS-1
  Scenario Outline: panorama serve keeps the tool specification
    When drome's tool check is run against it with "ana"'s token, <how>
    Then the check writes no "fail"
    And it writes "pass" for <rules>

    Examples:
      | how                                             | rules                              |
      | plainly                                         | T-1, T-2, T-3, T-4, T-14, T-15 and T-16 |
      | calling "messages" with a wait of 120 seconds   | T-6, T-7, T-8, T-9 and T-10        |
      | calling "post" with an artifact as its "image"  | T-5, T-11 and T-12                 |

  @BS-2 @FS-2
  Scenario: A connection is who its token names
    When "messages" is called with "ana"'s token, with no token, and with the token "x"
    Then the first call is answered
    And the other two get the status 401
    And no file of the state directory holds "ana"'s token

  @BS-3 @FS-3
  Scenario: A removed connection is gone, with everything of it
    Given "ana" posted the text "gone with ana" and a PNG she sent
    When "ana" is removed, and then calls "messages"
    And the person's side lists the conversations
    And "ana" is added again, and reads from 0
    Then the call gets the status 401
    And the list has no conversation of "ana"
    And no file of the state directory holds "gone with ana" or the PNG's bytes
    And the new "ana" is given no entries

  @BS-4 @FS-4
  Scenario: Each connection has a conversation of its own
    Given "ana" posted "from ana", and "ben" posted "from ben"
    And the person added the text "for ana" to "ana"'s conversation
    When "ana" and "ben" each read from 0
    Then "ana" is given "from ana" and "for ana", numbered 1 and 2
    And "ben" is given "from ben" alone, numbered 1

  @BS-5 @FS-5
  Scenario: Entries are numbered in the order they were added, each once
    When "ana" posts 50 texts while the person adds 50 to her conversation, and "ana" sends one of hers twice with one idempotency key
    Then "ana"'s conversation holds 100 entries numbered 1 to 100, none repeated
    And the post sent twice answered the same number both times

  @BS-6 @FS-6
  Scenario Outline: post adds a text, an image, or both
    Given "ana" sent a PNG as an artifact
    When "ana" posts <what>
    Then <answer>
    And "ana"'s conversation holds <entries>

    Examples:
      | what                                | answer                                                          | entries    |
      | the text "hello"                    | the post is numbered 1                                          | 1 entry    |
      | the PNG with no text                | the post is numbered 1                                          | 1 entry    |
      | the text "look" with the PNG        | the post is numbered 1                                          | 1 entry    |
      | neither a text nor an image         | the post is refused "bad-arguments"                             | no entries |
      | a text of 65537 bytes               | the post is refused "message-too-long", naming 65537 and 65536  | no entries |
      | a text of 65536 bytes               | the post is numbered 1                                          | 1 entry    |

  @BS-7 @FS-7
  Scenario: An entry says whether it is to be read aloud
    Given "ana" posted "one", and "two" with "speak" false
    When the person's side reads "ana"'s conversation, and "ana" reads from 0
    Then the person's side gives "speak" true for 1 and false for 2
    And "ana"'s read gives no "speak"

  @BS-8 @FS-8
  Scenario: messages gives what was added after a number
    Given "ana" posted "a"
    And the person added the text "b" and the transcript "c" to "ana"'s conversation
    When "ana" reads after 1
    Then she is given 2, from "person", of kind "text", with a time and the text "b"
    And 3, from "person", of kind "voice", with a time and the text "c"

  @BS-9 @FS-9
  Scenario Outline: A read waits for the next entry
    When "ana" reads after her conversation's last number with a wait of 2 seconds, <declaring>, and the person adds the text "late" 4 seconds later
    Then <answer>

    Examples:
      | declaring            | answer                                                                                  |
      | declaring tasks      | the read is a task, "working" at 3 seconds and "completed" with "late" after it is added |
      | declaring no tasks   | the read is answered at 2 seconds with no entries                                       |

  @BS-10 @FS-10
  Scenario: A voice entry holds its transcript and no sound
    When the person's side is sent the transcript "turn left" for "ana"'s conversation, and then an entry carrying a field "audio"
    Then "ana" reads one entry, of kind "voice", with the text "turn left"
    And the second request got the status 400

  @BS-11 @FS-11
  Scenario: A photo is an artifact, and is shown in the answer
    Given the person added a JPEG of 4000 by 3000 pixels to "ana"'s conversation
    When "ana" reads from 0, and fetches the artifact the entry names
    Then the entry is of kind "photo", its image naming the SHA-256 and the size of the bytes added
    And the fetch answers those bytes
    And the read's content holds one image block, a JPEG of 1568 by 1176 pixels

  @BS-17 @FS-11
  Scenario: An answer shows its newest four photos
    Given the person added 6 photos to "ana"'s conversation
    When "ana" reads after 1
    Then she is given 5 entries, each naming its artifact
    And the read's content holds 4 image blocks, those of the entries 3 to 6

  @BS-12 @FS-12
  Scenario Outline: An image a connection posts is an artifact it sent first
    When "ana" <does>
    Then <answer>

    Examples:
      | does                                                  | answer                                                                                   |
      | sends a PNG as an artifact and posts it               | the post is numbered 1, and the person's side gives the entry with its image             |
      | posts the digest of an artifact she never sent        | the post is refused "artifact-not-found"                                                 |
      | sends 100 bytes of text as an artifact and posts them | the post is refused "not-an-image", with a complaint naming the artifact's digest        |

  @BS-13 @FS-13
  Scenario: The artifact routes keep what is sent, to the connection it belongs to
    Given "ana" sent a PNG as an artifact
    And the person added a photo to "ana"'s conversation
    When "ana" sends a body to the address of another digest
    And "ben" asks for "ana"'s PNG and for the photo, each with HEAD and with GET
    Then "ana" reads her PNG back from its address
    And her second send got the status 400, and a HEAD for that address 404
    And each of "ben"'s four requests got the status 404

  @BS-18 @FS-13
  Scenario: An artifact over 32 MiB is refused
    When "ana" sends an artifact of 32 MiB and one byte
    Then the send got the status 413
    And a HEAD for its address gets 404

  @BS-14 @FS-14
  Scenario: The person erases an entry, and its number stays
    Given the person added the texts "a" and "secret" and a photo to "ana"'s conversation
    When the person erases the entries 2 and 3
    And "ana" reads from 0, and fetches the photo's artifact
    Then she is given 1 with its text, and 2 and 3 with "erased" true and no text or image
    And the fetch got the status 404
    And no file of the state directory holds "secret" or the photo's bytes

  @BS-15 @FS-15
  Scenario: What the service holds is there after a restart
    Given "ana" posted the text "kept" and a PNG she sent, and the person added a photo to her conversation
    When the service is stopped and started on the same state directory
    And "ana" reads from 0, and fetches both artifacts
    Then she is given the three entries, numbered 1 to 3
    And each fetch answers its bytes

  @BS-16 @FS-16
  Scenario: The person's side is not reached from the connections' address
    When the conversations are asked for at the connections' address with the person's token
    And at the person's address with "ana"'s token, with no token, and with the person's token
    Then the first request got the status 404
    And the next two got the status 401
    And the last lists the conversations of "ana" and "ben"

  @BS-32 @FS-30
  Scenario: The person's side adds and removes connections, and empties the service
    When the person's side adds the connection "cy", who posts "hello" with the token answered
    And the person's side is asked to add "cy" again
    And the person's side removes "cy", who then calls "messages"
    And the person's side adds "cy" again, and resets the service
    And the conversations are listed, and "ana" calls "messages"
    And the person's side adds "cy" once more, who posts "again"
    Then the first post is numbered 1
    And the second adding got the status 409
    And the removed connection's call got the status 401
    And the list after the reset is empty, and "ana"'s call got the status 401
    And "cy" reads one entry, numbered 1, with the text "again"
  @BS-43 @FS-41 @FS-42
  Scenario: panorama serves its template and its skill for drome
    When "ana" lists the resources, and reads "drome://tool.yaml" and "skill://panorama/SKILL.md"
    Then the list holds "drome://tool.yaml" of type "application/yaml" and "skill://panorama/SKILL.md" of type "text/markdown", and nothing else
    And the text of "drome://tool.yaml" is byte for byte the file "specs/drome/tool.yaml"
    And the text of "skill://panorama/SKILL.md" is byte for byte the file "specs/drome/skills/panorama/SKILL.md"
```

## Part 2 — The app

Approved by the owner, 2026-11-25 (`specs-v2`). These scenarios are procedures: a person does
them with the test phone, and a desktop reaches the phone's addresses through `adb forward`.
behave does not run them; a run's note under `test/runs/` gives each as seen or not seen.
"`desk`" is a connection added on the phone, whose token the desktop holds.

```gherkin
@part-2
Feature: The app

  Background:
    Given panorama installed on the test phone and serving, with the connection "desk" added

  @BS-19 @FS-17
  Scenario: The app is the service of part 1
    Given the setting "Person's side for tests" is on, and both addresses are forwarded to the desktop
    When part 1's suite is run against the phone, given the two addresses and the person's token alone
    Then no scenario fails
    And the scenarios skipped are those that restart the service, run a command or read the state directory

  @BS-20 @FS-18
  Scenario: The person's side is not served on a phone, unless it is switched on for a test
    Given the setting "Person's side for tests" is off
    When the conversations are asked for at the connections' address and at the forwarded loopback address
    And the person switches the setting on, refusing the app's question once and then confirming it
    And they are asked for again at both, and at the phone's Wi-Fi address on the person's port
    Then both requests made with the setting off failed
    And the app said that a test may erase what it holds, and the setting stayed off when the question was refused
    And with it on, the loopback request is answered, and the other two fail
    And the main screen says the setting is on

  @BS-21 @FS-19
  Scenario: A connection is added and removed from the main screen
    Given the phone is on Wi-Fi
    When the person adds the connection "bench" from the main screen, and the desktop calls "messages" with what the app showed
    And the person leaves that screen and looks for the token in the app
    And the desktop posts "hello" as "bench"
    And the person removes "bench" from the main screen, refusing the app's question once and then confirming it
    And the desktop calls "messages" again as "bench"
    Then the app showed the phone's Wi-Fi address with the token, and the first call is answered
    And the token is shown nowhere in the app
    And "bench" stayed when the question was refused, and is gone from the main screen once removed
    And the second call gets the status 401

  @BS-22 @FS-20
  Scenario: The app serves while it is not on screen
    Given serving was switched on with Wi-Fi off
    When Wi-Fi is switched on, and the notification is read 10 seconds later
    And the desktop posts as "desk" over Wi-Fi after the phone has been unplugged with its screen off for 30 minutes
    And again with another app in front
    And again a minute after the phone is restarted and unlocked
    And once more after serving is switched off
    Then the notification named the phone's Wi-Fi address once Wi-Fi was on
    And each of the first three posts is answered within 5 seconds, the notification saying panorama serves at its address
    And the last post is not answered

  @BS-23 @FS-21
  Scenario: A conversation's Messages screen shows its entries in order
    Given the desktop posted a text and an image as "desk"
    When the person sends a text, a photo and a spoken entry, and erases the text
    And the person opens "desk"'s Messages screen
    Then it shows six entries in the order of their numbers, the connection's and the person's told apart, each with its time
    And the image and the photo are pictures, the image opening full screen when touched
    And the texts and the spoken entry are in boxes with rounded corners, and the pictures have square corners
    And on "desk"'s conversation's screen, "Messages" is the same width and height as "Listen"
    And the spoken entry is its transcript, marked as spoken, and the person's text is shown as erased

  @BS-24 @FS-22
  Scenario: The person sends a photo by touching the camera's picture
    Given the phone's camera saves locations, and "desk"'s conversation's screen is open
    When the person touches the camera's picture holding the phone sideways
    And the desktop reads the conversation and fetches the photo's artifact
    Then the conversation gained one photo, with no question asked before it was sent
    And the fetched file is a JPEG whose metadata asks for no rotation and holds no GPS field
    And it is upright when shown with its metadata ignored, and so is the read's image block

  @BS-25 @FS-23
  Scenario: The person speaks, and the transcript is sent
    Given the phone is in airplane mode, reached over USB
    When the person touches "Listen", says "the red cable goes to port two" and is silent
    And touches "Listen" again and says nothing for fifteen seconds
    Then "desk"'s conversation gained one entry, of kind "voice"
    And its text is that sentence, allowing for case, punctuation and numbers written as digits

  @BS-26 @FS-24
  Scenario: The person sends a text, first if they choose
    Given "desk" has posted nothing
    When the person types "hello from the phone" in "desk"'s Messages screen and sends it
    Then the desktop reads it from the conversation, numbered 1, of kind "text", from "person"

  @BS-27 @FS-25
  Scenario Outline: A connection's post is read aloud
    When the desktop posts <post> as "desk", <with>
    Then <heard>

    Examples:
      | post                          | with                                     | heard                                         |
      | "first"                       | the conversation's screen open                 | the phone says "first"                        |
      | "second"                      | the screen off                           | the phone says "second"                       |
      | "third" with "speak" false    | the conversation's screen open                 | the phone says nothing                        |
      | "fourth"                      | "Mute" on                                | the phone says nothing                        |
      | a text of 200 words           | the person touching the lower part meanwhile | the reading stops when it is touched     |

  @BS-28 @FS-26
  Scenario: A post that arrives off screen is notified
    Given another app is in front
    When the desktop posts "look at this" as "desk", and the person touches the notification
    Then the notification named "desk" and showed "look at this"
    And touching it opened "desk"'s conversation's screen, showing "look at this" below

  @BS-29 @FS-27
  Scenario: The person erases an entry on the phone
    Given the person sent the text "secret" from "desk"'s Messages screen
    When the person holds that entry and chooses "Erase"
    Then the app asks nothing more
    And the desktop reads that number with "erased" true and no text
    And the Messages screen shows the entry as erased

  @BS-30 @FS-28
  Scenario: No connection turns the camera or the microphone on
    When part 1's suite is run against the phone with the main screen in front, and again with the screen off
    Then Android's privacy dashboard shows no use of the camera or the microphone by panorama since the runs began

  @BS-31 @FS-29
  Scenario: A refused permission stops only what needs it
    Given the camera's and the microphone's permissions are refused in Android's settings
    When the person opens "desk"'s conversation's screen and touches the camera's part, "Listen" and "Keep listening"
    And sends a text from the Messages screen, and the desktop posts as "desk"
    Then each says what is not allowed and how to allow it
    And the app stays open, and both the text and the post are added to the conversation

  @BS-33 @FS-31
  Scenario: The main screen lists the connections, marking what has not been seen
    Given "bench" is added beside "desk", and neither conversation is open
    When the desktop posts "one" and "two" as "bench", and the person reads the main screen
    And the person opens "bench"'s conversation and goes back
    And the desktop posts "three" as "desk", and the person reads the main screen again
    Then "bench" was listed first, marked 2, showing "two"
    And its mark was gone once its conversation had been opened
    And then "desk" was listed first, marked 1, showing "three"

  @BS-34 @FS-32
  Scenario: "Keep listening" sends what is said, each time the person stops
    Given the phone is in airplane mode, reached over USB, and "desk"'s conversation's screen is open
    When the person switches "Keep listening" on, says "first part", is silent for five seconds, says "second part" and is silent for five seconds
    And the desktop posts "read this" as "desk", and the phone reads it aloud
    And the person switches "Keep listening" off and says "third part"
    Then "desk"'s conversation gained from the person exactly two entries of kind "voice", "first part" then "second part", allowing for case and punctuation
    And no entry holds "read this" or "third part"

  @BS-35 @FS-33
  Scenario: A conversation's screen shows the connection's latest post
    Given "desk"'s conversation's screen is open
    When the desktop posts "one" as "desk", then an image, then "two", then a second image
    And the person touches the X at the second image's top left
    And the person sends a text from the Messages screen and goes back
    Then the lower part showed "one", then the first image with "one" under it, then the first image with "two" under it
    And "two" was read aloud
    And then the second image with "two" under it
    And once the X was touched, "two" alone, which stayed after the person's text

  @BS-36 @FS-34
  Scenario: Each screen goes back by an arrow at its top left
    When the person opens "desk"'s conversation's screen from the main screen, then its Messages screen
    And touches the arrow at the top left twice
    And opens "Add connection" and touches its arrow, then the settings and touches their arrow
    Then each screen showed the arrow at its top left
    And the arrows led from Messages to the conversation's screen, from it to the main screen, and from "Add connection" and the settings to the main screen

  @BS-37 @FS-35
  Scenario: panorama's icon is drome's terracotta
    When a screenshot is taken of Android's launcher showing panorama's icon
    Then the icon's background is "#D45929", within 8 of each channel

  @BS-38 @FS-36
  Scenario: panorama's settings lead to Android's settings for it
    When the person touches "Settings" on the main screen, then "Permissions and notifications"
    Then Android's page for panorama opens, showing its permissions

  @BS-39 @FS-37
  Scenario: The main screen is titled as drome is
    When the person opens the app, and its title is set beside drome's title image
    Then the title is panorama's icon, then PANORAMA in capitals, in drome's terracotta #D45929
    And its face is of the same design as drome's title

  @BS-40 @FS-38
  Scenario: A link in a post is shown as a link, and not read aloud
    Given "desk"'s conversation's screen is open
    When the desktop posts "Earplugs: https://example.com/earplugs.jpg have a look" as "desk", then "https://example.com/earplugs.jpg" alone
    And the person touches the link in the lower part, goes back, opens the Messages screen and touches the link in the first of the two
    Then "Earplugs: have a look" was read aloud without the address, and nothing was read for the second
    And both texts were shown as posted, the address as a link
    And each touch opened "https://example.com/earplugs.jpg" in the phone's browser

  @BS-41 @FS-39
  Scenario: "Keep listening" goes on listening while another app is in front
    Given the phone is in airplane mode, reached over USB, and "desk"'s conversation's screen is open
    When the person switches "Keep listening" on, the desktop posts "Look: https://example.com" as "desk", and the person touches the link
    And with the browser in front the person says "first part" and is silent for five seconds
    And on Android's home screen the person says "second part" and is silent for five seconds
    And the person reads the notification shade, goes back to "desk"'s conversation's screen and reads the switch
    And on the home screen again the person touches the shade's "Stop" and says "third part"
    And the person switches "Keep listening" on again, goes to the home screen, turns the phone's screen off and on, and says "fourth part"
    And the person switches "Keep listening" on again, goes to the home screen, is silent for a minute and a half, and says "fifth part"
    Then "desk"'s conversation gained from the person exactly two entries of kind "voice", "first part" then "second part", allowing for case and punctuation
    And the shade named "desk" with a "Stop" that could be touched without expanding anything while it listened, and the switch was on when the screen was come back to
    And "panorama stopped listening" was heard within the minute and a half
    And no entry holds "third part", "fourth part" or "fifth part"

  @BS-42 @FS-40
  Scenario: A picture shared to panorama is sent to a conversation
    Given "bench" is added beside "desk", "desk"'s conversation's screen is open with "Keep listening" on, and the person goes to Android's home screen
    When the person takes a screenshot and shares it to panorama
    And touches the notification shade's "Stop" and shares the same screenshot again
    And opens "bench"'s conversation's screen, goes to the home screen and shares it a third time
    And removes "bench" and shares it a fourth time, choosing "desk"
    And the desktop reads both conversations and fetches the photos' artifacts
    Then the first two shares asked nothing and went to "desk", and the third asked nothing and went to "bench"
    And the fourth asked which connection, titled "Touch a connection to send the picture", and went to "desk"
    And after each share the app shared from was in front again, and the phone named the connection
    And each photo is a JPEG whose metadata asks for no rotation and holds no GPS field, showing the home screen upright

  @BS-44 @FS-43
  Scenario: drome installs the phone's panorama in one step
    Given the connection "drome" is added on the phone, its token in a Secret of a drome built from the commit "tools/drome.pin" names, and "drome"'s conversation's screen is open
    When the owner runs "drome install" on that drome with the phone's endpoint on port 8770 and that Secret as its credential, and nothing else
    And runs "drome calls" and "drome skill get panorama"
    And calls "panorama.post" through drome with the text "Hello from drome"
    And the person types "hello drome" on the Messages screen, and the owner calls "panorama.messages" through drome
    Then the install's answer names the Tool "panorama", "messages" of class "reads", "post" of class "acts" with the risk class "message-person", and the skill "panorama"
    And "drome calls" lists "panorama.messages" and "panorama.post"
    And the skill drome gives is byte for byte the file "specs/drome/skills/panorama/SKILL.md"
    And the phone showed "Hello from drome" in "drome"'s conversation and read it aloud
    And the answer of "panorama.messages" holds "Hello from drome" from "drome" and "hello drome" from "person"
```

## Coverage

| Requirement | Scenarios |
|---|---|
| FS-1 | BS-1 |
| FS-2 | BS-2 |
| FS-3 | BS-3 |
| FS-4 | BS-4 |
| FS-5 | BS-5 |
| FS-6 | BS-6 |
| FS-7 | BS-7 |
| FS-8 | BS-8 |
| FS-9 | BS-9 |
| FS-10 | BS-10 |
| FS-11 | BS-11, BS-17 |
| FS-12 | BS-12 |
| FS-13 | BS-13, BS-18 |
| FS-14 | BS-14 |
| FS-15 | BS-15 |
| FS-16 | BS-16 |
| FS-17 | BS-19 |
| FS-18 | BS-20 |
| FS-19 | BS-21 |
| FS-20 | BS-22 |
| FS-21 | BS-23 |
| FS-22 | BS-24 |
| FS-23 | BS-25 |
| FS-24 | BS-26 |
| FS-25 | BS-27 |
| FS-26 | BS-28 |
| FS-27 | BS-29 |
| FS-28 | BS-30 |
| FS-29 | BS-31 |
| FS-30 | BS-32 |
| FS-31 | BS-33 |
| FS-32 | BS-34 |
| FS-33 | BS-35 |
| FS-34 | BS-36 |
| FS-35 | BS-37 |
| FS-36 | BS-38 |
| FS-37 | BS-39 |
| FS-38 | BS-40 |
| FS-39 | BS-41 |
| FS-40 | BS-42 |
| FS-41 | BS-43 |
| FS-42 | BS-43 |
| FS-43 | BS-44 |
