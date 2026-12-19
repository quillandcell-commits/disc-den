#!/usr/bin/env python3
"""
Builds original (CC0) PS1-format test discs from the self-test homebrew, for the
desktop format tests. Nothing here is copyrighted game data.

  out/
    Test Game (Disc 1).cue / .bin   raw MODE2/2352 sectors, boots PSX.EXE via SYSTEM.CNF
    Test Game (Disc 2).cue / .bin   same, different colours (green bg / yellow box)
    Test Game (Disc 1).chd, (Disc 2).chd    (if chdman is installed)
    Test Game.m3u                   lists both .cue files (relative)

Needs: python3, genisoimage (or mkisofs); chdman optional.
Usage: python3 tools/make_test_discs.py <out_dir>
"""
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
DISCS = [("Test Game (Disc 1)", "0xFF0000", "0x0000FF"),
         ("Test Game (Disc 2)", "0x00FF00", "0xFFFF00")]


def bcd(n):
    return ((n // 10) << 4) | (n % 10)


def iso_to_mode2_raw(iso_bytes):
    """2048-byte sectors -> 2352-byte MODE2 Form1 sectors (EDC/ECC left zero: emulators don't check)."""
    out = bytearray()
    sync = b"\x00" + b"\xFF" * 10 + b"\x00"
    for i in range(len(iso_bytes) // 2048):
        lba = i + 150
        m, s, f = lba // (60 * 75), (lba // 75) % 60, lba % 75
        out += sync + bytes([bcd(m), bcd(s), bcd(f), 2])
        out += bytes([0, 0, 8, 0, 0, 0, 8, 0])          # subheader: data, form 1
        out += iso_bytes[i * 2048:(i + 1) * 2048]
        out += b"\x00" * 280                             # EDC + ECC
    return bytes(out)


def main(out_dir):
    os.makedirs(out_dir, exist_ok=True)
    mkiso = shutil.which("genisoimage") or shutil.which("mkisofs")
    if not mkiso:
        sys.exit("genisoimage/mkisofs not found")
    for name, bg, box in DISCS:
        with tempfile.TemporaryDirectory() as tmp:
            root = os.path.join(tmp, "root")
            os.makedirs(root)
            subprocess.check_call([sys.executable, os.path.join(HERE, "make_test_exe.py"),
                                   os.path.join(root, "PSX.EXE"), "--bg", bg, "--box", box],
                                  stdout=subprocess.DEVNULL)
            with open(os.path.join(root, "SYSTEM.CNF"), "w", newline="") as f:
                f.write("BOOT = cdrom:\\PSX.EXE;1\r\nTCB = 4\r\nEVENT = 10\r\nSTACK = 801FFFF0\r\n")
            iso = os.path.join(tmp, "d.iso")
            subprocess.check_call([mkiso, "-quiet", "-o", iso, "-V", "DISCDEN_TEST", "-iso-level", "1", root])
            raw = iso_to_mode2_raw(open(iso, "rb").read())
        # pad to at least 300 sectors so the image looks like a plausible disc
        raw += b"\x00" * max(0, 300 * 2352 - len(raw))
        with open(os.path.join(out_dir, name + ".bin"), "wb") as f:
            f.write(raw)
        with open(os.path.join(out_dir, name + ".cue"), "w", newline="\n") as f:
            f.write(f'FILE "{name}.bin" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\n')
        chdman = shutil.which("chdman")
        if chdman:
            subprocess.check_call([chdman, "createcd", "-f", "-i", os.path.join(out_dir, name + ".cue"),
                                   "-o", os.path.join(out_dir, name + ".chd")],
                                  stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    with open(os.path.join(out_dir, "Test Game.m3u"), "w", newline="\n") as f:
        f.write("".join(n + ".cue\n" for n, _, _ in DISCS))
    print("test discs in", out_dir, sorted(os.listdir(out_dir)))


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "test_discs")
