# Disc Den store screenshots (adapted from Cartridge Den's compose.py / compose_landscape.py)
from PIL import Image, ImageDraw, ImageFont, ImageFilter
import os, sys
RAW = sys.argv[1] if len(sys.argv) > 1 else '/mnt/user-data/uploads/PS1 Emulator/store-assets/screenshots/raw/'
OUT = '/home/claude/dd/out/'
os.makedirs(OUT, exist_ok=True)
FD = '/usr/share/fonts/opentype/inter/'
def font(w, s): return ImageFont.truetype(FD + f'Inter-{w}.otf', s)

# Disc Den icon colours: night navy, the den's gold window, teal face button
TOP = (19, 21, 56)        # #131538
BOT = (40, 44, 100)       # #282C64
GLOW = (36, 92, 104)
GOLD = (233, 165, 49)     # #E9A531
TEAL = (63, 166, 160)     # #3FA6A0
NAVY = (23, 26, 66)       # #171A42
WHITE = (244, 244, 248)
DIM = (178, 182, 208)

def gradient(W, H, glow_box):
    bg = Image.new('RGB', (1, H))
    for y in range(H):
        t = y / (H - 1)
        bg.putpixel((0, y), tuple(int(TOP[i] + (BOT[i] - TOP[i]) * t) for i in range(3)))
    bg = bg.resize((W, H))
    glow = Image.new('L', (W // 4, H // 4), 0)
    x0, y0, x1, y1 = glow_box
    ImageDraw.Draw(glow).ellipse((W / 4 * x0, H / 4 * y0, W / 4 * x1, H / 4 * y1), fill=70)
    glow = glow.filter(ImageFilter.GaussianBlur(40)).resize((W, H))
    return Image.composite(Image.new('RGB', (W, H), GLOW), bg, glow)

def rmask(size, r, ss=3):
    w, h = size
    m = Image.new('L', (w * ss, h * ss), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, w * ss - 1, h * ss - 1), r * ss, fill=255)
    return m.resize(size, Image.LANCZOS)

def ring(img, cx, cy, r, color=GOLD, width=7):
    ss = 3; r = int(r); pad = r + width + 4
    m = Image.new('L', (pad * 2 * ss, pad * 2 * ss), 0)
    ImageDraw.Draw(m).ellipse(((pad - r) * ss, (pad - r) * ss, (pad + r) * ss, (pad + r) * ss), outline=255, width=width * ss)
    m = m.resize((pad * 2, pad * 2), Image.LANCZOS)
    img.paste(Image.new('RGB', m.size, color), (int(cx - pad), int(cy - pad)), m)

def frame(img, shot, x0, y0, w, h, bez, rad):
    W, H = img.size
    fw, fh = w + 2 * bez, h + 2 * bez
    sh_l = Image.new('L', (W // 4, H // 4), 0)
    ImageDraw.Draw(sh_l).rounded_rectangle(((x0 + 6) / 4, (y0 + 28) / 4, (x0 + fw - 6) / 4, (y0 + fh + 22) / 4), rad / 4, fill=150)
    sh_l = sh_l.filter(ImageFilter.GaussianBlur(9)).resize((W, H))
    img.paste(Image.new('RGB', (W, H), (5, 6, 18)), (0, 0), sh_l)
    img.paste(Image.new('RGB', (fw, fh), (10, 11, 26)), (x0, y0), rmask((fw, fh), rad))
    img.paste(Image.new('RGB', (fw - 4, fh - 4), (62, 66, 112)), (x0 + 2, y0 + 2), rmask((fw - 4, fh - 4), rad - 2))
    img.paste(Image.new('RGB', (fw - 8, fh - 8), (10, 11, 26)), (x0 + 4, y0 + 4), rmask((fw - 8, fh - 8), rad - 4))
    img.paste(shot.resize((w, h), Image.LANCZOS), (x0 + bez, y0 + bez), rmask((w, h), rad - bez + 4))

# ---------------------------------------------------------------- portrait 1080x1920
PW, PH = 1080, 1920
def fit(text, maxw, start=96, weight='ExtraBold'):
    s = start
    while s > 40 and font(weight, s).getlength(text) > maxw: s -= 2
    return s

def caption_p(img, l1, l2, y=78, maxw=990):
    d = ImageDraw.Draw(img)
    s = min(fit(l1, maxw), fit(l2, maxw)); f = font('ExtraBold', s)
    for i, (t, c) in enumerate(((l1, WHITE), (l2, GOLD))):
        d.text(((PW - f.getlength(t)) / 2, y + i * s * 1.18), t, font=f, fill=c)
    return y + 2 * s * 1.18

def crop(name, top, bottom, side=0):
    im = Image.open(RAW + name).convert('RGB')
    return im.crop((side, top, im.width - side, im.height - bottom))

def portrait(n, l1, l2, raw, top=130, bottom=110, marks=()):
    img = gradient(PW, PH, (0.1, 0.3, 0.9, 0.95))
    cy = caption_p(img, l1, l2)
    shot = crop(raw, top, bottom)
    ptop = int(cy + 40); bez, rad = 18, 58
    h = PH - ptop - 60 - 2 * bez; w = round(shot.width * h / shot.height)
    if w + 2 * bez > PW - 110:   # wide crops: fit the width instead, centred in the space left
        w = PW - 110 - 2 * bez; nh = round(shot.height * w / shot.width); ptop += (h - nh) // 2; h = nh
    x0 = (PW - w - 2 * bez) // 2
    frame(img, shot, x0, ptop, w, h, bez, rad)
    sc = w / shot.width
    for m in marks:
        if len(m) == 3: ring(img, x0 + bez + m[0] * sc, ptop + bez + (m[1] - top) * sc, m[2] * sc)
        else:   # (x0, y0, x1, y1) box in device px
            bx = [x0 + bez + m[0] * sc, ptop + bez + (m[1] - top) * sc, x0 + bez + m[2] * sc, ptop + bez + (m[3] - top) * sc]
            ss = 3; bw, bh = int(bx[2] - bx[0]) + 20, int(bx[3] - bx[1]) + 20
            mk = Image.new('L', (bw * ss, bh * ss), 0)
            ImageDraw.Draw(mk).rounded_rectangle((10 * ss, 10 * ss, (bw - 10) * ss, (bh - 10) * ss), 26 * ss, outline=255, width=7 * ss)
            mk = mk.resize((bw, bh), Image.LANCZOS)
            img.paste(Image.new('RGB', (bw, bh), GOLD), (int(bx[0]) - 10, int(bx[1]) - 10), mk)
    img.save(OUT + n); return img

# ---------------------------------------------------------------- landscape 1920x1080
LW, LH = 1920, 1080
def landscape(n, a, b, raw, marks=()):
    img = gradient(LW, LH, (0.15, 0.35, 0.85, 1.05))
    d = ImageDraw.Draw(img)
    s = 84
    while True:
        f = font('ExtraBold', s); w = f.getlength(a + ' ') + f.getlength(b)
        if w <= 1760 or s < 50: break
        s -= 2
    x = (LW - w) / 2; y = 58
    d.text((x, y), a + ' ', font=f, fill=WHITE); d.text((x + f.getlength(a + ' '), y), b, font=f, fill=GOLD)
    shot = Image.open(RAW + raw).convert('RGB')
    top = int(y + s * 1.2 + 34); bez, rad = 16, 46
    h = LH - top - 46 - 2 * bez; w = round(shot.width * h / shot.height)
    if w + 2 * bez > LW - 80: w = LW - 80 - 2 * bez; h = round(shot.height * w / shot.width)
    x0 = (LW - w - 2 * bez) // 2
    frame(img, shot, x0, top, w, h, bez, rad)
    sc = w / shot.width
    for (mx, my, r) in marks: ring(img, x0 + bez + mx * sc, top + bez + my * sc, r * sc)
    img.save(OUT + n); return img
