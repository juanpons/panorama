"""What the state directory's files hold: BS-2, BS-3 and BS-14 (FS-2, FS-3, FS-14).

Every file under the directory is read as a file, whole, while the service runs, and searched
for bytes. A token and a text are searched for as their UTF-8. "The photo's bytes" are searched
for as PIECES pieces of PIECE bytes spread over the photo, and the photo is noise; "the PNG's
bytes" the same way over the PNG the connection sent, which is noise too: a store that
kept the picture in parts, as a database's pages do, still holds one of them whole, and none is
in a file by chance. What is kept under another encoding is not seen from outside.
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from behave import then  # noqa: E402

from support import types  # noqa: E402,F401

PIECE, PIECES = 48, 24


def pieces(data, what="the photo"):
    step = max(1, (len(data) - PIECE) // (PIECES - 1))
    return {f"{what}'s bytes {i} to {i + PIECE}": data[i:i + PIECE]
            for i in range(0, len(data) - PIECE + 1, step)}


def none_hold(w, needles):
    found = w.files_holding(needles)
    assert not found, "the state directory holds " + "; ".join(
        f"{name} in {', '.join(files)}" for name, files in list(found.items())[:6])


@then('no file of the state directory holds "{connection:Name}"\'s token')
def no_file_holds_token(context, connection):
    w = context.world
    none_hold(w, {f"{connection}'s token": w.token(connection).encode("utf-8")})


@then('no file of the state directory holds "{text:Text}" or the photo\'s bytes')
def no_file_holds_text_or_photo(context, text):
    w = context.world
    needles = pieces(w.noted("photo")["data"])
    needles[f"the text {text!r}"] = text.encode("utf-8")
    none_hold(w, needles)


@then('no file of the state directory holds "{text:Text}" or the PNG\'s bytes')
def no_file_holds_text_or_png(context, text):
    w = context.world
    needles = pieces(w.noted("png")["data"], "the PNG")
    needles[f"the text {text!r}"] = text.encode("utf-8")
    none_hold(w, needles)
