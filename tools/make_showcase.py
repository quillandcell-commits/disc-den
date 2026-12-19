#!/usr/bin/env python3
"""
Builds ORIGINAL (CC0) showcase "games" for store screenshots: small PS1 programs that draw
attractive static scenes with the real PS1 GPU (gouraud polygons, lines, rectangles), packed
as real disc images (.cue/.bin, .chd, multi-disc .m3u) so the library, multi-disc grouping
and disc swap can be shown honestly. No Sony code, no BIOS, no commercial game content.

Usage: python3 tools/make_showcase.py <out_dir> [--exe-only]
"""
import math
import os
import shutil
import struct
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
LOAD = 0x80010000
T0, T1 = 8, 9


# ---------------------------------------------------------------- tiny MIPS emitter
def lui(rt, imm): return (0x0F << 26) | (rt << 16) | (imm & 0xFFFF)
def ori(rt, rs, imm): return (0x0D << 26) | (rs << 21) | (rt << 16) | (imm & 0xFFFF)
def sw(rt, off, base): return (0x2B << 26) | (base << 21) | (rt << 16) | (off & 0xFFFF)
def j(addr): return (0x02 << 26) | ((addr >> 2) & 0x03FFFFFF)


def build_exe(gp0_words, path):
    code = [lui(T0, 0x1F80)]

    def put(value, off):
        code.extend([lui(T1, value >> 16), ori(T1, T1, value & 0xFFFF), sw(T1, off, T0)])

    GP0, GP1 = 0x1810, 0x1814
    for v in (0x00000000, 0x08000001, 0x06C60260, 0x07042018, 0x05000000):
        put(v, GP1)
    for v in (0xE1000600, 0xE3000000, 0xE403BD3F, 0xE5000000):   # dither on, draw area 320x240
        put(v, GP0)
    for w in gp0_words:
        put(w & 0xFFFFFFFF, GP0)
    put(0x03000000, GP1)                                           # display on
    loop = LOAD + len(code) * 4
    code.extend([j(loop), 0])
    text = b"".join(struct.pack("<I", w) for w in code)
    text += b"\0" * (-len(text) % 2048)
    hdr = bytearray(2048)
    hdr[0:8] = b"PS-X EXE"
    struct.pack_into("<IIII", hdr, 0x10, LOAD, 0, LOAD, len(text))
    struct.pack_into("<I", hdr, 0x30, 0x801FFFF0)
    hdr[0x4C:0x4C + 22] = b"Disc Den showcase CC0\0"
    with open(path, "wb") as f:
        f.write(bytes(hdr) + text)


