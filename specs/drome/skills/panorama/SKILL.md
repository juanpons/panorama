---
name: panorama
description: Talk with the person holding a phone through panorama, the phone app that shows and reads aloud what you post and sends you their texts, what they say and their photos. Use when the person wants to be reached on their phone, or when a task needs them to look at something, say something or send a photo, through drome's calls or with panorama's own post and messages. Posts texts and web page addresses, posts pictures only through drome, follows the conversation with messages and wait, and prints every entry exchanged so whoever watches the session sees the conversation as the phone shows it.
---

# Talking with a person through panorama

panorama is an app on a person's phone. To you it is an MCP server with two tools: **`post`**
shows the person a text, an image or both, and reads the text aloud; **`messages`** reads what
is in your conversation with them: their texts, what they said (as text recognised on the
phone, kind `voice`) and their photos, and what you posted. You have one conversation, named as
your connection is, and its entries are numbered from 1 in the order they were added, whoever
added them.

You cannot turn on their camera or their microphone, and panorama never calls you. The person
sends when they choose: ask in a post, then wait with `messages`.

## Two ways to reach it

- **Through drome.** drome's `calls` lists what you may call, such as `panorama.post` and
  `panorama.messages` (the Tool may be installed under another name: use the references `calls`
  gives). Make each with drome's `call`, `{"call": "panorama.post", "arguments": {...}}`. drome
  adds the connection's token, records the call, and carries pictures both ways.
- **Directly**, when your session has panorama's own tools: call `post` and `messages` as they
  are.

## Posting

- Keep a text short and plain: it is read aloud, and the person may have their hands and eyes
  on something else. Ask one thing at a time.
- `speak: false` shows a text without reading it aloud, for something long the person reads
  later.
- **To show something from the web, post the address of the web page that shows it**, as
  `https://...` in the text. The phone shows it as a link the person touches to open in their
  browser, and leaves it out of the reading. panorama fetches nothing itself.
- **A picture, through drome.** Post a picture drome holds, by naming it as `image`:
  `{"artifact": "sha256:<hex>", "bytes": <n>}`, a JPEG or a PNG. It may be a Dataset item, an
  artifact a node or a call made, or a photo the person sent. drome sends the bytes to the phone
  itself.
- **A picture, with panorama's tools alone: do not.** `post`'s `image` names bytes that must be
  `PUT` to the phone's artifact route first, which an MCP client cannot do with tools alone.
  Post the web page's address instead. Never post a picture file's address in place of the
  picture.

## Reading

- Keep the number of the last entry you were given, and read with `after` set to it, so that
  each entry reaches you once.
- To wait for the person, add `wait`, in seconds, 300 at most. With nothing new, the call
  answers no entries when the time is up: ask again, or post a reminder if the person may have
  missed the question.
- An entry has `seq`, `from` (`person`, or your connection's name for what you posted), `at`,
  `kind` (`text`, `voice` or `photo`), and its `text` or `image`.
- A `voice` entry is what the person said, recognised on the phone. It may be cut, misheard, or
  hold other voices near the phone. When it matters, say back what you understood.
- A photo's `image` names an artifact. With panorama's tools, the answer also shows the newest
  four photos. Through drome, read the photo with drome's `artifact` by the digest the answer
  gives.
- An entry with `erased: true` is one the person erased. Its text and picture are gone; do not
  ask for them again unless the person offers.

## Print the conversation

Whoever watches this session should see the conversation as the phone has it. After each `post`,
and for each entry a `messages` answer gives, print one line in your own reply:

- `[panorama] you: <text>` for what you posted, adding `(picture)` when it had an image;
- `[panorama] person: <text>` for a text the person typed;
- `[panorama] person said: <text>` for a `voice` entry;
- `[panorama] person sent a photo (<seq>)` for a photo, then what you see in it;
- `[panorama] person erased <seq>` for an erased entry.

Print every entry once, in the order of its number, including the ones you only waited for.
