"""The types the steps' patterns use, for behave's default `parse` matcher.

- `Name` is a connection's name, a tool's, a kind, a field or an error's word: letters, digits, `-`
  and `_`.
- `Text` is what a step quotes: anything but a quotation mark.
- `Which` is the request a step names when it judges its status.

Each is narrow so that a pattern cannot run on into the rest of a step: every wording of the
scenarios then has one definition, and a wording with none is undefined in a dry run.
"""
import parse
from behave import register_type


@parse.with_pattern(r"[A-Za-z0-9_-]+")
def name(text):
    return text


@parse.with_pattern(r'[^"]*')
def text(found):
    return found


@parse.with_pattern(r"first request|second request|next two|fetch|send|second adding|removed connection's call")
def which(found):
    return found


register_type(Name=name, Text=text, Which=which)
