"""What a connection posts: BS-3 to BS-7, BS-12 and BS-15 (FS-4 to FS-7, FS-12, FS-15).

- **"Posted"**, in a Given, is a call of `post` that must be taken, with a number. **"Posts"**,
  in a When, is the call whatever it is answered, kept as the scenario's post for the Then.
- **"The PNG"** is the one the connection sent as an artifact in the scenario's Given
  (steps/artifacts.py), named as `{"artifact": "sha256:<hex>", "bytes": <n>}`.
- **"A text of n bytes"** is n bytes of UTF-8 in two-byte characters, with one of one byte
  where n is odd: a limit counted in characters would take a text the specs refuse.
- **"Is refused"** is the tool's error of that word, as "Starting the service" writes one.
  "Naming 65537 and 65536" is both numbers, whole, in the result's text or its structured
  content, with or without a separator of thousands.
- **BS-5**: the connection's posts are made one after the other while the person's entries are
  added one after the other, at once; the connection's middle post carries an idempotency key and is
  sent again with it right after it was answered, while both still add. "The conversation holds 100
  entries numbered 1 to 100, none repeated" also holds each text once, under the number its
  post or its request was answered, each side's numbers rising in the order it added them.
- **"The conversation holds"** reads the connection's conversation from 0 (support/calls.py, conversation).
"""
import json
import re
import sys
import threading
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from behave import given, then, when  # noqa: E402

from support import calls  # noqa: E402
from support import images  # noqa: E402
from support import mcp  # noqa: E402
from support import person as person_side  # noqa: E402
from support import types  # noqa: E402,F401
from support import web  # noqa: E402

STORM_WAIT = 600


