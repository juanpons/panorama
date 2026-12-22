"""What a connection reads: BS-4, BS-7, BS-8, BS-10, BS-11, BS-14, BS-15 and BS-17 (FS-4, FS-7,
FS-8, FS-10, FS-11, FS-14, FS-15).

- **"Reads from n" and "reads after n"** are one call of `messages` with `after` n. The answer
  is kept as the scenario's read, and "she" in a Then is the connection who made it. A Then about
  what was given needs the read to be a result that is no error.
- **"Fetches"** is `GET /artifacts/<hex>` with the connection's token. "The artifact the entry
  names" is read from the one entry the read gave. "The photo's artifact" and "both artifacts"
  are asked for by the digest of the bytes the scenario sent, since an erased entry names none:
  the PNG the connection sent, and the photo the person added.
- **"With a time"** is an `at` that is a text that is not empty, or a number: the specs give
  the member and not its form.
- **"With erased true and no text or image"** is `erased: true` and neither member, or each
  as null.
"""
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from behave import then, when  # noqa: E402

from support import calls  # noqa: E402
from support import mcp  # noqa: E402
from support import person as person_side  # noqa: E402
from support import types  # noqa: E402,F401


def reads(w, connection, after):
    got = calls.read(w, connection, after)
    w.notes.setdefault("reads", {})[connection] = got
    w.note(read=got, reader=connection)
    return got


def given_to(w, connection=None):
    """The entries of the scenario's read, or of the read `connection` made."""
    got = w.noted("reads").get(connection) if connection else w.noted("read")
    assert got is not None, f"{connection} made no read before this step"
    who = connection or w.noted("reader")
    found = mcp.entries_of(mcp.good(got, f"the read of {who}"), f"the read of {who}")
    assert all(isinstance(e, dict) for e in found), f"the read of {who} gives {json.dumps(found)[:400]}, not entries"
    return found


def fetched(w, connection, kept, what):
    status, body = calls.fetch(w, connection, kept["digest"])
    w.notes.setdefault("fetches", []).append({"status": status, "body": body, "data": kept["data"], "what": what})
    w.status("fetch", status)


# --- When


@when('"{connection:Name}" reads after {n:d}')
def reads_after(context, connection, n):
    reads(context.world, connection, n)


@when('"{a:Name}" and "{b:Name}" each read from {n:d}')
def each_read(context, a, b, n):
    w = context.world
    for connection in (a, b):
        reads(w, connection, n)


@when('the person\'s side reads "{connection:Name}"\'s conversation, and "{reader:Name}" reads from {n:d}')
def person_and_connection_read(context, connection, reader, n):
    w = context.world
    w.note(person_read=person_side.conversation(w.person(), connection))
    reads(w, reader, n)


@when('"{connection:Name}" reads from {n:d}, and fetches the artifact the entry names')
def reads_and_fetches_named(context, connection, n):
    w = context.world
    reads(w, connection, n)
    found = given_to(w)
    assert len(found) == 1, f"the read gave {len(found)} entries, not the one the person added: {json.dumps(found)[:500]}"
    image = found[0].get("image") if isinstance(found[0], dict) else None
    artifact = image.get("artifact") if isinstance(image, dict) else None
    assert isinstance(artifact, str) and artifact.startswith("sha256:"), (
        f"the entry names no artifact to fetch: {json.dumps(found[0])[:500]}")
    photo = w.noted("photo")
    fetched(w, connection, dict(photo, digest=artifact[len("sha256:"):]), "the artifact the entry names")


@when('"{connection:Name}" reads from {n:d}, and fetches the photo\'s artifact')
def reads_and_fetches_photo(context, connection, n):
    w = context.world
    reads(w, connection, n)
    fetched(w, connection, w.noted("photo"), "the photo's artifact")


@when('"{connection:Name}" reads from {n:d}, and fetches both artifacts')
def reads_and_fetches_both(context, connection, n):
    w = context.world
    reads(w, connection, n)
    fetched(w, connection, w.noted("png"), "the PNG's artifact")
    fetched(w, connection, w.noted("photo"), "the photo's artifact")


# --- Then: what a connection is given


def texts_numbered(w, connection, wanted):
    found = given_to(w, connection)
    got = [(e.get("text"), e.get("seq")) for e in found if isinstance(e, dict)]
    assert got == wanted and len(found) == len(wanted), (
        f"{connection} is given {json.dumps(found)[:600]}, not {' and '.join(f'{t!r} numbered {n}' for t, n in wanted)} alone")


@then('"{connection:Name}" is given "{x:Text}" and "{y:Text}", numbered {i:d} and {j:d}')
def given_two(context, connection, x, y, i, j):
    texts_numbered(context.world, connection, [(x, i), (y, j)])


@then('"{connection:Name}" is given "{x:Text}" alone, numbered {i:d}')
def given_alone(context, connection, x, i):
    texts_numbered(context.world, connection, [(x, i)])


