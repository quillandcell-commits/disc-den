import importlib.util, sys
spec = importlib.util.spec_from_file_location('c', 'compose.py')
# reuse helpers without re-running compose's main: exec only defs
src = open('compose.py').read().split('# ---------- 1: hero ----------')[0]
g = {}; exec(src, g)
from PIL import Image, ImageDraw, ImageFilter
W, H = 1920, 1080
RAW = g['RAW']; OUT = g['OUT']; font = g['font']; rmask = g['rmask']; ring_fn = g['ring']
TOP, BOT, GOLD, WHITE = g['TOP'], g['BOT'], g['GOLD'], g['WHITE']

def bg():
    b = Image.new('RGB', (1, H))
    for y in range(H):
        t = y / (H - 1)
        b.putpixel((0, y), tuple(int(TOP[i] + (BOT[i] - TOP[i]) * t) for i in range(3)))
    b = b.resize((W, H))
    glow = Image.new('L', (W // 4, H // 4), 0)
    ImageDraw.Draw(glow).ellipse((W/4*0.15, H/4*0.35, W/4*0.85, H/4*1.05), fill=70)
    glow = glow.filter(ImageFilter.GaussianBlur(36)).resize((W, H))
    return Image.composite(Image.new('RGB', (W, H), (44, 96, 120)), b, glow)

def caption(img, a, b_, y=58):
    d = ImageDraw.Draw(img)
    s = 84
    while True:
        f = font('ExtraBold', s)
        w = f.getlength(a + ' ') + f.getlength(b_)
        if w <= 1760 or s < 50: break
        s -= 2
    x = (W - w) / 2
    d.text((x, y), a + ' ', font=f, fill=WHITE)
    d.text((x + f.getlength(a + ' '), y), b_, font=f, fill=GOLD)
    return y + s * 1.2

def shot(name, l1, l2, raw, marks=()):
    img = bg()
    cy = caption(img, l1, l2)
    s = Image.open(RAW + raw).convert('RGB')
    bez, rad = 16, 46
    top = int(cy + 34)
    maxh = H - top - 46
    h = maxh - 2 * bez; w = round(s.width * h / s.height)
    if w + 2 * bez > W - 80:
        w = W - 80 - 2 * bez; h = round(s.height * w / s.width)
    fw, fh = w + 2 * bez, h + 2 * bez
    x0 = (W - fw) // 2; y0 = top
    sh_l = Image.new('L', (W // 4, H // 4), 0)
    ImageDraw.Draw(sh_l).rounded_rectangle(((x0 + 6) / 4, (y0 + 26) / 4, (x0 + fw - 6) / 4, (y0 + fh + 20) / 4), rad / 4, fill=150)
    sh_l = sh_l.filter(ImageFilter.GaussianBlur(8)).resize((W, H))
    img.paste(Image.new('RGB', (W, H), (5, 7, 18)), (0, 0), sh_l)
    img.paste(Image.new('RGB', (fw, fh), (10, 12, 24)), (x0, y0), rmask((fw, fh), rad))
    img.paste(Image.new('RGB', (fw - 4, fh - 4), (58, 64, 100)), (x0 + 2, y0 + 2), rmask((fw - 4, fh - 4), rad - 2))
    img.paste(Image.new('RGB', (fw - 8, fh - 8), (10, 12, 24)), (x0 + 4, y0 + 4), rmask((fw - 8, fh - 8), rad - 4))
    sc = w / s.width
    img.paste(s.resize((w, h), Image.LANCZOS), (x0 + bez, y0 + bez), rmask((w, h), rad - bez + 4))
    for (x, y, r) in marks:
        ring_fn(img, x0 + bez + x * sc, y0 + bez + y * sc, r * sc)
    img.save(OUT + name, 'PNG')

shot('L1_rewind.png', 'Made a mistake?', 'Just rewind.', 'L04_rew.png', marks=[(1068, 69, 66)])
shot('L2_link_cable.png', 'Link cable, built in:', 'two saves, one phone', 'L07_link.png')
shot('L3_controls.png', 'Controls your way:', 'themes, sizes, layouts', 'L13_teal_panel.png')
sheet = Image.new('RGB', (3 * 600 + 4 * 16, 338 + 32), (230, 230, 236))
for i, f in enumerate(['L1_rewind.png', 'L2_link_cable.png', 'L3_controls.png']):
    sheet.paste(Image.open(OUT + f).resize((600, 338), Image.LANCZOS), (16 + i * 616, 16))
sheet.save('/home/claude/cd_shots/land_sheet.png')
