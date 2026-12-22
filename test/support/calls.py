"""What a connection does, as the steps say it: post, read, send and fetch an artifact.

- **A post** is one call of `post`; "is numbered" reads `structuredContent.seq` of a result
  that is no error.
- **A read** is one call of `messages` with `after`, and `wait` where the step gives one. "A
  connection's conversation holds" reads from 0 and goes on above the last number given until a read
  gives nothing, so that it holds whether or not one answer carries a whole conversation.
- **An artifact is sent** by `PUT <endpoint>/artifacts/<hex>`, and named in a call as
  `{"artifact": "sha256:<hex>", "bytes": <n>}` (TOOLS.md, T-11 and T-12).
"""
from support import mcp
from support import web

OCTETS = {"Content-Type": "application/octet-stream"}


def post(w, connection, arguments, key=None):
    return w.connection(connection).call("post", arguments, key=key)


def seq_of(got, what):
    result = mcp.good(got, what)
    seq = mcp.structured(result).get("seq")
    assert isinstance(seq, int) and not isinstance(seq, bool), f"{what} was answered {mcp.said(got)}, with no number as its seq"
    return seq


def posted(w, connection, arguments, key=None):
    """A post that must be taken: its number."""
    return seq_of(post(w, connection, arguments, key), f"the post of {connection}")


def read(w, connection, after=None, wait=None, client=None, tasks=False, timeout=web.TIMEOUT):
    arguments = {}
    if after is not None:
        arguments["after"] = after
    if wait is not None:
        arguments["wait"] = wait
    return (client or w.connection(connection)).call("messages", arguments, tasks=tasks, timeout=timeout)


def entries(w, connection, after=0):
    """The entries one read above `after` gives, the read being a result that is no error."""
    got = read(w, connection, after)
    return mcp.entries_of(mcp.good(got, f"the read of {connection} after {after}"))


def conversation(w, connection):
    """Every entry of the connection's conversation, by reads from 0 until one gives nothing."""
    out, after = [], 0
    while True:
        got = entries(w, connection, after)
        numbers = [e.get("seq") for e in got if isinstance(e, dict)]
        if not got:
            return out
        assert all(isinstance(n, int) for n in numbers) and len(numbers) == len(got) and min(numbers) > after, (
            f"a read of {connection} after {after} gave entries numbered {numbers}")
        out += got
        after = max(numbers)


def by_seq(found, seq, what):
    got = [e for e in found if isinstance(e, dict) and e.get("seq") == seq]
    assert len(got) == 1, f"{what} gives {len(got)} entries numbered {seq}, among {[e.get('seq') for e in found if isinstance(e, dict)]}"
    return got[0]


def named(data):
    return {"artifact": f"sha256:{web.sha256(data)}", "bytes": len(data)}


def put(w, connection, data, digest=None):
    """The status of `PUT /artifacts/<digest>` with `data`, by `connection`; the digest is the
    data's own unless another is given."""
    status, _, _ = web.request("PUT", w.artifact_url(digest or web.sha256(data)), data, OCTETS, w.token(connection), 120.0)
    return status


def sent(w, connection, data):
    """`data` sent as an artifact, which must be stored: what names it."""
    status = put(w, connection, data)
    assert 200 <= status < 300, f"PUT /artifacts/{web.sha256(data)[:12]} of {len(data)} bytes by {connection} was answered {status}"
    return named(data)


def fetch(w, connection, digest, method="GET"):
    """(status, body) of `GET` or `HEAD /artifacts/<digest>` by `connection`."""
    status, body, _ = web.request(method, w.artifact_url(digest), None, None, w.token(connection), 120.0)
    return status, body
