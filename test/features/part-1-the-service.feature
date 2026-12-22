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