def bytes_of_text(n):
    return "é" * (n // 2) + "x" * (n % 2)


def keep_post(w, got):
    w.note(post=got)


# --- Given: posts that must be taken


@given('"{connection:Name}" posted "{text:Text}"')
def posted_one(context, connection, text):
    calls.posted(context.world, connection, {"text": text})


@given('"{a:Name}" posted "{x:Text}", and "{b:Name}" posted "{y:Text}"')
def posted_each(context, a, x, b, y):
    w = context.world
    calls.posted(w, a, {"text": x})
    calls.posted(w, b, {"text": y})


@given('"{connection:Name}" posted "{x:Text}", and "{y:Text}" with "speak" false')
def posted_one_silent(context, connection, x, y):
    w = context.world
    calls.posted(w, connection, {"text": x})
    calls.posted(w, connection, {"text": y, "speak": False})


@given('"{connection:Name}" posted the text "{text:Text}" and a PNG she sent')
def posted_text_and_png(context, connection, text):
    """Two entries: the text, and the PNG with no text."""
    w = context.world
    data = images.png()
    named = calls.sent(w, connection, data)
    w.note(png={"data": data, "digest": web.sha256(data), "named": named, "connection": connection}, kept_text=text)
    calls.posted(w, connection, {"text": text})
    calls.posted(w, connection, {"image": named})


@given('"{connection:Name}" posted the text "{text:Text}" and a PNG she sent, and the person added a photo to her conversation')
def posted_text_png_and_photo(context, connection, text):
    """Three entries: the text, the PNG with no text, and the person's photo."""
    w = context.world
    data = images.png()
    named = calls.sent(w, connection, data)
    w.note(png={"data": data, "digest": web.sha256(data), "named": named, "connection": connection}, kept_text=text)
    calls.posted(w, connection, {"text": text})
    calls.posted(w, connection, {"image": named})
    person_side.add_photo(w, connection, images.photo())


# --- When: one post, whatever it is answered


@when('"{connection:Name}" posts the text "{text:Text}"')
def posts_text(context, connection, text):
    w = context.world
    keep_post(w, calls.post(w, connection, {"text": text}))


@when('"{connection:Name}" posts the PNG with no text')
def posts_png(context, connection):
    w = context.world
    keep_post(w, calls.post(w, connection, {"image": w.noted("png")["named"]}))


@when('"{connection:Name}" posts the text "{text:Text}" with the PNG')
def posts_text_with_png(context, connection, text):
    w = context.world
    keep_post(w, calls.post(w, connection, {"text": text, "image": w.noted("png")["named"]}))


@when('"{connection:Name}" posts neither a text nor an image')
def posts_nothing(context, connection):
    w = context.world
    keep_post(w, calls.post(w, connection, {}))


@when('"{connection:Name}" posts a text of {n:d} bytes')
def posts_bytes(context, connection, n):
    w = context.world
    text = bytes_of_text(n)
    assert len(text.encode("utf-8")) == n
    keep_post(w, calls.post(w, connection, {"text": text}))


# --- Then: the post


@then('the post is numbered {n:d}')
def post_numbered(context, n):
    got = context.world.noted("post")
    seq = calls.seq_of(got, "the post")
    assert seq == n, f"the post is numbered {seq}, not {n}"


def refused(context, word):
    got = context.world.noted("post")
    problems = mcp.refusal_problems(got, word)
    assert not problems, f"the post is not refused {word}: " + "; ".join(problems)
    return got


@then('the post is refused "{word:Name}"')
def post_refused(context, word):
    refused(context, word)


@then('the post is refused "{word:Name}", naming {a:d} and {b:d}')
def post_refused_naming(context, word, a, b):
    result = refused(context, word)["result"]
    said = (" ".join(mcp.text_blocks(result)) + " " + json.dumps(mcp.structured(result))).replace(",", "")
    said = re.sub(r"(?<=\d)[   ](?=\d{3}\b)", "", said)
    missing = [n for n in (a, b) if not re.search(rf"(?<!\d){n}(?!\d)", said)]
    assert not missing, f"the refusal does not name {missing}: its text and structured content are {said[:600]!r}"


# --- Then: the conversation


@then('"{connection:Name}"\'s conversation holds {n:d} entry')
def conversation_holds_one(context, connection, n):
    found = calls.conversation(context.world, connection)
    assert len(found) == n, f"{connection}'s conversation holds {len(found)} entries, not {n}: {json.dumps(found)[:500]}"


@then('"{connection:Name}"\'s conversation holds no entries')
def conversation_holds_none(context, connection):
    found = calls.conversation(context.world, connection)
    assert not found, f"{connection}'s conversation holds {len(found)} entries, not none: {json.dumps(found)[:500]}"


# --- BS-5


@when('"{connection:Name}" posts {n:d} texts while the person adds {m:d} to her conversation, and "{again:Name}" sends one of '
      'hers twice with one idempotency key')
def posts_while_person_adds(context, connection, n, m, again):
    w = context.world
    assert again == connection, f"the scenario's post sent twice is {connection}'s, not {again}'s"
    person = w.person()            # the person's token is made before either side starts
    w.connection(connection)
    mine = [f"{connection} says {i + 1} of {n}" for i in range(n)]
    theirs = [f"the person says {i + 1} of {m}" for i in range(m)]
    key = f"bs-5-{web.sha256(repr((mine, theirs)).encode())[:24]}"
    storm = {"posted": [], "added": [], "twice": [], "problems": []}

    def posts():
        try:
            for i, text in enumerate(mine):
                if i == n // 2:
                    first = calls.posted(w, connection, {"text": text}, key=key)
                    second = calls.posted(w, connection, {"text": text}, key=key)
                    storm["twice"] = [first, second]
                    storm["posted"].append((text, first))
                else:
                    storm["posted"].append((text, calls.posted(w, connection, {"text": text})))
        except Exception as e:
            storm["problems"].append(f"{connection}'s posts stopped after {len(storm['posted'])}: {e}")

    def adds():
        try:
            for text in theirs:
                seq = person_side.added(person.add(connection, "text", text), f"the person's entry {text!r}")
                storm["added"].append((text, seq))
        except Exception as e:
            storm["problems"].append(f"the person's entries stopped after {len(storm['added'])}: {e}")

    sides = [threading.Thread(target=f, daemon=True) for f in (posts, adds)]
    for t in sides:
        t.start()
    for t in sides:
        t.join(STORM_WAIT)
    assert not any(t.is_alive() for t in sides), f"the posts and the person's entries had not ended after {STORM_WAIT} s"
    assert not storm["problems"], "; ".join(storm["problems"])
    w.note(storm=storm)


@then('"{connection:Name}"\'s conversation holds {n:d} entries numbered {a:d} to {b:d}, none repeated')
def conversation_holds_numbered(context, connection, n, a, b):
    w = context.world
    storm = w.noted("storm")
    found = calls.conversation(w, connection)
    numbers = [e.get("seq") for e in found]
    problems = []
    if numbers != list(range(a, b + 1)) or len(found) != n:
        problems.append(f"it holds {len(found)} entries numbered {numbers}")
    held = {}
    for e in found:
        held.setdefault(e.get("text"), []).append(e.get("seq"))
    for side in ("posted", "added"):
        answered = [seq for _, seq in storm[side]]
        if answered != sorted(answered) or len(set(answered)) != len(answered):
            problems.append(f"the numbers answered as it was {side} do not rise: {answered}")
        for text, seq in storm[side]:
            if held.get(text) != [seq]:
                problems.append(f"{text!r} was answered the number {seq}, and the conversation holds it at {held.get(text)}")
    assert not problems, f"{connection}'s conversation: " + "; ".join(problems[:8])


@then('the post sent twice answered the same number both times')
def twice_same_number(context):
    twice = context.world.noted("storm")["twice"]
    assert len(twice) == 2 and twice[0] == twice[1], f"the post sent twice with one key answered the numbers {twice}"
