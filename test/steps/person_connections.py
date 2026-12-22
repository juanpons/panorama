"""The person's side adds and removes connections, and empties the service: BS-32 (FS-30;
FUNCTIONAL-SPECS.md, "The person's side, with no phone").

- **"The person's side adds"** is `POST /person/connections/<name>` with the person's token, which
  must be taken: the status 200 and `{"connection", "token"}`, the connection the name and the token
  one word. The connection then speaks with "the token answered", and with no other: the scenario
  runs no command for it. **"Is asked to add … again"** is the same request whatever it is
  answered, its status kept as "the second adding".
- **"Removes"** is `DELETE /person/connections/<name>`, which must be taken, with `removed: true`.
  The call that follows carries the token the connection had; its status is "the removed connection's
  call".
- **"Resets the service"** is `POST /person/reset`, which must be taken, with `reset: true`.
- **"The conversations are listed"** is `GET /person/conversations` with the person's token. "The list
  after the reset is empty" is the status 200 and `conversations`, a list holding nothing. The call
  beside it carries the token the connection was given before the reset.
- **"The first post"** is the one the connection made with the first token answered; it "is
  numbered 1" as any post is, by `structuredContent.seq` of a result that is no error.
- **"Reads one entry, numbered 1, with the text"** is one call of `messages` from 0, with the
  token of the last adding, that gives that entry alone: the conversation is a new one, and holds
  nothing of the connection of the same name there was before the reset.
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


@when('the person\'s side adds the connection "{name:Name}", who posts "{text:Text}" with the token answered')
def adds_who_posts(context, name, text):
    w = context.world
    w.add_through_person(name)
    w.note(first_post=calls.post(w, name, {"text": text}))


@when('the person\'s side is asked to add "{name:Name}" again')
def asked_to_add_again(context, name):
    w = context.world
    status, _ = w.person().add_connection(name)
    w.status("second adding", status)


@when('the person\'s side removes "{name:Name}", who then calls "{tool:Name}"')
def removes_who_calls(context, name, tool):
    w = context.world
    token = w.token(name)
    person_side.connection_removed(w.person().remove_connection(name), name)
    w.status("removed connection's call", w.with_token(token).call(tool, {})["status"])


@when('the person\'s side adds "{name:Name}" again, and resets the service')
def adds_again_and_resets(context, name):
    w = context.world
    w.add_through_person(name)
    w.reset()


@when('the conversations are listed, and "{connection:Name}" calls "{tool:Name}"')
def listed_and_calls(context, connection, tool):
    w = context.world
    status, raw, _ = web.request("GET", f"http://{w.person_address}/person/conversations", token=w.person_token())
    w.note(listed={"status": status, "raw": raw}, call_after_reset=w.with_token(w.token(connection)).call(tool, {}))


@when('the person\'s side adds "{name:Name}" once more, who posts "{text:Text}"')
def adds_once_more_who_posts(context, name, text):
    w = context.world
    w.add_through_person(name)
    w.note(last_post=calls.post(w, name, {"text": text}))


@then('the first post is numbered {n:d}')
def first_post_numbered(context, n):
    seq = calls.seq_of(context.world.noted("first_post"), "the first post")
    assert seq == n, f"the first post is numbered {seq}, not {n}"


@then('the list after the reset is empty, and "{connection:Name}"\'s call got the status {status:d}')
def list_empty_and_call_got(context, connection, status):
    w = context.world
    listed, call = w.noted("listed"), w.noted("call_after_reset")
    try:
        conversations = json.loads(listed["raw"]).get("conversations")
    except (ValueError, AttributeError):
        conversations = None
    problems = []
    if listed["status"] != 200 or conversations != []:
        problems.append(f"the conversations, listed after the reset, were answered the status {listed['status']} and "
                        f"{listed['raw'][:400]!r}, not 200 and no conversation")
    if call["status"] != status:
        problems.append(f"{connection}'s call after the reset was answered {mcp.said(call)}, not the status {status}")
    assert not problems, "; ".join(problems)


@then('"{connection:Name}" reads one entry, numbered {n:d}, with the text "{text:Text}"')
def reads_one_numbered(context, connection, n, text):
    found = calls.entries(context.world, connection)
    ok = len(found) == 1 and isinstance(found[0], dict) and found[0].get("seq") == n and found[0].get("text") == text
    assert ok, f"{connection} reads {json.dumps(found)[:600]}, not one entry numbered {n} with the text {text!r}"