# ---------------------------------------------------------------- GPU helpers
def col(rgb): r, g, b = (rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255; return (b << 16) | (g << 8) | r
def vx(x, y): return ((int(y) & 0xFFFF) << 16) | (int(x) & 0xFFFF)


def gquad(p, c):       # gouraud quad: p = 4 (x,y), c = 4 colours; order TL TR BL BR
    w = []
    for i in range(4):
        w += [(0x38000000 if i == 0 else 0) | col(c[i]), vx(*p[i])]
    return w


def gtri(p, c):
    w = []
    for i in range(3):
        w += [(0x30000000 if i == 0 else 0) | col(c[i]), vx(*p[i])]
    return w


def tri(p, c): return [0x20000000 | col(c)] + [vx(*q) for q in p]
def line(a, b, c): return [0x40000000 | col(c), vx(*a), vx(*b)]
def rect(x, y, w, h, c): return [0x60000000 | col(c), vx(x, y), (h << 16) | w]
def vgrad(x0, y0, x1, y1, top, bot): return gquad([(x0, y0), (x1, y0), (x0, y1), (x1, y1)], [top, top, bot, bot])


def disc(cx, cy, r, inner, outer, n=24):
    w = []
    for i in range(n):
        a0, a1 = 2 * math.pi * i / n, 2 * math.pi * (i + 1) / n
        w += gtri([(cx, cy), (cx + r * math.cos(a0), cy + r * math.sin(a0)), (cx + r * math.cos(a1), cy + r * math.sin(a1))],
                  [inner, outer, outer])
    return w


# ---------------------------------------------------------------- scenes
def neon_highway(pal=0):
    sky = [(0x1A0B3D, 0xFF6A3D), (0x05203A, 0x26D0CE)][pal]
    w = vgrad(0, 0, 320, 150, sky[0], sky[1])
    w += disc(160, 128, 52, 0xFFE27A, 0xFF4F8B, 32)
    for i, y in enumerate(range(104, 150, 8)):            # sun stripes
        w += rect(100, y + i, 120, 2 + i // 2, sky[1])
    for x0, h, c in ((0, 40, 0x2A0F4F), (60, 62, 0x37136A), (150, 48, 0x2A0F4F), (230, 70, 0x37136A), (290, 44, 0x2A0F4F)):
        w += tri([(x0 - 60, 150), (x0 + 15, 150 - h), (x0 + 90, 150)], c)
    w += vgrad(0, 150, 320, 240, 0x170530, 0x05010D)
    for i in range(11):                                   # perspective grid
        y = 150 + int(90 * (i / 10) ** 1.8)
        w += line((0, y), (319, y), 0xE040FB)
    for i in range(-10, 11):
        w += line((160 + i * 6, 150), (160 + i * 44, 239), 0xE040FB)
    w += gquad([(150, 150), (170, 150), (60, 239), (260, 239)], [0x3A1060] * 2 + [0x120420] * 2)   # road
    for k in range(5):
        y = 158 + k * k * 4
        w += rect(158 - k, y, 4 + 2 * k, 3 + k, 0xFFE27A)
    return w


def crystal_caverns(pal=0):
    base = [(0x041A2E, 0x0B4F6C), (0x1B0526, 0x5A1A6C)][pal]
    w = vgrad(0, 0, 320, 240, base[0], base[1])
    import random
    rnd = random.Random(7 + pal)
    for _ in range(26):                                    # crystals
        x = rnd.randint(-10, 330); h = rnd.randint(30, 120); wd = rnd.randint(10, 26)
        top = rnd.choice([0xB8F3FF, 0x7CF0E0, 0xC9A7FF, 0x8FD3FF])
        bot = 0x0D2238 if pal == 0 else 0x2A0A3A
        floor = rnd.choice([True, False])
        if floor:
            w += gtri([(x - wd, 240), (x + wd, 240), (x + rnd.randint(-6, 6), 240 - h)], [bot, bot, top])
        else:
            w += gtri([(x - wd, 0), (x + wd, 0), (x + rnd.randint(-6, 6), h)], [bot, bot, top])
    w += disc(160, 120, 26, 0xFFFFFF, 0x2BD9FF, 28)        # glowing orb
    for k in range(8):
        a = k * math.pi / 4
        w += line((160 + 30 * math.cos(a), 120 + 30 * math.sin(a)), (160 + 48 * math.cos(a), 120 + 48 * math.sin(a)), 0x9BF6FF)
    return w


def pixel_meadow(pal=0):
    sky = [(0x5EC8FF, 0xCFF3FF), (0xFF9A5A, 0xFFE0A3)][pal]
    w = vgrad(0, 0, 320, 170, sky[0], sky[1])
    w += disc(262, 46, 22, 0xFFFDE7, 0xFFD54A, 20)
    for cx, cy in ((60, 40), (150, 62), (220, 30)):          # clouds
        for dx, dy, r in ((0, 0, 14), (14, -6, 16), (30, 0, 13)):
            w += disc(cx + dx, cy + dy, r, 0xFFFFFF, 0xE8F4FF, 12)
    w += gquad([(0, 120), (180, 95), (0, 240), (180, 240)], [0x5FBF4A, 0x8ED65C, 0x2F7A2B, 0x2F7A2B])
    w += gquad([(140, 110), (320, 125), (140, 240), (320, 240)], [0x7ACB52, 0x5FB646, 0x2C6E28, 0x2C6E28])
    w += vgrad(0, 200, 320, 240, 0x4E9A3A, 0x2D5E24)
    for x in (70, 236):                                       # trees
        w += rect(x - 4, 150, 8, 30, 0x6B3F22)
        w += disc(x, 140, 22, 0x6FD45A, 0x2F7A2B, 16)
    for i in range(14):                                       # flowers
        x = 12 + i * 22; y = 210 + (i * 7) % 18
        w += rect(x, y, 4, 4, [0xFF5A8A, 0xFFE04A, 0xFFFFFF][i % 3])
    return w


def starlight_saga(disc_no):
    sky = (0x02030F, 0x13204A) if disc_no == 1 else (0x0B0214, 0x3A0F3F)
    w = vgrad(0, 0, 320, 240, sky[0], sky[1])
    import random
    rnd = random.Random(disc_no)
    for _ in range(90):
        w += rect(rnd.randint(0, 318), rnd.randint(0, 200), 1 + (rnd.random() < 0.15), 1, 0xFFFFFF)
    planet = (0xFFB36B, 0x7A2E12) if disc_no == 1 else (0x9BE7FF, 0x1C3F8F)
    w += disc(230 if disc_no == 1 else 90, 90, 48, planet[0], planet[1], 32)
    w += gquad([(0, 190), (320, 175), (0, 240), (320, 240)], [0x1A1A2E, 0x24243E, 0x0A0A14, 0x0A0A14])
    # little ship
    sx, sy = (110, 150) if disc_no == 1 else (210, 140)
    w += gtri([(sx - 18, sy + 8), (sx + 22, sy), (sx - 18, sy - 8)], [0x6E7BFF, 0xFFFFFF, 0x6E7BFF])
    w += gtri([(sx - 18, sy + 4), (sx - 34, sy), (sx - 18, sy - 4)], [0xFFE27A, 0xFF4F8B, 0xFFE27A])
    return w


GAMES = [
    ("Neon Highway", "chd", lambda: neon_highway(0)),
    ("Neon Highway 2 Turbo", "cue", lambda: neon_highway(1)),
    ("Crystal Caverns", "chd", lambda: crystal_caverns(0)),
    ("Crystal Caverns Deep", "cue", lambda: crystal_caverns(1)),
    ("Pixel Meadow", "chd", lambda: pixel_meadow(0)),
    ("Pixel Meadow Sunset", "chd", lambda: pixel_meadow(1)),
    ("Starlight Saga (Disc 1)", "chd", lambda: starlight_saga(1)),
    ("Starlight Saga (Disc 2)", "chd", lambda: starlight_saga(2)),
]


def bcd(n): return ((n // 10) << 4) | (n % 10)


def to_raw(iso):
    out = bytearray()
    for i in range(len(iso) // 2048):
        lba = i + 150
        out += b"\x00" + b"\xFF" * 10 + b"\x00" + bytes([bcd(lba // 4500), bcd((lba // 75) % 60), bcd(lba % 75), 2])
        out += bytes([0, 0, 8, 0, 0, 0, 8, 0]) + iso[i * 2048:(i + 1) * 2048] + b"\x00" * 280
    out += b"\x00" * max(0, 300 * 2352 - len(out))
    return bytes(out)


def main(out, exe_only=False):
    os.makedirs(out, exist_ok=True)
    mkiso = shutil.which("genisoimage") or shutil.which("mkisofs")
    chdman = shutil.which("chdman")
    for name, fmt, scene in GAMES:
        with tempfile.TemporaryDirectory() as t:
            root = os.path.join(t, "r"); os.makedirs(root)
            exe = os.path.join(root, "PSX.EXE")
            build_exe(scene(), exe)
            if exe_only:
                shutil.copy(exe, os.path.join(out, name + ".exe")); continue
            with open(os.path.join(root, "SYSTEM.CNF"), "w", newline="") as f:
                f.write("BOOT = cdrom:\\PSX.EXE;1\r\nTCB = 4\r\nEVENT = 10\r\nSTACK = 801FFFF0\r\n")
            iso = os.path.join(t, "d.iso")
            subprocess.check_call([mkiso, "-quiet", "-o", iso, "-V", "DISCDEN_DEMO", "-iso-level", "1", root])
            raw = to_raw(open(iso, "rb").read())
            bin_, cue = os.path.join(t, name + ".bin"), os.path.join(t, name + ".cue")
            open(bin_, "wb").write(raw)
            open(cue, "w", newline="\n").write(f'FILE "{name}.bin" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\n')
            if fmt == "chd" and chdman:
                subprocess.check_call([chdman, "createcd", "-f", "-i", cue, "-o", os.path.join(out, name + ".chd")],
                                      stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            else:
                shutil.copy(bin_, out); shutil.copy(cue, out)
    print("showcase written to", out, sorted(os.listdir(out)))


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "showcase", "--exe-only" in sys.argv)
