"""A photo in a connection's read: BS-11, BS-15 and BS-17 (FS-11, FS-15).

- **"The entry"** is the one entry the scenario's read gave. Its image names "the bytes added"
  when its `artifact` is `sha256:` and the SHA-256 of the bytes the test sent the person's side,
  its `bytes` their count, and its `mediaType` `image/jpeg`.
- **"The fetch answers those bytes"** is the status 200 and a body equal to them, byte for
  byte; "each fetch answers its bytes" is the same of each fetch the scenario made.
- **An image block** is a member of the result's `content` whose `type` is `image`, its `data`
  the picture in base64. Pillow opens it: "a JPEG of w by h pixels" is its format and its size,
  and its `mimeType` `image/jpeg`.
- **"Those of the entries a to b"**: each of the scenario's photos is one plain colour
  (support/images.py), and a block is an entry's when the colour at its middle is that entry's,
  within what a JPEG and a scaling move it. Each of those entries must have one block, and
  there must be no other; their order is not judged, the specs giving none.
"""
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from behave import then  # noqa: E402

from support import images  # noqa: E402
from support import mcp  # noqa: E402
from support import types  # noqa: E402,F401

JPEG = "image/jpeg"


def read_result(w):
    return mcp.good(w.noted("read"), f"the read of {w.noted('reader')}")


def entries(w):
    found = mcp.entries_of(read_result(w))
    assert all(isinstance(e, dict) for e in found), f"the read gives {json.dumps(found)[:400]}, not entries"
    return found


@then('the entry is of kind "{kind:Name}", its image naming the SHA-256 and the size of the bytes added')
def entry_names_bytes(context, kind):
    w = context.world
    found = entries(w)
    assert len(found) == 1, f"the read gave {len(found)} entries, not one"
    entry, photo = found[0], w.noted("photo")
    problems = [] if entry.get("kind") == kind else [f"its kind is {entry.get('kind')!r}, not {kind!r}"]
    problems += mcp.named_problems(entry.get("image"), photo["digest"], len(photo["data"]))
    if isinstance(entry.get("image"), dict) and entry["image"].get("mediaType") != JPEG:
        problems.append(f"its image's mediaType is {entry['image'].get('mediaType')!r}, not {JPEG}")
    assert not problems, "the entry: " + "; ".join(problems) + f"; it is {json.dumps(entry)[:400]}"


def fetch_problems(f):
    if f["status"] != 200:
        return [f"the fetch of {f['what']} got the status {f['status']}"]
    if f["body"] != f["data"]:
        return [f"the fetch of {f['what']} answered {len(f['body'])} bytes that are not the {len(f['data'])} sent"]
    return []


@then('the fetch answers those bytes')
def fetch_answers(context):
    fetches = context.world.noted("fetches")
    problems = fetch_problems(fetches[-1])
    assert not problems, "; ".join(problems)


@then('each fetch answers its bytes')
def each_fetch_answers(context):
    fetches = context.world.noted("fetches")
    problems = [p for f in fetches for p in fetch_problems(f)]
    assert len(fetches) == 2 and not problems, "; ".join(problems) or f"the scenario made {len(fetches)} fetches, not two"


@then('the read\'s content holds one image block, a JPEG of {width:d} by {height:d} pixels')
def one_image_block(context, width, height):
    blocks = mcp.image_blocks(read_result(context.world))
    assert len(blocks) == 1, f"the read's content holds {len(blocks)} image blocks, not one"
    kind, size, _, mime = images.opened(blocks[0])
    assert (kind, size, mime) == ("JPEG", (width, height), JPEG), (
        f"the image block is a {kind} of {size[0]} by {size[1]} pixels with the mimeType {mime!r}, not a JPEG of "
        f"{width} by {height} with {JPEG}")


@then('she is given {n:d} entries, each naming its artifact')
def given_entries_naming(context, n):
    w = context.world
    found = entries(w)
    photos = {p["seq"]: p for p in w.noted("photos")}
    problems = [] if len(found) == n else [f"she is given {len(found)} entries, numbered {[e.get('seq') for e in found]}, not {n}"]
    for e in found:
        photo = photos.get(e.get("seq"))
        if photo is None:
            problems.append(f"the entry {e.get('seq')} is no photo the person added")
        else:
            problems += [f"the entry {e.get('seq')}: {p}" for p in
                         mcp.named_problems(e.get("image"), photo["digest"], len(photo["data"]))]
    assert not problems, "; ".join(problems[:8])


@then('the read\'s content holds {n:d} image blocks, those of the entries {a:d} to {b:d}')
def image_blocks_of(context, n, a, b):
    w = context.world
    blocks = mcp.image_blocks(read_result(w))
    assert len(blocks) == n, f"the read's content holds {len(blocks)} image blocks, not {n}"
    seen = [images.opened(block) for block in blocks]
    wanted = {p["seq"]: p["colour"] for p in w.noted("photos") if a <= p["seq"] <= b}
    assert len(wanted) == b - a + 1, f"the person's photos are numbered {[p['seq'] for p in w.noted('photos')]}"
    problems = [f"a block is a {kind} with the mimeType {mime!r}" for kind, _, _, mime in seen
                if (kind, mime) != ("JPEG", JPEG)]
    for seq, colour in wanted.items():
        count = sum(1 for _, _, middle, _ in seen if images.near(middle, colour))
        if count != 1:
            problems.append(f"{count} blocks show the photo of the entry {seq}, whose colour is {colour}")
    assert not problems, "; ".join(problems) + f"; the blocks' colours are {[middle for _, _, middle, _ in seen]}"
