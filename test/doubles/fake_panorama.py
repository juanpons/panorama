#!/usr/bin/env python3
"""A stand-in for `panorama`, with which the tester tries the steps before the core exists.

    PANORAMA_BIN=$PWD/test/doubles/fake_panorama.py behave test

It is not panorama and judges nothing: no scenario, CI run or gate uses it, since `PANORAMA_BIN`
names it only when a tester sets it so by hand. It does what FUNCTIONAL-SPECS.md, part 1, says
as this tester read it, so that a step which cannot pass against it is a step to look at again,
and it is no model for the core: it keeps a conversation as one JSON file, written whole.

    fake_panorama.py serve --http <address> [--person <address>] --state <directory>
    fake_panorama.py connection add|remove <name> --state <directory>
    fake_panorama.py person token --state <directory>

`FAKE_PANORAMA_BREAK` names one thing it then does wrong, to see a scenario fail on it:
`keep-token` (the token is kept in the state directory), `keep-erased` (an erased text stays in
a file), `share-artifacts` (a digest opens any connection's artifact), `renumber` (a post sent again
with its key is added again), `no-hold` (a read that declares no tasks is answered at once),
`all-photos` (an image block for every photo), `count-characters` (the text's limit in
characters), `add-twice` (the person's side adds a name already added), `keep-connections` (a reset
leaves the connections), `keep-conversations` (a reset leaves the conversations and what they hold),
`keep-conversation` (a removed connection's conversation and artifacts stay, as before `specs-v6`),
`crlf-resources` (the template and the skill are read with CRLF line ends), `more-resources` (a
third resource is listed).

It serves `specs/drome/tool.yaml` and `specs/drome/skills/panorama/SKILL.md` of this tree as the
resources `drome://tool.yaml` and `skill://panorama/SKILL.md` (FS-41, FS-42).

A connection removed by the command, while `serve` runs in another process, is forgotten by
`serve` at its next request: its conversation and its artifacts' files go then (FS-3).

It also answers the person's side's routes of FS-30, so that a run as against the phone (FS-17)
can be tried on it: start `serve` by hand, make the person's token with `person token`, and give
the suite `PANORAMA_ENDPOINT`, `PANORAMA_PERSON` and `PANORAMA_PERSON_TOKEN`.

Standard library and Pillow.
"""
import base64
import datetime
import hashlib
import io
import json
import os
import re
import secrets
import shutil
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

MODERN, OLDER = "2026-07-28", "2025-06-18"
V = "io.modelcontextprotocol/protocolVersion"
CAPS = "io.modelcontextprotocol/clientCapabilities"
TASKS = "io.modelcontextprotocol/tasks"
KEY = "drome/idempotencyKey"
TEXT_LIMIT, ARTIFACT_LIMIT, HOLD_LIMIT, SIDE, BLOCKS = 65536, 32 << 20, 300, 1568, 4
BREAK = os.environ.get("FAKE_PANORAMA_BREAK", "")
NAME = re.compile(r"[a-z0-9-]{1,64}")
IMAGE = {"type": "object", "properties": {"artifact": {"type": "string"}, "bytes": {"type": "integer"}},
         "required": ["artifact", "bytes"]}
TOOLS = [
    {"name": "post", "description": "Shows a text, an image, or both to the person holding the phone, and reads "
     "the text aloud unless speak is false. The image is an artifact sent first by PUT to /artifacts/<hex>.",
     "inputSchema": {"type": "object", "properties": {"text": {"type": "string"}, "image": IMAGE,
                                                     "speak": {"type": "boolean", "default": True}}}},
    {"name": "messages", "description": "Gives the entries of this connection's conversation above the number after, what "
     "the person sent and what the connection posted, in order. With wait, waits that many seconds for the next entry.",
     "inputSchema": {"type": "object", "properties": {"after": {"type": "integer", "default": 0},
                                                     "wait": {"type": "integer"}}}},
]
SPECS = Path(__file__).resolve().parents[2] / "specs" / "drome"
RESOURCES = {"drome://tool.yaml": (SPECS / "tool.yaml", "application/yaml"),
             "skill://panorama/SKILL.md": (SPECS / "skills" / "panorama" / "SKILL.md", "text/markdown")}
