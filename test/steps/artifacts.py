"""The artifact routes, and an image a connection posts: BS-6, BS-12, BS-13 and BS-18 (FS-12,
FS-13; drome's specs/TOOLS.md, T-11 and T-12).

- **"Sent a PNG as an artifact"** is `PUT <endpoint>/artifacts/<hex>` of a PNG of the test's
  own with the connection's token, which must be stored; it is the scenario's PNG. "Sends … and
  posts it" then calls `post` with it as `image` and nothing else, whatever that is answered.
- **"The digest of an artifact she never sent"** is the SHA-256 of bytes of the test's own that
  no one sent, named with their size. **"n bytes of text"** are n letters.
- **"A body to the address of another digest"** is a `PUT` to the address of the SHA-256 of
  bytes never sent, with other bytes as its body: the scenario's "second send". The `HEAD` for
  that address is the same connection's.
- **"Asks for … each with HEAD and with GET"**: four requests with that connection's token, for the
  digest of the other connection's PNG and for the digest of the photo the person added.
- **"An artifact of 32 MiB and one byte"** is that many bytes sent whole to the address of
  their own SHA-256 (support/web.py, put_whole): the scenario's "send".
- **"With a complaint naming the artifact's digest"** is the result's `_meta` holding
  `drome/complaint`, whose `artifact` is `sha256:<hex>` of the bytes sent (T-11).
"""
import json
import os
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from behave import given, then, when  # noqa: E402

from support import calls  # noqa: E402
from support import images  # noqa: E402
from support import mcp  # noqa: E402
from support import person as person_side  # noqa: E402
from support import types  # noqa: E402,F401
from support import web  # noqa: E402

MIB = 1 << 20


def send_png(w, connection):
    data = images.png()
    named = calls.sent(w, connection, data)
    w.note(png={"data": data, "digest": web.sha256(data), "named": named, "connection": connection})
    return named


@given('"{connection:Name}" sent a PNG as an artifact')
def sent_png(context, connection):
    send_png(context.world, connection)


# --- BS-12


@when('"{connection:Name}" sends a PNG as an artifact and posts it')
def sends_png_and_posts(context, connection):
    w = context.world
    named = send_png(w, connection)
    w.note(post=calls.post(w, connection, {"image": named}), poster=connection)


@when('"{connection:Name}" posts the digest of an artifact she never sent')
def posts_unsent(context, connection):
    w = context.world
    w.note(post=calls.post(w, connection, {"image": calls.named(os.urandom(256))}))


@when('"{connection:Name}" sends {n:d} bytes of text as an artifact and posts them')
def sends_text_and_posts(context, connection, n):
    w = context.world
    data = ("panorama is sent text where it takes a picture. " * (n // 40 + 1))[:n].encode("ascii")
    named = calls.sent(w, connection, data)
    w.note(not_image=named, post=calls.post(w, connection, {"image": named}))


@then('the post is numbered {n:d}, and the person\'s side gives the entry with its image')
def numbered_and_person_gives(context, n):
    w = context.world
    seq = calls.seq_of(w.noted("post"), "the post")
    assert seq == n, f"the post is numbered {seq}, not {n}"
    png = w.noted("png")
    found = person_side.conversation(w.person(), w.noted("poster"))
    entry = calls.by_seq(found, n, "the person's side")
    problems = mcp.named_problems(entry.get("image"), png["digest"], len(png["data"]))
    assert not problems, f"the person's side gives the entry {n} as {json.dumps(entry)[:400]}: " + "; ".join(problems)


@then('the post is refused "{word:Name}", with a complaint naming the artifact\'s digest')
def refused_with_complaint(context, word):
    w = context.world
    got = w.noted("post")
    problems = mcp.refusal_problems(got, word)
    assert not problems, f"the post is not refused {word}: " + "; ".join(problems)
    meta = got["result"].get("_meta") if isinstance(got["result"].get("_meta"), dict) else {}
    complaint = meta.get(mcp.COMPLAINT)
    wanted = w.noted("not_image")["artifact"]
    assert isinstance(complaint, dict) and complaint.get("artifact") == wanted, (
        f"the refusal's _meta holds {mcp.COMPLAINT} {complaint!r}, not a complaint whose artifact is {wanted}")


# --- BS-13


@when('"{connection:Name}" sends a body to the address of another digest')
def sends_to_another_address(context, connection):
    w = context.world
    address = web.sha256(os.urandom(256))
    status = calls.put(w, connection, os.urandom(256), digest=address)
    w.note(second_send={"connection": connection, "address": address, "status": status})


@when('"{connection:Name}" asks for "{owner:Name}"\'s PNG and for the photo, each with HEAD and with GET')
def asks_for_others(context, connection, owner):
    w = context.world
    png, photo = w.noted("png"), w.noted("photo")
    assert png["connection"] == owner and photo["connection"] == owner, (
        f"the scenario's PNG is {png['connection']}'s and its photo is in {photo['connection']}'s conversation, not {owner}'s")
    asked = []
    for what, kept in (("the PNG", png), ("the photo", photo)):
        for method in ("HEAD", "GET"):
            status, _ = calls.fetch(w, connection, kept["digest"], method)
            asked.append((f"{method} for {what}", status))
    w.note(asked={"connection": connection, "requests": asked})


@then('"{connection:Name}" reads her PNG back from its address')
def reads_png_back(context, connection):
    w = context.world
    png = w.noted("png")
    status, body = calls.fetch(w, connection, png["digest"])
    assert status == 200 and body == png["data"], (
        f"GET /artifacts/{png['digest'][:12]} by {connection} got the status {status} and {len(body)} bytes, not the "
        f"{len(png['data'])} bytes of the PNG")
    head, _ = calls.fetch(w, connection, png["digest"], "HEAD")
    assert head == 200, f"HEAD /artifacts/{png['digest'][:12]} by {connection} got the status {head}, not 200"


@then('her second send got the status {status:d}, and a HEAD for that address {head:d}')
def second_send_got(context, status, head):
    w = context.world
    s = w.noted("second_send")
    got, _ = calls.fetch(w, s["connection"], s["address"], "HEAD")
    assert (s["status"], got) == (status, head), (
        f"the send to the address of another digest got the status {s['status']}, and a HEAD for it {got}, not "
        f"{status} and {head}")


@then('each of "{connection:Name}"\'s four requests got the status {status:d}')
def four_requests_got(context, connection, status):
    asked = context.world.noted("asked")
    assert asked["connection"] == connection, f"the requests were {asked['connection']}'s, not {connection}'s"
    wrong = [f"{what} got {got}" for what, got in asked["requests"] if got != status]
    assert len(asked["requests"]) == 4 and not wrong, f"not each of {connection}'s requests got the status {status}: " + "; ".join(wrong)


# --- BS-18


@when('"{connection:Name}" sends an artifact of {n:d} MiB and one byte')
def sends_too_large(context, connection, n):
    w = context.world
    data = os.urandom(MIB) * n + b"\x01"
    address = web.sha256(data)
    w.note(large={"connection": connection, "address": address})
    w.status("send", web.put_whole(w.artifact_url(address), data, w.token(connection)))


@then('a HEAD for its address gets {status:d}')
def head_gets(context, status):
    w = context.world
    large = w.noted("large")
    got, _ = calls.fetch(w, large["connection"], large["address"], "HEAD")
    assert got == status, f"a HEAD for the address of the artifact that was refused gets {got}, not {status}"
