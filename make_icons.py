"""Draws the Yogi Dhun icon (a white music note on purple) and the small vector icons."""
import os
from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.join(HERE, "app", "src", "main", "res")
BG = (108, 59, 209, 255)
FG = (255, 255, 255, 255)
GOLD = (255, 159, 28, 255)


def note(size, scale=1.0):
    """Transparent square with a beamed double note in the middle."""
    big = size * 4
    im = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    u = big / 100.0 * scale
    ox = big / 2 - 50 * u
    oy = big / 2 - 50 * u

    def P(x, y):
        return (ox + x * u, oy + y * u)

    # two stems
    d.rectangle([P(36, 26), P(42, 68)], fill=FG)
    d.rectangle([P(66, 20), P(72, 62)], fill=FG)
    # beam
    d.polygon([P(36, 26), P(72, 20), P(72, 32), P(36, 38)], fill=FG)
    # note heads
    d.ellipse([P(24, 60), P(42, 76)], fill=FG)
    d.ellipse([P(54, 54), P(72, 70)], fill=FG)
    # small sun dot, the Yogi accent
    d.ellipse([P(47, 44), P(55, 52)], fill=GOLD)
    return im.resize((size, size), Image.LANCZOS)


def legacy(size, round_):
    big = size * 4
    im = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    if round_:
        d.ellipse([0, 0, big - 1, big - 1], fill=BG)
    else:
        d.rounded_rectangle([0, 0, big - 1, big - 1], radius=big // 5, fill=BG)
    im = im.resize((size, size), Image.LANCZOS)
    n = note(size, 1.15)
    im.alpha_composite(n)
    return im


def save(im, *parts):
    path = os.path.join(RES, *parts)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    im.save(path, optimize=True)


# adaptive foreground: 108dp at xxxhdpi = 432px, artwork inside the middle 66dp
save(note(432, 0.62), "drawable-xxxhdpi", "ic_launcher_fg.png")
for name, px in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
    save(legacy(px, False), "mipmap-" + name, "ic_launcher.png")
    save(legacy(px, True), "mipmap-" + name, "ic_launcher_round.png")
legacy(512, False).save(os.path.join(HERE, "icon_preview.png"))

VEC = """<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">
    <path android:fillColor="#FFFFFFFF"
        android:pathData="%s" />
</vector>
"""
ICONS = {
    "ic_stat": "M12,3v10.55c-0.59,-0.34 -1.27,-0.55 -2,-0.55 -2.21,0 -4,1.79 -4,4s1.79,4 4,4 4,-1.79 4,-4V7h4V3h-6z",
    "ic_play": "M8,5v14l11,-7z",
    "ic_pause": "M6,19h4V5H6v14zM14,5v14h4V5h-4z",
    "ic_next": "M6,18l8.5,-6L6,6v12zM16,6v12h2V6h-2z",
    "ic_prev": "M6,6h2v12H6V6zM9.5,12l8.5,6V6l-8.5,6z",
}
for name, data in ICONS.items():
    p = os.path.join(RES, "drawable", name + ".xml")
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w", encoding="utf-8", newline="\n") as f:
        f.write(VEC % data)
print("icons written")