if BREAK == "more-resources":
    RESOURCES["skill://panorama/notes.md"] = (SPECS / "tool.yaml", "text/markdown")


def sha(data):
    return hashlib.sha256(data).hexdigest()


def media_of(data):
    if data[:3] == b"\xff\xd8\xff":
        return "image/jpeg"
    if data[:8] == b"\x89PNG\r\n\x1a\n":
        return "image/png"
    return None


class Store:
    """The state directory: connections.json and person.json (digests of tokens), conversations.json, and
    the artifacts as files, a connection's own under sent/ and a conversation's photos under photos/."""

    def __init__(self, root):
        self.root = Path(root)
        self.root.mkdir(parents=True, exist_ok=True)
        self.changed = threading.Condition()
        self.conversations = self.load("conversations.json", {})
        self.tasks = {}

    def load(self, name, default):
        try:
            return json.loads((self.root / name).read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return default

    def save(self, name, value):
        tmp = self.root / (name + ".tmp")
        tmp.write_text(json.dumps(value), encoding="utf-8")
        os.replace(tmp, self.root / name)

    def connection_of(self, token):
        if token is None:
            return None
        digest = sha(token.encode())
        return next((n for n, d in self.load("connections.json", {}).items() if d == digest), None)

    def is_person(self, token):
        return token is not None and self.load("person.json", {}).get("token") == sha(token.encode())

    def conversation(self, connection):
        return self.conversations.setdefault(connection, {"entries": [], "keys": {}})

    def add(self, connection, entry, key=None):
        with self.changed:
            t = self.conversation(connection)
            if key and key in t["keys"] and BREAK != "renumber":
                return t["keys"][key]
            entry = dict(entry, seq=len(t["entries"]) + 1,
                         at=datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="milliseconds"))
            t["entries"].append(entry)
            if key:
                t["keys"][key] = entry["seq"]
            self.save("conversations.json", self.conversations)
            self.changed.notify_all()
            return entry["seq"]

    def above(self, connection, after):
        return [e for e in self.conversation(connection)["entries"] if e["seq"] > after]

    def path(self, kind, connection, digest):
        return self.root / kind / connection / digest

    def artifact(self, connection, digest):
        """The bytes of an artifact `connection` sent, or that an unerased entry of its conversation names."""
        if not re.fullmatch(r"[0-9a-f]{64}", digest):
            return None
        owners = [connection] if BREAK != "share-artifacts" else list(self.load("connections.json", {})) + [connection]
        for owner in owners:
            if self.path("sent", owner, digest).is_file():
                return self.path("sent", owner, digest).read_bytes()
            named = any((e.get("image") or {}).get("artifact") == "sha256:" + digest for e in self.conversation(owner)["entries"])
            if named and self.path("photos", owner, digest).is_file():
                return self.path("photos", owner, digest).read_bytes()
        return None

    def keep(self, kind, connection, data):
        path = self.path(kind, connection, sha(data))
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)
        return {"artifact": "sha256:" + sha(data), "bytes": len(data), "mediaType": media_of(data)}

    def erase(self, connection, seq):
        with self.changed:
            entries = self.conversation(connection)["entries"]
            if not 1 <= seq <= len(entries):
                return False
            entry = entries[seq - 1]
            image = entry.pop("image", None)
            if BREAK == "keep-erased":
                with open(self.root / "erased.log", "a", encoding="utf-8") as f:
                    print(entry.get("text"), file=f)
            entry.pop("text", None)
            entry["erased"] = True
            if image and not any((e.get("image") or {}).get("artifact") == image["artifact"] for e in entries):
                for kind in ("photos", "sent"):
                    try:
                        self.path(kind, connection, image["artifact"][7:]).unlink()
                    except OSError:
                        pass
            self.save("conversations.json", self.conversations)
            return True


    def forget(self):
        """FS-3: the conversation and the artifacts of every connection no longer added go."""
        if BREAK == "keep-conversation":
            return
        with self.changed:
            table = self.load("connections.json", {})
            gone = [n for n in self.conversations if n not in table]
            for name in gone:
                del self.conversations[name]
            if gone:
                self.save("conversations.json", self.conversations)
            for kind in ("sent", "photos"):
                for d in (self.root / kind).glob("*"):
                    if d.name not in table:
                        shutil.rmtree(d, ignore_errors=True)
            self.changed.notify_all()

    def reset(self):
        """FS-30: every connection, conversation, entry and artifact goes; person.json stays."""
        with self.changed:
            if BREAK != "keep-connections":
                self.save("connections.json", {})
            if BREAK != "keep-conversations":
                self.conversations = {}
                self.save("conversations.json", self.conversations)
                for kind in ("sent", "photos"):
                    shutil.rmtree(self.root / kind, ignore_errors=True)
            self.tasks = {}
            self.changed.notify_all()


