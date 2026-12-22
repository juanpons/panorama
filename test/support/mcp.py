"""The test's own MCP clients of panorama, over Streamable HTTP, in both revisions (drome's
specs/TOOLS.md, T-1 and T-14), modelled on drome's test clients and knowing nothing of drome.

- **Modern** speaks the revision 2026-07-28: one `POST` for each JSON-RPC request, whose `_meta`
  carries the version, the client's capabilities and its name, with the headers
  `MCP-Protocol-Version`, `Mcp-Method` and, for `tools/call` and the `tasks/` methods,
  `Mcp-Name` (for `resources/read`, its `uri`); no `initialize`. It declares the tasks extension only where a step says so.
- **Older** speaks 2025-06-18: `initialize`, the session its answer names when it names one,
  `notifications/initialized`, then `tools/call`. It declares no capability.
- **An answer** is `{"status", "message", "result", "error", "took"}`: the HTTP status, the
  JSON-RPC answer when there was one, its result or its error, and the seconds it took. A 401 is
  an answer with no message. Nothing here raises for what the service answered.
- **The token** is sent as `Authorization: Bearer <token>`, to the endpoint and to its artifact
  routes, `<endpoint>/artifacts/<hex>` (T-11, T-12).
"""
import json
import time

from support import web

MODERN = "2026-07-28"
OLDER = "2025-06-18"
V = "io.modelcontextprotocol/protocolVersion"
CAPS = "io.modelcontextprotocol/clientCapabilities"
INFO = "io.modelcontextprotocol/clientInfo"
TASKS = "io.modelcontextprotocol/tasks"
KEY = "drome/idempotencyKey"
COMPLAINT = "drome/complaint"
NAMED = ("tools/call", "tasks/get", "tasks/cancel", "resources/read")
CLIENT = {"name": "panorama-behaviour-tests", "version": "1"}
JSON = {"Content-Type": "application/json", "Accept": "application/json, text/event-stream"}


def events(raw):
    """The JSON documents of a `text/event-stream` body: each event's `data` lines, joined."""
    out, data = [], []
    for line in raw.decode("utf-8", "replace").splitlines() + [""]:
        if line.startswith("data:"):
            data.append(line[5:].lstrip(" "))
        elif not line.strip() and data:
            try:
                out.append(json.loads("\n".join(data)))
            except ValueError:
                pass
            data = []
    return out


def answer(ident, status, raw, headers, took):
    if "text/event-stream" in (headers.get("content-type") or ""):
        found = [d for d in events(raw) if isinstance(d, dict) and d.get("id") == ident
                 and ("result" in d or "error" in d)]
        message = found[-1] if found else None
    else:
        try:
            message = json.loads(raw) if raw else None
        except ValueError:
            message = None
    if not isinstance(message, dict) or not ("result" in message or "error" in message):
        message = None
    return {"status": status, "message": message, "raw": raw[:400], "headers": headers,
            "result": message.get("result") if message else None,
            "error": message.get("error") if message else None, "took": took}


class Modern:
    revision = MODERN

    def __init__(self, endpoint, token):
        self.url, self.token, self.n = endpoint, token, 0

    def ask(self, method, params=None, tasks=False, key=None, name=None, timeout=web.TIMEOUT):
        self.n += 1
        meta = {V: MODERN, CAPS: {"extensions": {TASKS: {}}} if tasks else {}, INFO: CLIENT}
        if key:
            meta[KEY] = key
        headers = dict(JSON, **{"MCP-Protocol-Version": MODERN, "Mcp-Method": method})
        if method in NAMED and name:
            headers["Mcp-Name"] = name
        body = json.dumps({"jsonrpc": "2.0", "id": self.n, "method": method,
                           "params": dict(params or {}, _meta=meta)}).encode()
        sent = time.monotonic()
        status, raw, got = web.request("POST", self.url, body, headers, self.token, timeout)
        return answer(self.n, status, raw, got, time.monotonic() - sent)

    def call(self, tool, arguments, tasks=False, key=None, timeout=web.TIMEOUT):
        return self.ask("tools/call", {"name": tool, "arguments": arguments}, tasks, key, tool, timeout)

    def task(self, task_id):
        """`tasks/get` of a task this client's call was answered with."""
        return self.ask("tasks/get", {"taskId": task_id}, tasks=True, name=task_id)

    def rpc(self, method, params=None):
        """Any other request, such as `resources/list` or `resources/read`; a read is named in
        `Mcp-Name` by its `uri`."""
        return self.ask(method, params, name=(params or {}).get("uri"))


