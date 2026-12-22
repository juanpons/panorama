"""What the person does, through the person's side: BS-4, BS-8, BS-10, BS-11, BS-13, BS-14 and
BS-17 (FS-4, FS-8, FS-10, FS-11, FS-13, FS-14; FUNCTIONAL-SPECS.md, "The person's side, with no
phone").

- **"The person added"** is a request that must be taken, answered with the entry's number:
  a text or a transcript by `POST …/entries` with the kind `text` or `voice`, a photo by `POST
  …/photos` with the picture as its body and the content type `image/jpeg`.
- **The photos** are the test's own (support/images.py): "a JPEG of w by h pixels" is that
  size; "a photo" is noise; "n photos" are each one plain colour.
- **"An entry carrying a field audio"** is a request for a `voice` entry with a transcript
  and, beside it, `audio`: a few bytes in base64. Its status is the scenario's "second request".
- **"Erases"** is `POST …/entries/<seq>/erase`, which must be taken, in the conversation the
  scenario's photo was added to.
"""
import base64
import os
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from behave import given, when  # noqa: E402

from support import images  # noqa: E402
from support import person as person_side  # noqa: E402
from support import types  # noqa: E402,F401


@given('the person added the text "{text:Text}" to "{connection:Name}"\'s conversation')
def added_text(context, text, connection):
    person_side.add_text(context.world, connection, text)


@given('the person added the text "{text:Text}" and the transcript "{spoken:Text}" to "{connection:Name}"\'s conversation')
def added_text_and_transcript(context, text, spoken, connection):
    w = context.world
    person_side.add_text(w, connection, text)
    person_side.add_text(w, connection, spoken, kind="voice")


@given('the person added the texts "{a:Text}" and "{b:Text}" and a photo to "{connection:Name}"\'s conversation')
def added_texts_and_photo(context, a, b, connection):
    w = context.world
    person_side.add_text(w, connection, a)
    person_side.add_text(w, connection, b)
    person_side.add_photo(w, connection, images.photo())


@given('the person added a JPEG of {width:d} by {height:d} pixels to "{connection:Name}"\'s conversation')
def added_jpeg(context, width, height, connection):
    person_side.add_photo(context.world, connection, images.jpeg(width, height))


@given('the person added {n:d} photos to "{connection:Name}"\'s conversation')
def added_photos(context, n, connection):
    w = context.world
    assert n <= len(images.COLOURS), f"the test has {len(images.COLOURS)} colours to tell photos by, not {n}"
    for i in range(n):
        person_side.add_photo(w, connection, images.plain(i), colour=images.COLOURS[i])


@given('the person added a photo to "{connection:Name}"\'s conversation')
def added_photo(context, connection):
    person_side.add_photo(context.world, connection, images.photo())


@when('the person\'s side is sent the transcript "{spoken:Text}" for "{connection:Name}"\'s conversation, and then an entry '
      'carrying a field "{field:Name}"')
def sent_transcript_then_field(context, spoken, connection, field):
    w = context.world
    person_side.add_text(w, connection, spoken, kind="voice")
    sound = base64.b64encode(os.urandom(64)).decode("ascii")
    status, _ = w.person().add(connection, "voice", "not to be kept", **{field: sound})
    w.status("second request", status)


@when('the person erases the entries {a:d} and {b:d}')
def erases(context, a, b):
    w = context.world
    connection = w.noted("photo")["connection"]
    for seq in (a, b):
        got = person_side.good(w.person().erase(connection, seq), f"the erasure of the entry {seq}")
        assert got.get("erased") is True, f"the erasure of the entry {seq} was answered {got!r}"