def complete(structured, content=None, **more):
    return dict({"resultType": "complete", "isError": False, "structuredContent": structured,
                 "content": [{"type": "text", "text": json.dumps(structured)}] + (content or [])}, **more)


def refusal(word, why, **more):
    return dict({"resultType": "complete", "isError": True, "structuredContent": {"error": word},
                 "content": [{"type": "text", "text": f"{word}: {why}"}]}, **more)


def shown(entry):
    return {k: v for k, v in entry.items() if k != "speak"}


def block(data):
    from PIL import Image
    with Image.open(io.BytesIO(data)) as image:
        image = image.convert("RGB")
        image.thumbnail((SIDE, SIDE))
        out = io.BytesIO()
        image.save(out, "JPEG", quality=80)
    return {"type": "image", "data": base64.b64encode(out.getvalue()).decode("ascii"), "mimeType": "image/jpeg"}


class Service:
    def __init__(self, store):
        self.store = store

    def read(self, connection, after):
        found = self.store.above(connection, after)
        photos = [e for e in found if e.get("kind") == "photo" and e.get("image")]
        blocks = []
        for e in photos if BREAK == "all-photos" else photos[-BLOCKS:]:
            data = self.store.artifact(connection, e["image"]["artifact"][7:])
            if data:
                blocks.append(block(data))
        return complete({"entries": [shown(e) for e in found]}, blocks)

    def messages(self, connection, args, declares, key):
        after, wait = args.get("after", 0), args.get("wait")
        if not isinstance(after, int) or isinstance(after, bool) or after < 0 or (
                wait is not None and (not isinstance(wait, (int, float)) or isinstance(wait, bool) or wait < 0)):
            return refusal("bad-arguments", "after and wait are whole numbers that are not negative")
        if not wait or self.store.above(connection, after):
            return self.read(connection, after)
        if declares:
            with self.store.changed:
                found = next((i for i, t in self.store.tasks.items() if key and t["key"] == (connection, key)), None)
                ident = found or secrets.token_hex(12)
                self.store.tasks.setdefault(ident, {"connection": connection, "after": after, "key": (connection, key), "cancelled": False})
            return self.task(connection, ident)
        deadline = time.monotonic() + (0 if BREAK == "no-hold" else min(wait, HOLD_LIMIT))
        with self.store.changed:
            while not self.store.above(connection, after) and time.monotonic() < deadline:
                self.store.changed.wait(max(0.0, deadline - time.monotonic()))
        return self.read(connection, after)

    def task(self, connection, ident):
        t = self.store.tasks.get(ident)
        if t is None or t["connection"] != connection:
            return None
        out = {"resultType": "task", "taskId": ident, "status": "working", "ttlMs": None, "pollIntervalMs": 500,
               "statusMessage": f"waiting for an entry above {t['after']}"}
        if t["cancelled"]:
            out.update(status="cancelled", statusMessage="cancelled")
        elif self.store.above(connection, t["after"]):
            t.setdefault("result", self.read(connection, t["after"]))
            out.update(status="completed", statusMessage="an entry was added", result=t["result"], ttlMs=600000)
        return out

    def post(self, connection, args, key):
        text, image = args.get("text"), args.get("image")
        if (text is None and image is None) or (text is not None and not isinstance(text, str)) or (
                "speak" in args and not isinstance(args["speak"], bool)):
            return refusal("bad-arguments", "post takes a text, an image, or both")
        size = len(text) if BREAK == "count-characters" and text else len((text or "").encode("utf-8"))
        if size > TEXT_LIMIT:
            return refusal("message-too-long", f"the text is {size} bytes, and the limit is {TEXT_LIMIT}")
        entry = {"from": connection, "kind": "text", "speak": args.get("speak", True)}
        if text is not None:
            entry["text"] = text
        if image is not None:
            digest = image.get("artifact", "")[7:] if isinstance(image, dict) else ""
            data = self.store.artifact(connection, digest)
            if data is None:
                return refusal("artifact-not-found", f"no artifact sha256:{digest} was sent by {connection}")
            if media_of(data) is None:
                return refusal("not-an-image", "the artifact is neither a JPEG nor a PNG",
                               _meta={"drome/complaint": {"artifact": "sha256:" + digest}})
            entry["image"] = {"artifact": "sha256:" + digest, "bytes": len(data), "mediaType": media_of(data)}
        return complete({"seq": self.store.add(connection, entry, key)})

    def answer(self, connection, message):
        """(result, error) of one JSON-RPC request."""
        method, params = message.get("method"), message.get("params") or {}
        meta = params.get("_meta") or {}
        version = meta.get(V, OLDER)
        if method == "initialize":
            return {"protocolVersion": OLDER, "capabilities": {"tools": {}, "resources": {}}, "serverInfo": {"name": "fake-panorama", "version": "0"}}, None
        if version not in (MODERN, OLDER):
            return None, {"code": -32022, "message": "unsupported protocol version", "data": {"supported": [MODERN, OLDER]}}
        declares = TASKS in ((meta.get(CAPS) or {}).get("extensions") or {})
        if method == "server/discover":
            return {"resultType": "complete", "supportedVersions": [MODERN, OLDER], "capabilities": {"tools": {}, "resources": {}},
                    "serverInfo": {"name": "fake-panorama", "version": "0"}}, None
        if method == "ping":
            return {"resultType": "complete"}, None
        if method == "tools/list":
            return {"resultType": "complete", "tools": TOOLS}, None
        if method == "resources/list":
            listed = [{"uri": uri, "name": uri.rsplit("/", 1)[-1], "mimeType": kind} for uri, (_, kind) in RESOURCES.items()]
            return {"resultType": "complete", "resources": listed}, None
        if method == "resources/read":
            uri = params.get("uri")
            if uri not in RESOURCES:
                return None, {"code": -32002, "message": "Resource not found", "data": {"uri": uri}}
            path, kind = RESOURCES[uri]
            text = path.read_bytes().decode("utf-8")
            if BREAK == "crlf-resources":
                text = text.replace("\n", "\r\n")
            return {"resultType": "complete", "contents": [{"uri": uri, "mimeType": kind, "text": text}]}, None
        if method == "tools/call":
            args = params.get("arguments") if isinstance(params.get("arguments"), dict) else {}
            if params.get("name") == "post":
                return self.post(connection, args, meta.get(KEY)), None
            if params.get("name") == "messages":
                return self.messages(connection, args, declares, meta.get(KEY)), None
            return None, {"code": -32602, "message": f"no tool {params.get('name')!r}"}
        if method in ("tasks/get", "tasks/cancel"):
            t = self.store.tasks.get(params.get("taskId"))
            if t and t["connection"] == connection and method == "tasks/cancel" and "result" not in t:
                t["cancelled"] = True
            got = self.task(connection, params.get("taskId"))
            return (got, None) if got else (None, {"code": -32602, "message": "no such task"})
        return None, {"code": -32601, "message": f"no method {method!r}"}


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    service = None
    side = "connection"

    def log_message(self, *args):
        pass

    def token(self):
        got = self.headers.get("Authorization") or ""
        return got[7:] if got.startswith("Bearer ") else None

    def send(self, status, body=b"", kind="application/json", close=False):
        if isinstance(body, (dict, list)):
            body = json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        if close:
            self.send_header("Connection", "close")
            self.close_connection = True
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def body(self):
        return self.rfile.read(int(self.headers.get("Content-Length") or 0))

    def handle_expect_100(self):
        """A body over the limit is refused by its size, before any of it is asked for."""
        if self.command == "PUT" and int(self.headers.get("Content-Length") or 0) > ARTIFACT_LIMIT:
            self.send(413, close=True)
            return False
        return super().handle_expect_100()

    def handle_one(self):
        store = self.service.store
        store.forget()
        path, _, query = self.path.partition("?")
        if self.side == "person" or path.startswith("/person"):
            if self.side != "person" or not path.startswith("/person"):
                self.body()
                return self.send(404)
            if not store.is_person(self.token()):
                self.body()
                return self.send(401)
            return self.person(store, path, query)
        connection = store.connection_of(self.token())
        if connection is None:
            return self.send(401, close=True)
        m = re.fullmatch(r"/mcp/artifacts/([^/]+)", path)
        if m:
            return self.artifact(store, connection, m.group(1))
        if path != "/mcp" or self.command != "POST":
            self.body()
            return self.send(404)
        try:
            message = json.loads(self.body())
        except ValueError:
            return self.send(400)
        if "id" not in message:
            return self.send(202)
        result, error = self.service.answer(connection, message)
        out = {"jsonrpc": "2.0", "id": message["id"]}
        out.update({"error": error} if error else {"result": result})
        try:
            self.send(200, out)
        except OSError:
            pass   # the client closed a read that was held

    def artifact(self, store, connection, digest):
        if self.command == "PUT":
            if int(self.headers.get("Content-Length") or 0) > ARTIFACT_LIMIT:
                return self.send(413, close=True)
            data = self.body()
            if sha(data) != digest:
                return self.send(400)
            store.keep("sent", connection, data)
            return self.send(200)
        data = store.artifact(connection, digest)
        if data is None:
            return self.send(404)
        self.send(200, data, "application/octet-stream")

    def person(self, store, path, query):
        data = self.body()
        m = re.fullmatch(r"/person/connections/([^/]*)", path)
        if m and self.command in ("POST", "DELETE"):
            return self.connections(store, m.group(1))
        if path == "/person/reset" and self.command == "POST":
            store.reset()
            return self.send(200, {"reset": True})
        if path == "/person/conversations" and self.command == "GET":
            names = sorted(set(store.load("connections.json", {})) | set(store.conversations))
            return self.send(200, {"conversations": [{"connection": n, "last": len(store.conversation(n)["entries"])} for n in names]})
        m = re.fullmatch(r"/person/conversations/([a-z0-9-]+)/(entries|photos)(?:/(\d+)/erase)?", path)
        if not m:
            return self.send(404)
        connection, what, seq = m.groups()
        if connection not in store.load("connections.json", {}) and connection not in store.conversations:
            return self.send(404)
        if seq and what == "entries" and self.command == "POST":
            ok = store.erase(connection, int(seq))
            return self.send(200, {"seq": int(seq), "erased": True}) if ok else self.send(404)
        if what == "entries" and self.command == "GET":
            after = int(dict(p.split("=", 1) for p in query.split("&") if "=" in p).get("after", 0))
            return self.send(200, {"entries": [e if e["from"] != "person" else shown(e) for e in store.above(connection, after)]})
        if what == "entries" and self.command == "POST":
            try:
                got = json.loads(data)
            except ValueError:
                got = None
            if not isinstance(got, dict) or set(got) != {"kind", "text"} or got["kind"] not in ("text", "voice") \
                    or not isinstance(got["text"], str):
                return self.send(400, {"error": "an entry is a kind, text or voice, and a text, and nothing else"})
            return self.send(200, {"seq": store.add(connection, {"from": "person", "kind": got["kind"], "text": got["text"]})})
        if what == "photos" and self.command == "POST":
            if media_of(data) is None:
                return self.send(400, {"error": "a photo is a JPEG or a PNG"})
            image = store.keep("photos", connection, data)
            return self.send(200, {"seq": store.add(connection, {"from": "person", "kind": "photo", "image": image}),
                                   "artifact": image["artifact"]})
        self.send(404)

    def connections(self, store, name):
        """FS-30: a connection added or removed at the person's side, as the commands do."""
        with store.changed:
            table = store.load("connections.json", {})
            if self.command == "DELETE":
                if name not in table:
                    return self.send(404, {"error": f"there is no connection {name!r}"})
                del table[name]
                store.save("connections.json", table)
                store.forget()
                return self.send(200, {"connection": name, "removed": True})
            if not NAME.fullmatch(name) or name == "person":
                return self.send(400, {"error": f"{name!r} is no name for a connection"})
            if name in table and BREAK != "add-twice":
                return self.send(409, {"error": f"the connection {name!r} is already added"})
            token = secrets.token_urlsafe(32)
            table[name] = sha(token.encode())
            store.save("connections.json", table)
            return self.send(200, {"connection": name, "token": token})

    do_GET = do_POST = do_PUT = do_HEAD = do_DELETE = handle_one


