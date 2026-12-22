"""A scenario's panorama, and what the scenario's steps keep between them.

- **The service** is started as FUNCTIONAL-SPECS.md, "Starting the service, with no phone",
  says: the program is `PANORAMA_BIN`, or else `core/build/install/panorama/bin/panorama`; it
  is run as `panorama serve --http 127.0.0.1:0 --person 127.0.0.1:0 --state <directory>`, the
  directory one of the scenario's own that does not exist yet; and both addresses are read from
  its standard output, `listening <host>:<port>` and `person <host>:<port>`. It is stopped with
  SIGTERM after the scenario, and the directory removed. Nothing is read from the machine as a
  whole, so scenarios run beside each other.
- **Against the phone** (FS-17) nothing is started. The run is given three things in its
  environment and nothing else: `PANORAMA_ENDPOINT` and `PANORAMA_PERSON`, the two forwarded
  addresses, and `PANORAMA_PERSON_TOKEN`, the token the app's setting shows. The endpoint is
  `mcp://<host>:<port>/mcp`, `http://…` or `<host>:<port>`; the person's address
  `<host>:<port>`. Before each scenario the service is reset through the person's side (`POST
  /person/reset`), and the scenario's connections are added there (`POST /person/connections/<name>`),
  each with the token that answers: every conversation is numbered from 1, and no connection's token is
  given by hand (FS-30). Such a run erases everything the service holds, and its scenarios run
  one at a time, never beside each other: they share the one service. A step that needs a
  command, a restart or the state directory says so.
- **The connections' revision** is 2026-07-28, or 2025-06-18 with `PANORAMA_REVISION=2025-06-18`:
  the same scenarios then run through the handshake of the revision before. A step that
  declares tasks, or declares none, always speaks the modern revision, where that is said.
- **Notes** are what one step leaves the next: `note` and `noted`. A status a later step judges
  is kept by the name that step gives it ("the fetch", "the next two"): `status` and `status_of`.
"""
import os
import re
import shutil
import signal
import subprocess
import tempfile
import threading
import time
from pathlib import Path

from support import mcp
from support import person as person_side

ROOT = Path(__file__).resolve().parents[2]
BUILT = ROOT / "core" / "build" / "install" / "panorama" / "bin" / "panorama"
START_WAIT = 90.0      # a JVM beside other scenarios' on a busy machine
COMMAND_WAIT = 90.0
STOP_WITHIN = 5.0      # "It ends, within 5 seconds, when it is sent SIGTERM"
LINE = re.compile(r"^(listening|person) (\S+:\d+)\s*$")
EXTERNAL = ("PANORAMA_ENDPOINT", "PANORAMA_PERSON", "PANORAMA_PERSON_TOKEN")   # FS-17: these three, and no other


def binary():
    """(the program's path, or None; where it was looked for)."""
    named = os.environ.get("PANORAMA_BIN")
    path = Path(named) if named else BUILT
    if os.name == "nt" and not path.is_file() and path.with_suffix(".bat").is_file():
        path = path.with_suffix(".bat")
    where = f"{path} ({'PANORAMA_BIN' if named else 'no PANORAMA_BIN, so the build under core/'})"
    return (path if path.is_file() else None), where


def address_of(text):
    """`<host>:<port>` and the path of an address given with or without a scheme."""
    rest = re.sub(r"^[a-z]+://", "", text.strip())
    host, _, path = rest.partition("/")
    return host, "/" + path if path else ""