def entry_problems(entry, who, kind, text):
    problems = []
    if entry.get("from") != who:
        problems.append(f"it is from {entry.get('from')!r}, not {who!r}")
    if entry.get("kind") != kind:
        problems.append(f"its kind is {entry.get('kind')!r}, not {kind!r}")
    at = entry.get("at")
    if isinstance(at, bool) or not ((isinstance(at, str) and at.strip()) or isinstance(at, (int, float))):
        problems.append(f"its time, `at`, is {at!r}")
    if entry.get("text") != text:
        problems.append(f"its text is {entry.get('text')!r}, not {text!r}")
    return problems


def given_entry(context, n, who, kind, text):
    w = context.world
    found = given_to(w)
    numbers = [e.get("seq") for e in found if isinstance(e, dict)]
    assert numbers == sorted(numbers) and min(numbers or [1]) > 0, f"the read gives the numbers {numbers}, not in order"
    entry = calls.by_seq(found, n, "the read")
    problems = entry_problems(entry, who, kind, text)
    assert not problems, f"the entry {n}: " + "; ".join(problems) + f"; it is {json.dumps(entry)[:400]}"


@then('she is given {n:d}, from "{who:Name}", of kind "{kind:Name}", with a time and the text "{text:Text}"')
def she_is_given_entry(context, n, who, kind, text):
    given_entry(context, n, who, kind, text)


@then('{n:d}, from "{who:Name}", of kind "{kind:Name}", with a time and the text "{text:Text}"')
def and_entry(context, n, who, kind, text):
    given_entry(context, n, who, kind, text)


@then('"{connection:Name}" reads one entry, of kind "{kind:Name}", with the text "{text:Text}"')
def reads_one_entry(context, connection, kind, text):
    w = context.world
    reads(w, connection, 0)
    found = given_to(w)
    ok = len(found) == 1 and isinstance(found[0], dict) and found[0].get("kind") == kind and found[0].get("text") == text
    assert ok, f"{connection} reads {json.dumps(found)[:600]}, not one entry of kind {kind} with the text {text!r}"
    held = sorted(k for k in found[0] if k in ("audio", "sound"))
    assert not held, f"the {kind} entry holds {held}: {json.dumps(found[0])[:400]}"


# --- BS-7


@then('the person\'s side gives "{field:Name}" true for {a:d} and false for {b:d}')
def person_gives_field(context, field, a, b):
    found = context.world.noted("person_read")
    got = {n: calls.by_seq(found, n, "the person's side").get(field) for n in (a, b)}
    assert got == {a: True, b: False}, f"the person's side gives {field} as {got}, not true for {a} and false for {b}"


@then('"{connection:Name}"\'s read gives no "{field:Name}"')
def read_gives_no(context, connection, field):
    found = given_to(context.world, connection)
    assert found, f"{connection}'s read gave no entries"
    holding = [e.get("seq") for e in found if isinstance(e, dict) and field in e]
    assert not holding, f"{connection}'s read gives {field} in the entries {holding}: {json.dumps(found)[:500]}"


# --- BS-14


@then('she is given {n:d} with its text, and {a:d} and {b:d} with "erased" true and no text or image')
def given_erased(context, n, a, b):
    w = context.world
    found = given_to(w)
    numbers = [e.get("seq") for e in found if isinstance(e, dict)]
    problems = [] if numbers == sorted({n, a, b}) else [f"the read gives the numbers {numbers}, not {sorted({n, a, b})}"]
    added = w.noted("added")
    for e in found:
        if not isinstance(e, dict):
            continue
        if e.get("seq") == n and (e.get("text") != added[n]["text"] or e.get("erased")):
            problems.append(f"{n} is given as {json.dumps(e)[:300]}, not with its text {added[n]['text']!r}")
        if e.get("seq") in (a, b) and (e.get("erased") is not True or e.get("text") is not None
                                       or e.get("image") is not None):
            problems.append(f"{e.get('seq')} is given as {json.dumps(e)[:300]}, not erased with no text or image")
    assert not problems, "; ".join(problems)


# --- BS-15


@then('she is given the three entries, numbered {a:d} to {b:d}')
def given_three(context, a, b):
    w = context.world
    found = given_to(w)
    numbers = [e.get("seq") for e in found if isinstance(e, dict)]
    assert numbers == list(range(a, b + 1)) and len(found) == 3, (
        f"the read gives {len(found)} entries numbered {numbers}, not three numbered {a} to {b}")
    text, png, photo = found
    problems = [] if text.get("text") == w.noted("kept_text") else [
        f"{a} holds the text {text.get('text')!r}, not {w.noted('kept_text')!r}"]
    for entry, kept, what in ((png, w.noted("png"), "the PNG"), (photo, w.noted("photo"), "the photo")):
        problems += [f"{entry.get('seq')}, {what}: {p}" for p in
                     mcp.named_problems(entry.get("image"), kept["digest"], len(kept["data"]))]
    if photo.get("kind") != "photo" or photo.get("from") != "person":
        problems.append(f"{photo.get('seq')} is of kind {photo.get('kind')!r} from {photo.get('from')!r}, not a photo from the person")
    assert not problems, "; ".join(problems)
