"""BS-1: `drome tool check` against the scenario's panorama (FS-1; drome's specs/TOOLS.md,
"Checking a tool").

- **The check** is the binary the environment variable `DROME_BIN` names; on the test machine
  and in CI, the pinned one (`tools/specs/drome_bin.py`). Without it the step fails saying so:
  the scenario never passes unrun.
- **It is run** as `drome tool check mcp://<address>/mcp`, the connection's token in
  `DROME_TOOL_CREDENTIAL` and never on the command line. "Calling messages with a wait of 120
  seconds" adds `--call messages <file>`, the file holding `{"wait": 120}`; "calling post with
  an artifact as its image" adds `--call post <file> --artifact image`, the file holding `{}`,
  so that the check's own artifact is the post's one argument.
- **A rule's line** is `T-<n> pass`, `T-<n> fail …` or `T-<n> skipped …` on standard output.
  "Writes no fail" also needs the check to have written a line for a rule at all.
"""
import json
import os
import re
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from behave import then, when  # noqa: E402

from support import types  # noqa: E402,F401

LINE = re.compile(r"^(T-\d+)\s+(pass|fail|skipped)\b(.*)$")
TIMEOUT = 300   # the check gives a rule 30 seconds, several times over


def run(w, connection, extra=()):
    binary = os.environ.get("DROME_BIN")
    assert binary and Path(binary).is_file(), (
        f"drome's tool check was not run: DROME_BIN is {binary!r}, which names no drome "
        "(on the test machine: export DROME_BIN=$(python3 tools/specs/drome_bin.py))")
    args = [binary, "tool", "check", "mcp://" + w.endpoint[len("http://"):], *extra]
    env = dict(os.environ, DROME_TOOL_CREDENTIAL=w.token(connection))
    try:
        r = subprocess.run(args, capture_output=True, timeout=TIMEOUT, cwd=str(w.scratch()), env=env,
                           stdin=subprocess.DEVNULL)
    except (OSError, subprocess.TimeoutExpired) as e:
        raise AssertionError(f"`{' '.join(args[1:])}` did not run to its end: {e}") from None
    out = r.stdout.decode("utf-8", "replace")
    rules = {}
    for line in out.splitlines():
        m = LINE.match(line.strip())
        if m:
            rules.setdefault(m.group(1), []).append((m.group(2), m.group(3).strip()))
    w.note(check={"args": args[1:], "status": r.returncode, "out": out, "rules": rules,
                  "err": r.stderr.decode("utf-8", "replace")})


def arguments_file(w, arguments):
    path = w.scratch() / "check-arguments.json"
    path.write_text(json.dumps(arguments), encoding="utf-8")
    return str(path)


def said(got):
    return (f"`drome {' '.join(got['args'])}` exited {got['status']} and wrote {got['out'][-1200:]!r} "
            f"({got['err'].strip()[-300:]!r})")


@when('drome\'s tool check is run against it with "{connection:Name}"\'s token, plainly')
def check_plainly(context, connection):
    run(context.world, connection)


@when('drome\'s tool check is run against it with "{connection:Name}"\'s token, calling "{tool:Name}" with a wait of '
      '{seconds:d} seconds')
def check_waiting(context, connection, tool, seconds):
    w = context.world
    run(w, connection, ["--call", tool, arguments_file(w, {"wait": seconds})])


@when('drome\'s tool check is run against it with "{connection:Name}"\'s token, calling "{tool:Name}" with an artifact '
      'as its "{argument:Name}"')
def check_artifact(context, connection, tool, argument):
    w = context.world
    run(w, connection, ["--call", tool, arguments_file(w, {}), "--artifact", argument])


@then('the check writes no "{verdict:Name}"')
def writes_no(context, verdict):
    got = context.world.noted("check")
    assert got["rules"], f"the check wrote no line for any rule: {said(got)}"
    found = [f"{rule} {v} {text}" for rule, lines in got["rules"].items() for v, text in lines if v == verdict]
    assert not found, f"the check wrote {found}: {said(got)}"


@then('it writes "{verdict:Name}" for {rules}')
def writes_for(context, verdict, rules):
    got = context.world.noted("check")
    wanted = re.findall(r"T-\d+", rules)
    assert wanted, f"the step names no rule in {rules!r}"
    problems = [f"{rule} is {[v for v, _ in got['rules'].get(rule) or []] or 'not written'}" for rule in wanted
                if [v for v, _ in got["rules"].get(rule) or []] != [verdict]]
    assert not problems, f"the check does not write {verdict} for each of {', '.join(wanted)}: " + "; ".join(problems) + f": {said(got)}"
