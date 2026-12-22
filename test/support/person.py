"""The test standing in for the person: the routes of FUNCTIONAL-SPECS.md, "The person's side,
with no phone", at the `--person` address, with the person's token as `Authorization: Bearer`.
The last three, of connections and the reset, are FS-30's: with them a test adds its connections to a
service it did not start, and empties it.

Each request gives (status, the JSON object answered or None). `good` is the object of a
request that must have been taken: it is answered with the status 200 and a JSON object.
"""
import json

from support import web


class Person:
    def __init__(self, base, token):
        self.base, self.token = base, token

    def ask(self, method, path, body=None, media="application/json"):
        data = headers = None
        if body is not None:
            data = body if isinstance(body, bytes) else json.dumps(body).encode()
            headers = {"Content-Type": media}
        status, raw, _ = web.request(method, self.base + path, data, headers, self.token)
        try:
            got = json.loads(raw) if raw else None
        except ValueError:
            got = None
        return status, got if isinstance(got, dict) else None

    def conversations(self):
        return self.ask("GET", "/person/conversations")

    def entries(self, connection, after=0):
        return self.ask("GET", f"/person/conversations/{connection}/entries?after={after}")

    def add(self, connection, kind, text, **more):
        return self.ask("POST", f"/person/conversations/{connection}/entries", dict({"kind": kind, "text": text}, **more))

    def photo(self, connection, data, media="image/jpeg"):
        return self.ask("POST", f"/person/conversations/{connection}/photos", data, media)

    def erase(self, connection, seq):
        return self.ask("POST", f"/person/conversations/{connection}/entries/{seq}/erase")

    def add_connection(self, name):
        return self.ask("POST", f"/person/connections/{name}")

    def remove_connection(self, name):
        return self.ask("DELETE", f"/person/connections/{name}")

    def reset(self):
        return self.ask("POST", "/person/reset")


def good(answered, what):
    status, got = answered
    assert status == 200 and got is not None, f"{what} was answered the status {status} and {got!r}, not 200 and an object"
    return got


def added(answered, what):
    """The number a request that adds an entry answered."""
    got = good(answered, what)
    assert isinstance(got.get("seq"), int) and not isinstance(got.get("seq"), bool), (
        f"{what} was answered {got!r}, with no number as its seq")
    return got["seq"]


def connection_added(answered, name):
    """The token a request that adds the connection `name` answered: `{"connection", "token"}`, the
    token one word."""
    got = good(answered, f"the person's side, asked to add the connection {name}")
    token = got.get("token")
    assert got.get("connection") == name and isinstance(token, str) and token and not any(c.isspace() for c in token), (
        f"the person's side, asked to add the connection {name}, answered the members {sorted(got)} with the connection "
        f"{got.get('connection')!r}, not the connection {name!r} and one token")
    return token


def connection_removed(answered, name):
    got = good(answered, f"the person's side, asked to remove the connection {name}")
    assert got.get("removed") is True, f"the person's side, asked to remove the connection {name}, answered {got!r}"


def was_reset(answered):
    got = good(answered, "the person's side, asked to reset the service")
    assert got.get("reset") is True, f"the person's side, asked to reset the service, answered {got!r}"


def conversation(person, connection, after=0):
    """The entries the person's side gives of `connection`'s conversation above `after`."""
    got = good(person.entries(connection, after), f"the person's side, asked for the entries of {connection}'s conversation")
    assert isinstance(got.get("entries"), list), f"the person's side gave {got!r}, with no list of entries"
    return got["entries"]


# --- what the person adds, kept for the steps that follow


def add_text(w, connection, text, kind="text"):
    """The person's text, or transcript, added to `connection`'s conversation: its number. Kept among the
    scenario's `added`, by number."""
    seq = added(w.person().add(connection, kind, text), f"the person's {kind} entry {text!r} for {connection}'s conversation")
    w.notes.setdefault("added", {})[seq] = {"kind": kind, "text": text}
    return seq


def add_photo(w, connection, data, colour=None):
    """The person's photo added to `connection`'s conversation: what the scenario keeps of it, its number,
    its bytes and their SHA-256. It is the scenario's `photo`, and the last of its `photos`."""
    seq = added(w.person().photo(connection, data), f"the person's photo of {len(data)} bytes for {connection}'s conversation")
    kept = {"seq": seq, "data": data, "digest": web.sha256(data), "colour": colour, "connection": connection}
    w.notes.setdefault("photos", []).append(kept)
    w.note(photo=kept)
    return kept
