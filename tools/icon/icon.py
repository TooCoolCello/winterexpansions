"""Mod icon drafts: a 32x32 isometric block, light from the top left, own palette. python icon.py OUTDIR"""
import random
import sys
from pathlib import Path

from PIL import Image

# ramps, light to dark; shadows lean blue/purple
SNOW = ["F7FBFF", "E2ECF7", "C6D5EA", "A3B5D7", "7E8FBD", "5D6A9E"]
DIRT = ["A57653", "86593C", "68422D", "4C2F25", "34201D"]
ICE = ["DDF0FF", "B1D8FA", "86BAEE", "6297DD", "4672BE", "324F96"]


def rgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4)) + (255,)


def clusters(rng, n, size=16, w=2):
    """n random 2-texel clumps (horizontal or vertical pairs)."""
    out = set()
    for _ in range(n):
        u, v = rng.randrange(size), rng.randrange(size)
        du, dv = (1, 0) if rng.random() < 0.5 else (0, 1)
        out |= {(u, v), (min(u + du, size - 1), min(v + dv, size - 1))}
    return out


def drift(s):
    """Snow depth on a side face, in texels: 2 layers (4) to 4 layers (8), stepping in whole layers."""
    return [8, 8, 8, 6, 6, 6, 6, 4, 4, 4, 6, 6, 8, 8, 8, 8][s]


def face_tex(kind, face, rng):
    """16x16 grid of ramp indices plus ramp name per texel."""
    shade = {"top": 0, "left": 1, "right": 2}[face]
    tex = [[None] * 16 for _ in range(16)]
    spots = clusters(rng, 10)
    for t in range(16):
        for s in range(16):
            if face == "top":
                tex[t][s] = (SNOW, 1 if (s, t) in spots else 0)
                continue
            d = drift(s if face == "left" else 15 - s) if kind == "dirt" else 4
            if t < d:
                i = shade + 1 + (1 if t == d - 1 else 0)  # each drift's lower lip a step darker
                tex[t][s] = (SNOW, i)
            elif kind == "dirt":
                tex[t][s] = (DIRT, shade + (1 if (s, t) in spots else 0))
            else:
                streak = (s + t) % 7 in (0, 1) and face == "left"
                crack = face == "right" and s == 6 + (t // 4) and t > 6
                i = shade + 1 - (1 if streak else 0) + (2 if crack else 0)
                tex[t][s] = (ICE, max(0, min(i, len(ICE) - 1)))
    return tex


def draw(kind, seed=7):
    rng = random.Random(seed)
    tex = {f: face_tex(kind, f, rng) for f in ("top", "left", "right")}
    img = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    face_at = {}
    for y in range(32):
        for x in range(32):
            px, py = x + 0.5, y + 0.5
            dx, dy = px - 16, py
            u, v = dy + dx / 2, dy - dx / 2  # top face from (16,0)
            if 0 <= u < 16 and 0 <= v < 16:
                f, s, t = "top", int(u), int(v)
            elif px < 16:  # left face from (0,8)
                s, t = int(px), int(py - 8 - px / 2)
                f = "left" if 0 <= s < 16 and 0 <= t < 16 else None
            else:  # right face from (16,16)
                s, t = int(px - 16), int(py - 16 + (px - 16) / 2)
                f = "right" if 0 <= s < 16 and 0 <= t < 16 else None
            if f:
                ramp, i = tex[f][t][s]
                face_at[x, y] = (ramp, i)
                img.putpixel((x, y), rgb(ramp[i]))
    # coloured outline: edge pixels take a darker step of their own ramp, lighter on the lit (top-left) side
    for (x, y), (ramp, i) in face_at.items():
        n = [(x + a, y + b) in face_at for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1))]
        if not all(n):
            lit = n[2] and (not n[1] or not n[3])  # bottom edges are always the shaded step
            img.putpixel((x, y), rgb(ramp[min(len(ramp) - 1, i + (2 if lit else 3))]))
    return img


if __name__ == "__main__":
    out = Path(sys.argv[1])
    out.mkdir(parents=True, exist_ok=True)
    for kind in ("dirt", "ice"):
        im = draw(kind)
        im.save(out / f"icon_{kind}_32.png")
        im.resize((128, 128), Image.NEAREST).save(out / f"icon_{kind}_128.png")
