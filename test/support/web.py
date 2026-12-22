"""One HTTP request, as the test makes it: standard library only, and no proxy of the machine's.

A refusal (401, 404, 413) is an answer, given as its status. No answer at all is the failure of
the step that asked, an AssertionError: a scenario fails, and never errors.
"""
import hashlib
import http.client
import re
import select
import socket
import urllib.error
import urllib.request
from urllib.parse import urlsplit

_OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}))
TIMEOUT = 30.0
EXPECT = 1.5


def bearer(token):
    """A token as the `Authorization` that carries it (TOOLS.md, "The credential")."""
    return {} if token is None else {"Authorization": f"Bearer {token}"}


def request(method, url, data=None, headers=None, token=None, timeout=TIMEOUT):
    """(status, body, headers, lower-cased) of one request."""
    h = dict(headers or {})
    h.update(bearer(token))
    req = urllib.request.Request(url, data=data, method=method, headers=h)
    try:
        with _OPENER.open(req, timeout=timeout) as r:
            return r.status, r.read(), {k.lower(): v for k, v in r.headers.items()}
    except urllib.error.HTTPError as e:
        try:
            body = e.read()
        except (OSError, http.client.HTTPException):
            body = b""
        return e.code, body, {k.lower(): v for k, v in e.headers.items()}
    except (OSError, http.client.HTTPException) as e:
        raise AssertionError(f"{method} {url} was not answered: {e}") from None


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def put_whole(url, data, token, timeout=120.0):
    """The status a `PUT` of a large body is answered with. A server may refuse it before it
    has read it all, and close. So the request says `Expect: 100-continue`, as curl does for a
    large body, and gives the server EXPECT seconds to refuse it by its size alone; the body is
    then sent in pieces, the sending stops once an answer is there or the connection is closed,
    and what was answered is read."""
    u = urlsplit(url)
    head = (f"PUT {u.path} HTTP/1.1\r\nHost: {u.netloc}\r\nAuthorization: Bearer {token}\r\n"
            f"Content-Type: application/octet-stream\r\nContent-Length: {len(data)}\r\n"
            "Expect: 100-continue\r\nConnection: close\r\n\r\n").encode("ascii")
    try:
        s = socket.create_connection((u.hostname, u.port), timeout=timeout)
    except OSError as e:
        raise AssertionError(f"PUT {url} was not answered: {e}") from None
    got, sent = b"", 0
    interim = re.compile(rb"^HTTP/1\.[01] 100[^\r\n]*\r\n(?:[^\r\n]+\r\n)*\r\n")
    try:
        try:
            s.sendall(head)
            if select.select([s], [], [], EXPECT)[0]:
                got = s.recv(4096)
            answered = bool(got) and not interim.match(got)
            got = interim.sub(b"", got)
            view = memoryview(data)
            while sent < len(view) and not answered:
                if select.select([s], [], [], 0)[0]:
                    break
                sent += s.send(view[sent:sent + (1 << 16)])
        except OSError:
            pass
        try:
            while b"\r\n" not in got:
                chunk = s.recv(4096)
                if not chunk:
                    break
                got += chunk
        except OSError:
            pass
    finally:
        s.close()
    m = re.match(rb"HTTP/1\.[01] (\d{3})", got)
    if not m:
        raise AssertionError(f"PUT {url} of {len(data)} bytes was given no status: the connection closed "
                             f"after {sent} bytes of the body, having answered {got[:80]!r}")
    return int(m.group(1))
