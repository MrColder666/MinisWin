#!/usr/bin/env python3
"""Generate the tray icon PNGs shipped in this directory.

The tray icon has to exist at several sizes (Windows picks 16 px on 100 % DPI,
20/24 px on 125/150 %, 32 px on HiDPI), and this repository cannot run an image
editor in CI, so the icon is drawn here and the PNGs are committed next to this
script:

    system/minis-tray-16.png   system/minis-tray-32.png   system/minis-tray-64.png

`TrayIcon.kt` loads all three and hands `SystemTray.getSystemTrayIconSize()`'s
nearest match to AWT, which would otherwise downscale a single image with a
bilinear filter and blur the small sizes.

Redraw with:  python3 make-tray-icon.py
"""
from PIL import Image, ImageDraw

ACCENT = (47, 107, 255, 255)     # #2F6BFF — the dot
BUBBLE = (245, 247, 250, 255)    # #F5F7FA — the speech bubble
PLATE = (16, 20, 25, 255)        # #101419 — plate behind it (reads on light and dark taskbars)
RING = (58, 66, 80, 255)         # #3A4250 — 1 px ring so the plate stays visible on dark taskbars


def draw(size: int) -> Image.Image:
    # 4x supersample, then box-filter down: keeps the rounded corners clean at 16 px.
    s = size * 4
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    pad = round(s * 0.06)
    d.rounded_rectangle(
        (pad, pad, s - pad - 1, s - pad - 1),
        radius=round(s * 0.22), fill=PLATE, outline=RING, width=max(1, round(s * 0.02)),
    )

    # Speech bubble: a rounded rect with the tail on the lower left.
    bx0, by0 = round(s * 0.18), round(s * 0.22)
    bx1, by1 = round(s * 0.82), round(s * 0.66)
    d.rounded_rectangle((bx0, by0, bx1, by1), radius=round(s * 0.13), fill=BUBBLE)
    d.polygon(
        [
            (round(s * 0.30), by1 - round(s * 0.02)),
            (round(s * 0.26), round(s * 0.80)),
            (round(s * 0.48), by1 - round(s * 0.02)),
        ],
        fill=BUBBLE,
    )

    # One accent dot in the middle of the bubble: at 16 px this is all that is left,
    # and it is what the eye lands on.
    r = round(s * 0.10)
    cx, cy = s // 2, (by0 + by1) // 2
    d.ellipse((cx - r, cy - r, cx + r, cy + r), fill=ACCENT)

    return img.resize((size, size), Image.LANCZOS)


if __name__ == "__main__":
    for n in (16, 32, 64):
        draw(n).save(f"minis-tray-{n}.png", optimize=True)
        print(f"wrote minis-tray-{n}.png")
