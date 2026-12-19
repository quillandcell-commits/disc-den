"""Builds captioned Google Play screenshots from raw device captures.

Usage: python make_store_shots.py <raw-shots dir> <out dir>
Portrait shots -> 1080x1920, landscape shots -> 1920x1080. Navy + gold, matching the icon.
"""
import sys, os
from PIL import Image, ImageDraw, ImageFilter, ImageFont

F = "/usr/share/fonts/truetype/google-fonts/ofl/firasans/"
NAVY = (23, 26, 66)
NAVY_DEEP = (11, 13, 36)
GLOW = (60, 90, 200)
GOLD = (233, 165, 49)
WHITE = (240, 243, 250)
MUTED = (160, 170, 200)

SHOTS = [
    ("01_library.png", "Your games, beautifully organized",
     "Point it at a folder. Every .cue, .chd, .bin and .m3u shows up."),
    ("02_neon_landscape.png", "Feels like the real controller",
     "Analog sticks, rumble, and Bluetooth or USB gamepads"),
    ("03_pixel_portrait.png", "Portrait or landscape",
     "Play one-handed on the couch or go full screen"),
    ("04_swap_disc.png", "Multi-disc games, handled",
     "Swap discs in one tap. Back up your memory cards."),
    ("05_save_states.png", "Save anywhere",
     "Snapshot save states, plus pick up right where you left off"),
    ("06_crystal_crt.png", "That old-TV glow",
     "CRT and scanline filters, fast-forward and rewind"),
]
FOOTNOTE = "Zero ads. Bring your own games. Games shown are original demos."


def font(name, size):
    return ImageFont.truetype(F + name, size)


def background(w, h):
    bg = Image.new("RGB", (w, h), NAVY_DEEP)
    top = Image.new("RGB", (w, h), NAVY)
    mask = Image.linear_gradient("L").resize((w, h)).point(lambda v: 255 - v)
    bg.paste(top, (0, 0), mask)
    glow = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(glow)
    r = int(max(w, h) * 0.45)
    cx, cy = int(w * 0.5), int(h * 0.62)
    d.ellipse((cx - r, cy - r, cx + r, cy + r), fill=GLOW + (90,))
    glow = glow.filter(ImageFilter.GaussianBlur(r // 2))
    bg = Image.alpha_composite(bg.convert("RGBA"), glow)
    return bg


def rounded(img, radius):
    m = Image.new("L", img.size, 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, img.width - 1, img.height - 1), radius, fill=255)
    out = img.convert("RGBA")
    out.putalpha(m)
    return out


def phone(shot, target_h=None, target_w=None):
    """Wraps a screenshot in a simple dark bezel with a soft shadow."""
    if target_h:
        s = target_h / shot.height
    else:
        s = target_w / shot.width
    shot = shot.resize((round(shot.width * s), round(shot.height * s)), Image.LANCZOS)
    short = min(shot.size)
    bez = max(10, short // 40)
    rad = short // 9
    body = Image.new("RGBA", (shot.width + 2 * bez, shot.height + 2 * bez), (0, 0, 0, 0))
    ImageDraw.Draw(body).rounded_rectangle((0, 0, body.width - 1, body.height - 1), rad + bez,
                                           fill=(14, 15, 22, 255), outline=(70, 76, 110, 255), width=3)
    body.alpha_composite(rounded(shot, rad), (bez, bez))
    pad = 60
    shadow = Image.new("RGBA", (body.width + 2 * pad, body.height + 2 * pad), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle((pad, pad + 18, pad + body.width, pad + body.height + 18),
                                             rad + bez, fill=(0, 0, 0, 150))
    shadow = shadow.filter(ImageFilter.GaussianBlur(28))
    shadow.alpha_composite(body, (pad, pad))
    return shadow


def fit_text(d, text, fnt_name, size, max_w):
    while size > 20:
        f = font(fnt_name, size)
        if d.textlength(text, font=f) <= max_w:
            return f
        size -= 2
    return font(fnt_name, size)


def centered(d, y, text, f, fill, w):
    tw = d.textlength(text, font=f)
    d.text(((w - tw) / 2, y), text, font=f, fill=fill)


def make(raw, title, sub, out):
    shot = Image.open(raw).convert("RGB")
    portrait = shot.height > shot.width
    W, H = (1080, 1920) if portrait else (1920, 1080)
    img = background(W, H)
    d = ImageDraw.Draw(img)
    margin = 70
    if portrait:
        tf = fit_text(d, title, "FiraSans-Black.ttf", 76, W - 2 * margin)
        sf = fit_text(d, sub, "FiraSans-Medium.ttf", 38, W - 2 * margin)
        y = 120
        centered(d, y, title, tf, GOLD, W)
        y += tf.size + 26
        centered(d, y, sub, sf, WHITE, W)
        top = y + sf.size + 40
        avail = H - top - 90
        ph = phone(shot, target_h=avail)
        img.alpha_composite(ph, ((W - ph.width) // 2, top - 60))
    else:
        tf = fit_text(d, title, "FiraSans-Black.ttf", 72, W - 2 * margin)
        sf = fit_text(d, sub, "FiraSans-Medium.ttf", 36, W - 2 * margin)
        y = 60
        centered(d, y, title, tf, GOLD, W)
        y += tf.size + 18
        centered(d, y, sub, sf, WHITE, W)
        top = y + sf.size + 40
        avail_h = H - top - 70
        ph = phone(shot, target_h=avail_h)
        if ph.width > W - 80:
            ph = phone(shot, target_w=W - 200)
        img.alpha_composite(ph, ((W - ph.width) // 2, top - 60))
    nf = font("FiraSans-Regular.ttf", 24 if portrait else 22)
    centered(d, H - (48 if portrait else 40), FOOTNOTE, nf, MUTED, W)
    img.convert("RGB").save(out, optimize=True)
    print(out, img.size)


if __name__ == "__main__":
    src, dst = sys.argv[1], sys.argv[2]
    os.makedirs(dst, exist_ok=True)
    for i, (name, title, sub) in enumerate(SHOTS, 1):
        make(os.path.join(src, name), title, sub, os.path.join(dst, f"play-{i:02d}.png"))
