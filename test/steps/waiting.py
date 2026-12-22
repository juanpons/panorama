"""BS-9: a read that waits (FS-9; drome's specs/TOOLS.md, T-6, T-7 and T-10).

- **The read** is one call of `messages` in the modern revision, above the last number of the
  connection's conversation, with `wait`. "Declaring tasks" is the extension
  `io.modelcontextprotocol/tasks` among the client's capabilities; "declaring no tasks" is none.
- **The seconds** count from the moment the read was sent. The person's text is added by the
  test, on its own conversation, that many seconds after it.
- **"A task, working at 3 seconds"** is a call answered with `resultType` `task`, whose
  `tasks/get` at 3 seconds, before the person's text is added, gives the status `working`.
  **"Completed with late after it is added"** is `tasks/get` giving `completed` within
  COMPLETES of the person's request being answered, the task's `result` being the read's
  result and holding that entry alone.
- **"Answered at 2 seconds with no entries"** is a result that took from EARLY short of 2
  seconds to LATE past them, well before the person's text, and gives no entry.
"""
import json
import sys
import threading
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from behave import then, when  # noqa: E402

from support import calls  # noqa: E402
from support import mcp  # noqa: E402
from support import person as person_side  # noqa: E402
from support import types  # noqa: E402,F401

EARLY, LATE = 0.2, 1.5
COMPLETES = 10.0


def waiting_read(context, connection, wait, text, later, tasks):
    w = context.world
    person = w.person()
    last = max([e.get("seq") for e in calls.conversation(w, connection)] or [0])
    client = w.modern(connection)
    added = {}
    start = time.monotonic()

    def add():
        time.sleep(max(0.0, start + later - time.monotonic()))
        try:
            added["seq"] = person_side.added(person.add(connection, "text", text), f"the person's entry {text!r}")
        except Exception as e:
            added["problem"] = str(e)
        added["at"] = time.monotonic() - start

    timer = threading.Thread(target=add, daemon=True)
    w.timers.append(timer)
    timer.start()
    got = calls.read(w, connection, after=last, wait=wait, client=client, tasks=tasks, timeout=wait + 60.0)
    w.note(waiting={"start": start, "answer": got, "client": client, "added": added, "timer": timer,
                    "wait": wait, "later": later, "text": text})


def person_added(s):
    s["timer"].join(s["later"] + 60.0)
    added = s["added"]
    assert "seq" in added, f"the person's text was not added: {added.get('problem') or 'the request had not ended'}"
    return added


@when('"{connection:Name}" reads after her conversation\'s last number with a wait of {wait:d} seconds, declaring tasks, and '
      'the person adds the text "{text:Text}" {later:d} seconds later')
def reads_declaring_tasks(context, connection, wait, text, later):
    waiting_read(context, connection, wait, text, later, True)


@when('"{connection:Name}" reads after her conversation\'s last number with a wait of {wait:d} seconds, declaring no tasks, '
      'and the person adds the text "{text:Text}" {later:d} seconds later')
def reads_declaring_none(context, connection, wait, text, later):
    waiting_read(context, connection, wait, text, later, False)


@then('the read is a task, "{working:Name}" at {at:d} seconds and "{completed:Name}" with "{text:Text}" after it is '
      'added')
def read_is_task(context, working, at, completed, text):
    s = context.world.noted("waiting")
    got, client = s["answer"], s["client"]
    task = got.get("result")
    assert isinstance(task, dict) and task.get("resultType") == "task" and isinstance(task.get("taskId"), str), (
        f"the read that declared tasks was answered {mcp.said(got)}, not a task")
    assert got["took"] < at, f"the task was answered after {got['took']:.1f} s, too late to be asked about at {at} s"
    time.sleep(max(0.0, s["start"] + at - time.monotonic()))
    asked = client.task(task["taskId"])
    when_ = time.monotonic() - s["start"]
    assert when_ < s["later"] and "at" not in s["added"], (
        f"the test asked about the task {when_:.1f} s after the read, not before the person's text at {s['later']} s")
    status = (asked.get("result") or {}).get("status")
    assert status == working, f"at {when_:.1f} s tasks/get was answered {mcp.said(asked)}, not the status {working}"
    added = person_added(s)
    deadline = time.monotonic() + COMPLETES
    while True:
        asked = client.task(task["taskId"])
        ended = asked.get("result") if isinstance(asked.get("result"), dict) else {}
        if ended.get("status") != working or time.monotonic() > deadline:
            break
        time.sleep(0.25)
    assert ended.get("status") == completed, (
        f"{COMPLETES:.0f} s after the person's text was added, at {added['at']:.1f} s, tasks/get is answered "
        f"{mcp.said(asked)}, not the status {completed}")
    result = ended.get("result")
    found = mcp.entries_of(result, "the task's result") if isinstance(result, dict) else None
    ok = found is not None and [(e.get("seq"), e.get("text")) for e in found if isinstance(e, dict)] == [(added["seq"], text)]
    assert ok, f"the completed task's result is {json.dumps(result)[:600]}, not the entry {added['seq']} with {text!r}"


@then('the read is answered at {at:d} seconds with no entries')
def read_answered_empty(context, at):
    s = context.world.noted("waiting")
    got = s["answer"]
    result = mcp.good(got, "the read that declared no tasks")
    assert result.get("resultType") != "task" and "taskId" not in result, (
        f"the read that declared no tasks was answered a task: {mcp.said(got)}")
    found = mcp.entries_of(result)
    assert at - EARLY <= got["took"] <= at + LATE and not found, (
        f"the read was answered after {got['took']:.2f} s with {json.dumps(found)[:300]}, not at {at} s with no entries")
    person_added(s)
