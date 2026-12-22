"""BS-43: the resources panorama serves for drome, its template and its skill (FS-41, FS-42;
drome's specs/TOOLS.md, T-15 and T-16).

- **The list** is `resources/list` by the connection, in the revision the run speaks, its
  `nextCursor` followed until there is none, so that "nothing else" holds of the whole list.
- **A read** is `resources/read` of one `uri`; in the revision 2026-07-28 the request names the
  `uri` in `Mcp-Name`. Its answer must be one text: `contents` holding one item, of that `uri`,
  with a `text` and no `blob`.
- **"Byte for byte the file"** compares the text, encoded as UTF-8, with the bytes of the file at
  that path of this tree, which is the commit the service was built from. `.gitattributes`
  keeps the tree's text files in LF on every machine.
"""
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from behave import then, when  # noqa: E402

from support import mcp  # noqa: E402
from support import types  # noqa: E402,F401

ROOT = Path(__file__).resolve().parents[2]
PAGES = 50   # more pages than that is a list that never ends


def listed(w, connection):
    client, out, cursor = w.connection(connection), [], None
    for _ in range(PAGES):
        got = client.rpc("resources/list", {"cursor": cursor} if cursor else {})
        result = mcp.good(got, f"resources/list by {connection}")
        page = result.get("resources")
        assert isinstance(page, list), f"resources/list by {connection} was answered {mcp.said(got)}, with no list `resources`"
        out += page
        cursor = result.get("nextCursor")
        if not cursor:
            return out
    raise AssertionError(f"resources/list by {connection} gave a nextCursor on each of {PAGES} pages")


def read(w, connection, uri):
    """The text `resources/read` of `uri` answers, which must be one text."""
    got = w.connection(connection).rpc("resources/read", {"uri": uri})
    result = mcp.good(got, f"resources/read of {uri} by {connection}")
    contents = result.get("contents")
    assert isinstance(contents, list) and len(contents) == 1 and isinstance(contents[0], dict), (
        f"resources/read of {uri} by {connection} was answered {mcp.said(got)}, not one item in `contents`")
    item = contents[0]
    problems = []
    if item.get("uri") != uri:
        problems.append(f"its item's uri is {item.get('uri')!r}")
    if not isinstance(item.get("text"), str):
        problems.append("its item holds no text")
    if "blob" in item:
        problems.append("its item holds a blob")
    assert not problems, f"resources/read of {uri} by {connection}: " + "; ".join(problems) + f": {mcp.said(got)}"
    return item["text"]


@when('"{connection:Name}" lists the resources, and reads "{first:Text}" and "{second:Text}"')
def lists_and_reads(context, connection, first, second):
    w = context.world
    w.note(resources=listed(w, connection), read={uri: read(w, connection, uri) for uri in (first, second)})


@then('the list holds "{first:Text}" of type "{first_type:Text}" and "{second:Text}" of type "{second_type:Text}", '
      'and nothing else')
def list_holds(context, first, first_type, second, second_type):
    got = context.world.noted("resources")
    wanted = {first: first_type, second: second_type}
    uris = [r.get("uri") if isinstance(r, dict) else r for r in got]
    problems = []
    for uri, kind in wanted.items():
        found = [r for r in got if isinstance(r, dict) and r.get("uri") == uri]
        if len(found) != 1:
            problems.append(f"it lists {uri} {len(found)} times")
        elif found[0].get("mimeType") != kind:
            problems.append(f"it gives {uri} the type {found[0].get('mimeType')!r}, not {kind!r}")
    others = [u for u in uris if u not in wanted]
    if others:
        problems.append(f"it also lists {others}")
    assert not problems, "the list of resources: " + "; ".join(problems) + f": {json.dumps(got)[:900]}"


@then('the text of "{uri:Text}" is byte for byte the file "{path:Text}"')
def text_is_file(context, uri, path):
    texts = context.world.noted("read")
    assert uri in texts, f"no step before this one read {uri}"
    file = ROOT / path
    assert file.is_file(), f"there is no file {path} in this tree"
    want, got = file.read_bytes(), texts[uri].encode("utf-8")
    if got == want:
        return
    at = next((i for i, (a, b) in enumerate(zip(got, want)) if a != b), min(len(got), len(want)))
    raise AssertionError(
        f"the text of {uri} is {len(got)} bytes and the file {path} {len(want)}, first apart at byte {at}: "
        f"the text has {got[max(0, at - 40):at + 40]!r} where the file has {want[max(0, at - 40):at + 40]!r}")