class Older:
    revision = OLDER

    def __init__(self, endpoint, token):
        self.url, self.token, self.n = endpoint, token, 0
        self.session, self.opened = None, False

    def post(self, message, timeout):
        headers = dict(JSON)
        if self.opened:
            headers["MCP-Protocol-Version"] = OLDER
        if self.session:
            headers["Mcp-Session-Id"] = self.session
        return web.request("POST", self.url, json.dumps(message).encode(), headers, self.token, timeout)

    def ask(self, method, params=None, timeout=web.TIMEOUT):
        self.n += 1
        ident = self.n
        message = {"jsonrpc": "2.0", "id": ident, "method": method}
        if params is not None:
            message["params"] = params
        sent = time.monotonic()
        status, raw, headers = self.post(message, timeout)
        return answer(ident, status, raw, headers, time.monotonic() - sent)

    def call(self, tool, arguments, tasks=False, key=None, timeout=web.TIMEOUT):
        """A call, the handshake made first where it is not. Where `initialize` is not answered
        with a result, that answer is the call's: a 401 is so seen in this revision too."""
        refused = self.open()
        if refused:
            return refused
        params = {"name": tool, "arguments": arguments}
        if key:
            params["_meta"] = {KEY: key}
        return self.ask("tools/call", params, timeout)

    def open(self):
        """The handshake, where it is not made yet: None once made, else the answer of
        `initialize`, which was no result."""
        if self.opened:
            return None
        got = self.ask("initialize", {"protocolVersion": OLDER, "capabilities": {}, "clientInfo": CLIENT})
        if not isinstance(got["result"], dict):
            return got
        self.session = got["headers"].get("mcp-session-id")
        self.opened = True
        self.post({"jsonrpc": "2.0", "method": "notifications/initialized"}, web.TIMEOUT)
        return None

    def rpc(self, method, params=None):
        """Any other request, such as `resources/list` or `resources/read`, the handshake made
        first; where `initialize` is no result, that answer is this request's."""
        return self.open() or self.ask(method, params)


def client(revision, endpoint, token):
    return (Older if revision == OLDER else Modern)(endpoint, token)


# --- an answer, read


def said(got):
    if got.get("message") is not None:
        return f"{got.get('status')} {json.dumps(got['message'])[:700]}"
    return f"the HTTP status {got.get('status')} and {got.get('raw')!r}"


def result_problems(got):
    """[] when `got` is a result that is no error; else what it is instead."""
    result = got.get("result")
    if got.get("status") != 200 or got.get("error") is not None or not isinstance(result, dict):
        return [f"it was answered {said(got)}, not a result"]
    if result.get("isError"):
        return [f"it was answered the error {said(got)}"]
    return []


def good(got, what):
    """The result of `got`, which must be one that is no error."""
    problems = result_problems(got)
    assert not problems, f"{what}: " + "; ".join(problems)
    return got["result"]


def structured(result):
    got = (result or {}).get("structuredContent")
    return got if isinstance(got, dict) else {}


def text_blocks(result):
    return [b.get("text") or "" for b in (result or {}).get("content") or []
            if isinstance(b, dict) and b.get("type") == "text"]


def image_blocks(result):
    return [b for b in (result or {}).get("content") or [] if isinstance(b, dict) and b.get("type") == "image"]


def entries_of(result, what="the read"):
    """The entries a `messages` result gives: `structuredContent.entries`, a list, empty where
    there is none (FUNCTIONAL-SPECS.md, "Starting the service": "What a tool answers")."""
    sc = structured(result)
    assert isinstance(sc.get("entries"), list), (
        f"{what}: its structuredContent is {json.dumps(sc)[:500]}, which holds no list `entries`")
    return sc["entries"]


def refusal_problems(got, word):
    """[] when `got` is the tool's error `word`, as FUNCTIONAL-SPECS.md, "Starting the service",
    writes one: a result with `isError: true` whose `structuredContent` holds `error`, the
    word, and whose first text block begins with it."""
    result = got.get("result")
    if got.get("error") is not None or not isinstance(result, dict):
        return [f"it was answered {said(got)}, not a result with isError"]
    problems = []
    if result.get("isError") is not True:
        problems.append("its isError is not true")
    if structured(result).get("error") != word:
        problems.append(f"its structuredContent holds the error {structured(result).get('error')!r}, not {word!r}")
    texts = text_blocks(result)
    if not texts or not texts[0].startswith(word):
        problems.append(f"its first text block is {texts[0][:120]!r}, which does not begin with {word!r}"
                        if texts else "it has no text block")
    if problems:
        problems.append(f"it was answered {said(got)}")
    return problems


def named_problems(image, digest, size):
    """[] when `image` names the artifact of `size` bytes whose SHA-256 is `digest`."""
    if not isinstance(image, dict):
        return [f"its image is {image!r}, which names no artifact"]
    problems = []
    if image.get("artifact") != f"sha256:{digest}":
        problems.append(f"its image names {image.get('artifact')!r}, not sha256:{digest}")
    if image.get("bytes") != size:
        problems.append(f"its image gives {image.get('bytes')!r} bytes, not {size}")
    return problems