class World:
    def __init__(self):
        self.external = any(os.environ.get(name) for name in EXTERNAL)
        self.revision = os.environ.get("PANORAMA_REVISION") or mcp.MODERN
        self.tmp = self.state = self.proc = None
        self.address = self.person_address = self.endpoint = None
        self.start_error = "the scenario's service was never started"
        self.tokens, self.clients = {}, {}
        self._person_token = None
        self.notes, self.statuses = {}, {}
        self.timers = []
        self._lines, self._seen = [], threading.Event()

    # --- starting and stopping

    def start(self):
        """Starts the service, or takes the phone's addresses and resets the service there.
        What kept it from starting is left in `start_error` for the scenario's first step to
        fail with; nothing is raised."""
        try:
            self.start_error = self._external() if self.external else self._serve()
        except Exception as e:   # the scenario fails in its first step, and does not error here
            what = "reached and reset" if self.external else "started"
            self.start_error = f"the service could not be {what}: {type(e).__name__}: {e}"

    def _external(self):
        unset = [name for name in EXTERNAL if not os.environ.get(name)]
        if unset:
            return ("a run against a panorama that was not started here is given PANORAMA_ENDPOINT, PANORAMA_PERSON "
                    f"and PANORAMA_PERSON_TOKEN together (FS-17): {' and '.join(unset)} "
                    f"{'is' if len(unset) == 1 else 'are'} not set")
        self.address, path = address_of(os.environ["PANORAMA_ENDPOINT"])
        self.endpoint = f"http://{self.address}{path or '/mcp'}"
        self.person_address, _ = address_of(os.environ["PANORAMA_PERSON"])
        try:
            self.reset()
        except AssertionError as e:
            return f"the service at {self.person_address} could not be reset before the scenario: {e}"
        return None

    def _serve(self):
        program, where = binary()
        if program is None:
            return f"the service could not be started: there is no panorama at {where}"
        if self.tmp is None:
            self.tmp = Path(tempfile.mkdtemp(prefix="panorama-bs-"))
            self.state = self.tmp / "state"
        self._lines, self._seen = [], threading.Event()
        self.address = self.person_address = self.endpoint = None
        with open(self.tmp / "serve.err", "ab") as err:
            self.proc = subprocess.Popen(
                [str(program), "serve", "--http", "127.0.0.1:0", "--person", "127.0.0.1:0", "--state", str(self.state)],
                stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=err, cwd=str(self.tmp),
                start_new_session=(os.name != "nt"))
        threading.Thread(target=self._read, args=(self.proc, self._lines, self._seen), daemon=True).start()
        self._seen.wait(START_WAIT)
        found = dict(m.groups() for m in map(LINE.match, list(self._lines)) if m)
        if "listening" not in found or "person" not in found:
            ended = self.proc.poll()
            self._kill()
            return ("the service could not be started: `panorama serve` "
                    + (f"exited {ended}" if ended is not None else f"was given {START_WAIT:.0f} s")
                    + f" and wrote {self._lines[:6]!r} to its standard output, not `listening <host>:<port>` and "
                    f"`person <host>:<port>`; its standard error ends {self.wrote()[-400:]!r}")
        self.address, self.person_address = found["listening"], found["person"]
        self.endpoint = f"http://{self.address}/mcp"
        return None

    @staticmethod
    def _read(proc, lines, seen):
        names = set()
        for raw in proc.stdout:
            line = raw.decode("utf-8", "replace").rstrip("\r\n")
            lines.append(line)
            m = LINE.match(line)
            if m:
                names.add(m.group(1))
                if names >= {"listening", "person"}:
                    seen.set()
        seen.set()   # it ended, or closed its standard output

    def wrote(self):
        try:
            return (self.tmp / "serve.err").read_text(encoding="utf-8", errors="replace")
        except OSError:
            return ""

    def started(self):
        assert self.start_error is None, self.start_error

    def stop(self):
        """Sends the service SIGTERM: the seconds it took to end, or None when it did not within
        twice what the specs give it and was killed."""
        if self.proc is None or self.proc.poll() is not None:
            return 0.0
        sent = time.monotonic()
        if os.name == "nt":
            self._kill()   # Windows has no SIGTERM, and a tester's tryout there no promise to keep
        else:
            self.proc.terminate()
        try:
            self.proc.wait(2 * STOP_WITHIN)
            return time.monotonic() - sent
        except subprocess.TimeoutExpired:
            self._kill()
            return None

    def _kill(self):
        if self.proc is None:
            return
        try:
            if os.name != "nt":
                os.killpg(self.proc.pid, signal.SIGKILL)
            else:
                subprocess.run(["taskkill", "/F", "/T", "/PID", str(self.proc.pid)], capture_output=True)
        except OSError:
            pass
        try:
            self.proc.wait(10)
        except subprocess.TimeoutExpired:
            pass

    def restart(self):
        self.local("restarts the service")
        took = self.stop()
        assert took is not None and took <= STOP_WITHIN, (
            "sent SIGTERM, `panorama serve` " + (f"ended after {took:.1f} s" if took is not None else
                                                 f"had not ended after {2 * STOP_WITHIN:.0f} s")
            + f", not within {STOP_WITHIN:.0f} s")
        self._kill()
        self.clients.clear()
        self.start_error = self._serve()
        self.started()

    def close(self):
        for t in self.timers:
            t.join(30)
        if self.proc is not None:
            self.stop()
            self._kill()
        if self.tmp is not None:
            shutil.rmtree(self.tmp, ignore_errors=True)

    def scratch(self):
        """A directory of the scenario's own, beside the state directory and never in it."""
        if self.tmp is None:
            self.tmp = Path(tempfile.mkdtemp(prefix="panorama-bs-"))
        return self.tmp

    # --- the commands, and the state directory

    def local(self, what):
        assert not self.external, (f"the step {what}, which cannot be done to a panorama that was not started "
                                   "here (PANORAMA_ENDPOINT is set)")

    def command(self, *args):
        """`panorama <args> --state <directory>`: (exit status, standard output, standard error)."""
        self.local("runs a command of panorama")
        program, where = binary()
        assert program is not None, f"there is no panorama at {where}"
        line = [str(program), *args, "--state", str(self.state)]
        try:
            r = subprocess.run(line, stdin=subprocess.DEVNULL, capture_output=True, timeout=COMMAND_WAIT,
                               cwd=str(self.tmp))
        except (OSError, subprocess.TimeoutExpired) as e:
            raise AssertionError(f"`panorama {' '.join(args)}` did not run to its end: {e}") from None
        return r.returncode, r.stdout.decode("utf-8", "replace"), r.stderr.decode("utf-8", "replace")

    def _token_from(self, *args):
        status, out, err = self.command(*args)
        token = out.strip()
        assert status == 0 and token and not re.search(r"\s", token), (
            f"`panorama {' '.join(args)}` exited {status} and wrote {out[:200]!r} to its standard output, not "
            f"one token ({err.strip()[-300:]!r})")
        return token

    def add_connection(self, name):
        """A connection of the scenario's Background: added with `panorama connection add`, or, to a
        panorama that was not started here, through the person's side."""
        if self.external:
            return self.add_through_person(name)
        self.tokens[name] = self._token_from("connection", "add", name)
        self.clients.pop(name, None)
        return self.tokens[name]

    def add_through_person(self, name):
        """`POST /person/connections/<name>`, which must be taken: the token answered, the connection's
        from now on. A client the connection had spoke with the token before it, and is dropped."""
        token = person_side.connection_added(self.person().add_connection(name), name)
        self.tokens[name] = token
        self.clients.pop(name, None)
        return token

    def reset(self):
        """`POST /person/reset`, which must be taken. The tokens the connections had are kept, as
        what they were: a step may show that one is now refused."""
        person_side.was_reset(self.person().reset())
        self.clients.clear()

    def token(self, connection):
        assert connection in self.tokens, f"the scenario added no connection {connection!r}"
        return self.tokens[connection]

    def person_token(self):
        if self._person_token is None:
            if self.external:
                self._person_token = os.environ.get("PANORAMA_PERSON_TOKEN")
                assert self._person_token, ("the person's side of a panorama not started here needs its token in "
                                            "PANORAMA_PERSON_TOKEN")
            else:
                self._person_token = self._token_from("person", "token")
        return self._person_token

    def files_holding(self, needles):
        """{name of a needle: the state directory's files that hold its bytes}, for each of
        `needles` that some file holds. The files are read as files."""
        self.local("reads the state directory")
        assert self.state is not None and self.state.is_dir(), f"there is no state directory at {self.state}"
        found = {}
        for path in sorted(p for p in self.state.rglob("*") if p.is_file()):
            try:
                data = path.read_bytes()
            except OSError as e:
                raise AssertionError(f"the state directory's file {path} cannot be read: {e}") from None
            for name, needle in needles.items():
                if needle in data:
                    found.setdefault(name, []).append(str(path.relative_to(self.state)))
        return found

    # --- the clients

    def connection(self, name):
        """The scenario's client of the connection `name`, in the revision the run speaks."""
        if name not in self.clients:
            self.clients[name] = mcp.client(self.revision, self.endpoint, self.token(name))
        return self.clients[name]

    def with_token(self, token):
        """A client with any token, or none: for what is refused."""
        return mcp.client(self.revision, self.endpoint, token)

    def modern(self, name):
        return mcp.Modern(self.endpoint, self.token(name))

    def person(self):
        return person_side.Person(f"http://{self.person_address}", self.person_token())

    def artifact_url(self, digest):
        return f"{self.endpoint}/artifacts/{digest}"

    # --- what the steps keep

    def note(self, **kw):
        self.notes.update(kw)

    def noted(self, key):
        assert key in self.notes, f"no step before this one left the scenario's {key}"
        return self.notes[key]

    def status(self, name, value):
        self.statuses[name] = value

    def status_of(self, name):
        assert name in self.statuses, f"no step before this one made {name}"
        return self.statuses[name]
