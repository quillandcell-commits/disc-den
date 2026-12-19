from PIL import Image, ImageDraw, ImageFont, ImageFilter
import os

RAW = '/mnt/user-data/uploads/Emulator/store-assets/screenshots/raw/'
OUT = '/home/claude/cd_shots/out/'
os.makedirs(OUT, exist_ok=True)
W, H = 1080, 1920
FD = '/usr/share/fonts/opentype/inter/'
def font(w, s): return ImageFont.truetype(FD + f'Inter-{w}.otf', s)

TOP = (17, 21, 46)        # #11152E
BOT = (37, 44, 88)        # #252C58
GOLD = (232, 178, 74)     # #E8B24A
TEAL = (94, 188, 178)     # #5EBCB2
WHITE = (244, 244, 248)
DIM = (176, 180, 204)

def background():
    bg = Image.new('RGB', (1, H))
    for y in range(H):
        t = y / (H - 1)
        bg.putpixel((0, y), tuple(int(TOP[i] + (BOT[i] - TOP[i]) * t) for i in range(3)))
    bg = bg.resize((W, H))
    # soft teal glow behind the phone area
    glow = Image.new('L', (W // 4, H // 4), 0)
    ImageDraw.Draw(glow).ellipse((W // 4 * 0.1, H // 4 * 0.3, W // 4 * 0.9, H // 4 * 0.95), fill=70)
    glow = glow.filter(ImageFilter.GaussianBlur(40)).resize((W, H))
    bg = Image.composite(Image.new('RGB', (W, H), (44, 96, 120)), bg, glow)
    return bg

def rmask(size, r, ss=3):
    w, h = size
    m = Image.new('L', (w * ss, h * ss), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, w * ss - 1, h * ss - 1), r * ss, fill=255)
    return m.resize(size, Image.LANCZOS)

def fit_line(text, maxw, start=96, weight='ExtraBold'):
    s = start
    while s > 40:
        f = font(weight, s)
        if f.getlength(text) <= maxw: return f
        s -= 2
    return font(weight, s)

def caption(img, l1, l2, y=78, maxw=990):
    d = ImageDraw.Draw(img)
    f1 = fit_line(l1, maxw); f2 = fit_line(l2, maxw)
    s = min(f1.size, f2.size); f1 = font('ExtraBold', s); f2 = f1
    for i, (t, c) in enumerate(((l1, WHITE), (l2, GOLD))):
        w = f1.getlength(t)
        d.text(((W - w) / 2, y + i * (s * 1.18)), t, font=f1, fill=c)
    return y + 2 * s * 1.18

def crop_shot(name, top=150, bottom=160):
    im = Image.open(RAW + name).convert('RGB')
    return im.crop((14, top, im.width - 14, im.height - bottom))

def phone(img, shot, cx, top, maxh, maxw=None, bezel=18, radius=58):
    sw, sh = shot.size
    h = int(maxh - 2 * bezel)
    w = round(sw * h / sh)
    if maxw and w + 2 * bezel > maxw:
        w = maxw - 2 * bezel; h = round(sh * w / sw)
    fw, fh = w + 2 * bezel, h + 2 * bezel
    x0 = int(cx - fw / 2); y0 = int(top)
    # shadow
    sh_l = Image.new('L', (W // 4, H // 4), 0)
    ImageDraw.Draw(sh_l).rounded_rectangle(((x0 + 6) / 4, (y0 + 30) / 4, (x0 + fw - 6) / 4, (y0 + fh + 24) / 4), radius / 4, fill=150)
    sh_l = sh_l.filter(ImageFilter.GaussianBlur(9)).resize((W, H))
    img.paste(Image.new('RGB', (W, H), (5, 7, 18)), (0, 0), sh_l)
    # bezel
    frame = Image.new('RGB', (fw, fh), (10, 12, 24))
    img.paste(frame, (x0, y0), rmask((fw, fh), radius))
    edge = Image.new('RGB', (fw - 4, fh - 4), (58, 64, 100))
    inner = Image.new('RGB', (fw - 8, fh - 8), (10, 12, 24))
    img.paste(edge, (x0 + 2, y0 + 2), rmask((fw - 4, fh - 4), radius - 2))
    img.paste(inner, (x0 + 4, y0 + 4), rmask((fw - 8, fh - 8), radius - 4))
    scr = shot.resize((w, h), Image.LANCZOS)
    img.paste(scr, (x0 + bezel, y0 + bezel), rmask((w, h), radius - bezel + 4))
    return (x0 + bezel, y0 + bezel, w / sw)   # screen origin + scale

def ring(img, cx, cy, r, color=GOLD, width=7):
    ss = 3
    r = int(r); pad = r + width + 4
    m = Image.new('L', (pad * 2 * ss, pad * 2 * ss), 0)
    ImageDraw.Draw(m).ellipse(((pad - r) * ss, (pad - r) * ss, (pad + r) * ss, (pad + r) * ss), outline=255, width=width * ss)
    m = m.resize((pad * 2, pad * 2), Image.LANCZOS)
    img.paste(Image.new('RGB', m.size, color), (int(cx - pad), int(cy - pad)), m)

def pill(img, x, y, text, f, fill, fg, padx=30, h=70):
    w = int(f.getlength(text) + 2 * padx)
    img.paste(Image.new('RGB', (w, h), fill), (int(x), int(y)), rmask((w, h), h // 2))
    ImageDraw.Draw(img).text((x + padx, y + h / 2), text, font=f, fill=fg, anchor='lm')
    return w

def feature_shot(n, l1, l2, raw, top=150, bottom=160, marks=()):
    img = background()
    cy = caption(img, l1, l2)
    shot = crop_shot(raw, top, bottom)
    ptop = cy + 40
    ox, oy, sc = phone(img, shot, W / 2, ptop, H - ptop - 60)
    for (x, y, r) in marks:   # device px -> canvas
        ring(img, ox + (x - 14) * sc, oy + (y - top) * sc, r * sc)
    img.save(OUT + n, 'PNG')
    return img

# ---------- 1: hero ----------
def icon_from(raw, box, size, round_r=None, circle=False):
    im = Image.open(RAW + raw).convert('RGB').crop(box).resize((size, size), Image.LANCZOS)
    if circle:
        m = Image.new('L', (size * 3, size * 3), 0); ImageDraw.Draw(m).ellipse((0, 0, size * 3 - 1, size * 3 - 1), fill=255)
        return im, m.resize((size, size), Image.LANCZOS)
    return im, rmask((size, size), round_r or size // 4)

def hero():
    img = background()
    cy = caption(img, 'Your handheld classics', 'all in one den', y=124)
    shot = crop_shot('t10_home.png', 150, 232)
    ptop = cy + 70
    ph = 1130
    phone(img, shot, 40 + 300, ptop, ph, maxw=600)
    feats = [
        (('l02_rewind.png', (395, 1395, 527, 1527)), True,  'Rewind', 'Undo any mistake'),
        (('j02_slots.png', (700, 1395, 1030, 1600)), False, 'Save states', 'Slots with snapshots'),
        (('t10_home.png', (699, 1766, 839, 1906)), False, 'ROM hacks', '.ips .ups .bps'),
        (('o01_linked.png', (846, 66, 946, 156)), False, 'Link cable', 'Trade between saves'),
        (('t10_home.png', (112, 1766, 252, 1906)), False, 'Record & replay', 'Clip your best runs'),
        (('i01.png', (741, 1393, 877, 1529)), True,  'Fast-forward', 'Skip the slow parts'),
        (('t10_home.png', (112, 1472, 252, 1612)), False, 'Smart library', 'Search & sort'),
        (('r07_theme_clean.png', (950, 1852, 1182, 2084)), True, 'Your controls', 'Themes & layouts'),
    ]
    x_icon, x_text = 668, 768
    rowh = ph / len(feats)
    d = ImageDraw.Draw(img)
    ft, fs = font('Bold', 36), font('Medium', 27)
    for i, ((raw, box), circ, t, s) in enumerate(feats):
        yc = ptop + rowh * (i + 0.5)
        if raw == 'j02_slots.png':
            ic = Image.open(RAW + raw).convert('RGB').crop(box).resize((80, 50), Image.LANCZOS)
            img.paste(ic, (x_icon, int(yc - 25)), rmask((80, 50), 10))
        else:
            ic, m = icon_from(raw, box, 80, circle=circ)
            img.paste(ic, (x_icon, int(yc - 40)), m)
        d.text((x_text, yc - 4), t, font=ft, fill=WHITE, anchor='ls')
        d.text((x_text, yc + 6), s, font=fs, fill=DIM, anchor='lt')
    # chips
    fc = font('Bold', 31)
    chips = [('No ads', GOLD, TOP), ('One-time purchase', TEAL, TOP), ('Your games, your files', (58, 66, 120), WHITE)]
    widths = [fc.getlength(c[0]) + 56 for c in chips]
    gap = 18
    total = sum(widths) + gap * 2
    x = (W - total) / 2
    y = ptop + ph + 70
    for (t, bg, fg), w in zip(chips, widths):
        pill(img, x, y, t, fc, bg, fg, padx=28, h=72); x += w + gap
    fl = font('SemiBold', 34)
    line = 'Plays your .gba, .gbc & .gb files  ·  .zip .7z .rar'
    d.text((W / 2, y + 72 + 90), line, font=fl, fill=DIM, anchor='mm')
    img.save(OUT + '01_hero.png', 'PNG')

hero()
feature_shot('02_rewind.png', 'Made a mistake?', 'Just rewind.', 'l02_rewind.png', top=330, bottom=40, marks=[(461, 1461, 92)])
feature_shot('03_save_states.png', 'Save anywhere', 'slots with snapshots', 'j02_slots.png', bottom=90)
feature_shot('04_rom_hacks.png', 'ROM hacks in one tap', '.ips · .ups · .bps', 'w02_longpress.png')
feature_shot('05_library.png', 'Your whole library', 'sorted & searchable', 'w01_library.png')
feature_shot('06_link_cable.png', 'Link cable, built in', 'two saves, one phone', 'o01_linked.png', top=30, bottom=40)
feature_shot('07_recordings.png', 'Record your best runs', 'or save the last 30s', 'x01_recordings.png')
feature_shot('08_controls.png', 'Controls your way', 'themes, sizes, layouts', 'r07_theme_clean.png', top=230, bottom=40)

# contact sheet
files = sorted(f for f in os.listdir(OUT) if f[0].isdigit())
tw, th = 270, 480
sheet = Image.new('RGB', (4 * tw + 5 * 16, 2 * th + 3 * 16), (230, 230, 236))
for i, f in enumerate(files):
    t = Image.open(OUT + f).resize((tw, th), Image.LANCZOS)
    sheet.paste(t, (16 + (i % 4) * (tw + 16), 16 + (i // 4) * (th + 16)))
sheet.save('/home/claude/cd_shots/contact_sheet.png')
print(files)
