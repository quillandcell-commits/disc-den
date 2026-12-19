#!/usr/bin/env python3
"""
Builds ps1emu_selftest.exe: a tiny, original PS1 homebrew program (PS-X EXE)
used by the Phase 1 boot tests and the in-app "Run self-test" button.

Written from scratch for this project and released as CC0 / public domain, so it
is safe to ship inside the app. It contains no Sony code and no BIOS.

What it does (no BIOS calls, so it runs on the built-in HLE BIOS):
  * GPU: sets 320x240 NTSC, fills the screen RED and draws a BLUE 64x80 box
         at x=128..191, y=80..159, then turns the display on.
  * SPU: uploads one looping ADPCM block (a square wave) and keys on voice 0
         at full volume, producing a steady ~394 Hz tone.
  * then spins forever.

Usage:  python3 tools/make_test_exe.py <output.exe> [--bg 0xRRGGBB] [--box 0xRRGGBB]
"""
import argparse
import struct
import sys

ap = argparse.ArgumentParser()
ap.add_argument("out", nargs="?", default="ps1emu_selftest.exe")
ap.add_argument("--bg", default="0xFF0000", help="background colour 0xRRGGBB")
ap.add_argument("--box", default="0x0000FF", help="centre box colour 0xRRGGBB")
args = ap.parse_args()


def gp0_fill(rgb):  # GP0(02h) wants 0xBBGGRR
    r, g, b = (rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF
    return 0x02000000 | (b << 16) | (g << 8) | r


LOAD_ADDR = 0x80010000
T0, T1 = 8, 9  # MIPS registers $t0, $t1


def lui(rt, imm):        return (0x0F << 26) | (rt << 16) | (imm & 0xFFFF)
def ori(rt, rs, imm):    return (0x0D << 26) | (rs << 21) | (rt << 16) | (imm & 0xFFFF)
def sw(rt, off, base):   return (0x2B << 26) | (base << 21) | (rt << 16) | (off & 0xFFFF)
def sh(rt, off, base):   return (0x29 << 26) | (base << 21) | (rt << 16) | (off & 0xFFFF)
def j(addr):             return (0x02 << 26) | ((addr >> 2) & 0x03FFFFFF)
NOP = 0


code = []


def li(reg, value):
    code.append(lui(reg, value >> 16))
    code.append(ori(reg, reg, value & 0xFFFF))


def store32(value, io_off):
    li(T1, value)
    code.append(sw(T1, io_off, T0))


def store16(value, io_off):
    li(T1, value)
    code.append(sh(T1, io_off, T0))


GP0, GP1 = 0x1810, 0x1814

code.append(lui(T0, 0x1F80))            # $t0 = 0x1F800000 (I/O base)

# ---- GPU ---------------------------------------------------------------------
store32(0x00000000, GP1)                # reset GPU
store32(0x08000001, GP1)                # display mode: 320x240, NTSC, 15-bit
store32(0x06C60260, GP1)                # horizontal display range
store32(0x07042018, GP1)                # vertical display range
store32(0x05000000, GP1)                # display start = VRAM (0,0)
store32(0xE1000400, GP0)                # draw mode: allow drawing to displayed area
store32(0xE3000000, GP0)                # drawing area top-left (0,0)
store32(0xE403BD3F, GP0)                # drawing area bottom-right (319,239)
store32(0xE5000000, GP0)                # drawing offset (0,0)
# fill whole screen (default red)
store32(gp0_fill(int(args.bg, 16)), GP0); store32(0x00000000, GP0); store32(0x00F00140, GP0)
# centre box at (128,80), 64x80 (default blue)
store32(gp0_fill(int(args.box, 16)), GP0); store32(0x00500080, GP0); store32(0x00500040, GP0)
store32(0x03000000, GP1)                # display enable

# ---- SPU ---------------------------------------------------------------------
store16(0x0000, 0x1DAA)                 # SPUCNT off while we upload
store16(0x0004, 0x1DAC)                 # transfer control: normal
store16(0x0200, 0x1DA6)                 # transfer address = 0x1000 bytes (units of 8)
# one ADPCM block: shift 0 / filter 0, flags 0x07 (loop start+repeat+end => loops itself),
# 14 samples of +7 then 14 samples of -8 (a square wave)
for hw in (0x0700, 0x7777, 0x7777, 0x7777, 0x8877, 0x8888, 0x8888, 0x8888):
    store16(hw, 0x1DA8)                 # SPU data FIFO
store16(0xC000, 0x1DAA)                 # SPUCNT: enable + unmute
store16(0x3FFF, 0x1D80)                 # main volume L
store16(0x3FFF, 0x1D82)                 # main volume R
store16(0x3FFF, 0x1C00)                 # voice 0 volume L
store16(0x3FFF, 0x1C02)                 # voice 0 volume R
store16(0x0400, 0x1C04)                 # pitch: 11025 Hz -> 28-sample loop ~394 Hz
store16(0x0200, 0x1C06)                 # start address (units of 8 bytes)
store16(0x000F, 0x1C08)                 # ADSR1: fastest attack, sustain level max
store16(0x0000, 0x1C0A)                 # ADSR2: hold at sustain
store16(0x0001, 0x1D88)                 # KEY ON voice 0
store16(0x0000, 0x1D8A)

# ---- spin forever ------------------------------------------------------------------
loop_addr = LOAD_ADDR + len(code) * 4
code.append(j(loop_addr))
code.append(NOP)

text = b"".join(struct.pack("<I", w) for w in code)
text += b"\0" * (-len(text) % 2048)     # size must be a multiple of 2048

header = bytearray(2048)
header[0:8] = b"PS-X EXE"
struct.pack_into("<I", header, 0x10, LOAD_ADDR)   # initial PC
struct.pack_into("<I", header, 0x14, 0)           # initial GP
struct.pack_into("<I", header, 0x18, LOAD_ADDR)   # load address
struct.pack_into("<I", header, 0x1C, len(text))   # text size
struct.pack_into("<I", header, 0x30, 0x801FFFF0)  # initial SP
header[0x4C:0x4C + 26] = b"ps1emu self-test (CC0)\0\0\0\0"

out = args.out
with open(out, "wb") as f:
    f.write(bytes(header) + text)
print(f"wrote {out}: {2048 + len(text)} bytes, {len(code)} instructions")
