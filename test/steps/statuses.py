"""The status a request of an earlier step was answered with, by the name the scenario gives the
request: "the first request", "the second request", "the next two", "the fetch", "the send",
"the second adding", "the removed connection's call" (BS-10, BS-14, BS-16, BS-18, BS-32). The step that made the request kept its status under that name;
"the next two" are two statuses, each of which must be the one named.
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from behave import then  # noqa: E402

from support import types  # noqa: E402,F401


@then('the {which:Which} got the status {status:d}')
def got_the_status(context, which, status):
    got = context.world.status_of(which)
    several = got if isinstance(got, list) else [got]
    assert all(s == status for s in several), f"the {which} got the status {got}, not {status}"
