exec(open('compose_dd.py').read())
def icon(raw, box, size, shape='round', wh=None):
    im = Image.open(RAW + raw).convert('RGB').crop(box)
    w, h = wh or (size, size)
    im = im.resize((w, h), Image.LANCZOS)
    if shape == 'circle':
        m = Image.new('L', (w * 3, h * 3), 0); ImageDraw.Draw(m).ellipse((0, 0, w * 3 - 1, h * 3 - 1), fill=255)
        return im, m.resize((w, h), Image.LANCZOS)
    return im, rmask((w, h), min(w, h) // 4)

img = gradient(PW, PH, (0.1, 0.3, 0.9, 0.95))
cy = caption_p(img, 'Your disc classics', 'all in one den', y=110)
shot = crop('P_home3.png', 75, 240)
ptop = int(cy + 64); ph = 1130; bez, rad = 18, 58
h = ph - 2 * bez; w = round(shot.width * h / shot.height)
if w + 2 * bez > 600: w = 600 - 2 * bez; h = round(shot.height * w / shot.width)
frame(img, shot, 322 - (w + 2 * bez) // 2, ptop, w, h, bez, rad)
feats = [
    ('P_home3.png', (636, 1282, 760, 1394), 'round', None, 'Resume', 'Right where you left off'),
    ('L_rew.png', (1063, 21, 1190, 147), 'circle', None, 'Rewind', 'Undo any mistake'),
    ('L_ff.png', (1181, 21, 1368, 147), 'round', (96, 66), 'Fast-forward', 'Up to 4× speed'),
    ('p7_states.png', (42, 751, 524, 1113), 'round', (88, 66), 'Save states', 'Snapshots, no limit'),
    ('P_library2.png', (32, 326, 347, 641), 'round', None, 'Multi-disc', 'One tile, one-tap swap'),
    ('L_crt.png', (1035, 375, 1395, 735), 'round', None, 'CRT filters', 'Scanlines & old-TV glow'),
    ('L_rew.png', (135, 510, 483, 858), 'circle', None, 'Controllers', 'Bluetooth & USB, 4 players'),
    ('P_home3.png', (85, 1790, 206, 1911), 'round', None, 'Memory cards', 'Import from other apps'),
]
x_icon, x_text = 640, 744
rowh = ph / len(feats)
d = ImageDraw.Draw(img)
ft, fs = font('Bold', 36), font('Medium', 26)
for i, (raw, box, shape, wh, t, s) in enumerate(feats):
    yc = ptop + rowh * (i + 0.5)
    ic, m = icon(raw, box, 80, shape, wh)
    img.paste(ic, (int(x_icon + (88 - ic.width) / 2), int(yc - ic.height / 2)), m)
    d.text((x_text, yc - 4), t, font=ft, fill=WHITE, anchor='ls')
    sz = 26
    while font('Medium', sz).getlength(s) > PW - x_text - 24: sz -= 1
    d.text((x_text, yc + 6), s, font=font('Medium', sz), fill=DIM, anchor='lt')
fc = font('Bold', 31)
chips = [('No ads', GOLD, NAVY), ('One-time purchase', TEAL, NAVY), ('Your games, your files', (62, 68, 128), WHITE)]
widths = [fc.getlength(c[0]) + 56 for c in chips]; gap = 18
x = (PW - (sum(widths) + 2 * gap)) / 2; y = ptop + ph + 70
for (t, bg, fg), wdt in zip(chips, widths):
    wi = int(wdt); img.paste(Image.new('RGB', (wi, 72), bg), (int(x), int(y)), rmask((wi, 72), 36))
    d.text((x + 28, y + 36), t, font=fc, fill=fg, anchor='lm'); x += wdt + gap
d.text((PW / 2, y + 72 + 90), 'Plays .cue/.bin  .chd  .pbp  .iso  .m3u  ·  .zip  .7z', font=font('SemiBold', 34), fill=DIM, anchor='mm')
img.save(OUT + '01_hero.png')
