"""Who may ask: BS-2, BS-3 and BS-16 (FS-2, FS-3, FS-16).

- **A call "with no token"** carries no `Authorization`; one "with the token x" carries
  `Authorization: Bearer x`. A call "is answered" when it has the status 200 and a result that
  is no error. A call that "gets the status 401" is judged by its HTTP status alone.
- **"Is removed"** is `panorama connection remove <name>`, which must exit 0; the call that
  follows carries the token the connection had.
- **"The person's side lists the conversations"** is `GET /person/conversations` with the
  person's token. "The list has no conversation of ana" is the status 200 and `conversations`, a
  list none of whose `connection`s is `ana`.
- **"Is added again, and reads from 0"** is `panorama connection add <name>` again, which must
  write one token, and one call of `messages` from 0 with that token. "The new ana is given no
  entries" is that read answered, a result that is no error, with no entry: the conversation is a
  new one, and holds nothing of the connection removed (FS-3).
- **"The conversations are asked for"** is `GET /person/conversations`: at the connections'
  address, the one `panorama serve` wrote after `listening`; at the person's, the one after
  `person`. "Lists the conversations of ana and ben" is the status 200 and `conversations` whose
  `connection`s are those two and no other: the scenario's service held nothing before its
  connections were added, whether it was started for the scenario or reset before it (FS-17).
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
from support import web  # noqa: E402


# --- BS-2


@when('"{tool:Name}" is called with "{connection:Name}"\'s token, with no token, and with the token "{token:Name}"')
def called_three_ways(context, tool, connection, token):
    w = context.world
    calls = [w.with_token(t).call(tool, {}) for t in (w.token(connection), None, token)]
    w.note(calls=calls)


@then('the first call is answered')
def first_answered(context):
    got = context.world.noted("calls")[0]
    mcp.good(got, "the call with the connection's token")


@then('the other two get the status {status:d}')
def other_two_get(context, status):
    got = [c["status"] for c in context.world.noted("calls")[1:]]
    assert got == [status, status], f"the calls with no token and with a token never made got the statuses {got}, not {status} each"


# --- BS-3


@when('"{connection:Name}" is removed, and then calls "{tool:Name}"')
def removed_then_calls(context, connection, tool):
    w = context.world
    status, out, err = w.command("connection", "remove", connection)
    assert status == 0, f"`panorama connection remove {connection}` exited {status}: {err.strip()[-300:]!r}"
    w.note(call=w.with_token(w.token(connection)).call(tool, {}))


@then('the call gets the status {status:d}')
def call_gets(context, status):
    got = context.world.noted("call")
    assert got["status"] == status, f"the call was answered {mcp.said(got)}, not the status {status}"


@when('the person\'s side lists the conversations')
def person_lists(context):
    w = context.world
    w.note(listed=ask_conversations(w.person_address, w.person_token()))


@when('"{connection:Name}" is added again, and reads from 0')
def added_again_reads(context, connection):
    w = context.world
    w.add_connection(connection)
    w.note(new_read=calls.read(w, connection, 0))


@then('the list has no conversation of "{connection:Name}"')
def list_has_none_of(context, connection):
    got = context.world.noted("listed")
    names = listed_names(got)
    assert got["status"] == 200 and names is not None and connection not in names, (
        f"the conversations were listed with the status {got['status']} and {got['raw'][:400]!r}, not 200 and "
        f"a list with no conversation of {connection}")


@then('the new "{connection:Name}" is given no entries')
def new_given_none(context, connection):
    found = mcp.entries_of(mcp.good(context.world.noted("new_read"), f"the read of the new {connection} from 0"))
    assert found == [], f"the new {connection} is given {json.dumps(found)[:600]}, not no entries"


# --- BS-16


def ask_conversations(base, token):
    status, raw, _ = web.request("GET", f"http://{base}/person/conversations", token=token)
    return {"status": status, "raw": raw}


def listed_names(got):
    """The `connection` of each conversation an answer of `GET /person/conversations` lists, or
    None where it is no such list."""
    try:
        return [t["connection"] for t in json.loads(got["raw"])["conversations"]]
    except (ValueError, KeyError, TypeError):
        return None


@when('the conversations are asked for at the connections\' address with the person\'s token')
def conversations_at_connections(context):
    w = context.world
    got = ask_conversations(w.address, w.person_token())
    w.note(conversations=[got])
    w.status("first request", got["status"])


@when('at the person\'s address with "{connection:Name}"\'s token, with no token, and with the person\'s token')
def conversations_at_persons(context, connection):
    w = context.world
    got = [ask_conversations(w.person_address, t) for t in (w.token(connection), None, w.person_token())]
    w.noted("conversations").extend(got)
    w.status("next two", [g["status"] for g in got[:2]])


@then('the last lists the conversations of "{a:Name}" and "{b:Name}"')
def last_lists(context, a, b):
    w = context.world
    got = w.noted("conversations")[-1]
    try:
        listed = json.loads(got["raw"]).get("conversations")
        names = sorted(t.get("connection") for t in listed)
    except (ValueError, AttributeError, TypeError):
        names = None
    wanted = sorted([a, b])
    ok = names is not None and got["status"] == 200 and names == wanted
    assert ok, (f"the request with the person's token was answered the status {got['status']} and "
                f"{got['raw'][:400]!r}, not the conversations of {a} and {b}")
