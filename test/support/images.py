"""The test's images, made and measured with Pillow.

- **A PNG a connection sends** is a small picture of noise: no two are the same bytes.
- **A photo the person adds** is a JPEG. One "of w by h pixels" is that size, a plain colour
  with a patch of noise so that its bytes are its own. "A photo" is noise throughout, so that no
  part of its bytes is found in a file by chance. "n photos" are each one plain colour of
  COLOURS, by which the image block made from it is told from the others'.
- **An image block** is `{"type": "image", "data": <base64>, "mimeType": ...}` in a result's
  content; `opened` gives its format, its size and the colour at its middle.
"""
import base64
import io
import os

from PIL import Image

COLOURS = [(220, 30, 30), (30, 200, 30), (30, 30, 220), (230, 220, 30), (220, 30, 220), (30, 210, 210),
           (240, 240, 240), (20, 20, 20)]
NEAR = 60   # how far a channel may move through a JPEG and a scaling and still be its colour


def _saved(image, kind, **kw):
    out = io.BytesIO()
    image.save(out, kind, **kw)
    return out.getvalue()


def _noise(width, height):
    return Image.frombytes("RGB", (width, height), os.urandom(width * height * 3))


def png(width=48, height=32):
    return _saved(_noise(width, height), "PNG")


def jpeg(width, height, colour=(90, 140, 200)):
    image = Image.new("RGB", (width, height), colour)
    image.paste(_noise(32, 32), (0, 0))
    return _saved(image, "JPEG", quality=85)


def photo():
    return _saved(_noise(256, 192), "JPEG", quality=90)


def plain(i):
    return _saved(Image.new("RGB", (640, 480), COLOURS[i]), "JPEG", quality=90)


def opened(block):
    """(format, (width, height), the colour at the middle, the block's mimeType), or an
    AssertionError saying why the block is no image."""
    try:
        data = base64.b64decode(block.get("data") or "", validate=True)
        with Image.open(io.BytesIO(data)) as image:
            image.load()
            middle = image.convert("RGB").getpixel((image.width // 2, image.height // 2))
            return image.format, image.size, middle, block.get("mimeType")
    except Exception as e:
        raise AssertionError(f"an image block's data is no image: {type(e).__name__}: {e}") from None


def near(a, b):
    return all(abs(x - y) <= NEAR for x, y in zip(a, b))