def serve(state, http, person):
    service = Service(Store(state))
    servers = []
    for side, address in (("connection", http), ("person", person)):
        if address is None:
            continue
        host, _, port = address.rpartition(":")
        server = ThreadingHTTPServer((host, int(port)), type("H", (Handler,), {"service": service, "side": side}))
        server.daemon_threads = True
        servers.append((side, server))
    for side, server in servers:
        threading.Thread(target=server.serve_forever, daemon=True).start()
        print(f"{'listening' if side == 'connection' else 'person'} {server.server_address[0]}:{server.server_address[1]}", flush=True)
    while True:
        time.sleep(3600)


def new_token(store, name, value):
    token = secrets.token_urlsafe(32)
    table = store.load(name, {})
    table[value] = sha(token.encode())
    store.save(name, table)
    if BREAK == "keep-token":
        with open(store.root / "tokens.txt", "a", encoding="utf-8") as f:
            print(token, file=f)
    print(token)


def main(args):
    def option(name):
        if name not in args:
            return None
        i = args.index(name)
        value = args[i + 1]
        del args[i:i + 2]
        return value
    state, http, person = option("--state"), option("--http"), option("--person")
    if state is None:
        sys.exit("panorama: --state <directory> is needed")
    if args == ["serve"] and http:
        return serve(state, http, person)
    store = Store(state)
    if args[:2] == ["connection", "add"] and len(args) == 3:
        name = args[2]
        if not NAME.fullmatch(name) or name == "person" or name in store.load("connections.json", {}):
            sys.exit(f"panorama: {name!r} is no name for a new connection")
        return new_token(store, "connections.json", name)
    if args[:2] == ["connection", "remove"] and len(args) == 3:
        table = store.load("connections.json", {})
        if args[2] not in table:
            sys.exit(f"panorama: there is no connection {args[2]!r}")
        del table[args[2]]
        return store.save("connections.json", table)
    if args == ["person", "token"]:
        return new_token(store, "person.json", "token")
    sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1:])
