# -*- coding: utf-8 -*-
"""Kit d'icones Y2 : carre arrondi 4 quadrants N&B + cercle continu a arcs inverses.
Genere : icone complete (legacy Android), foreground adaptatif (Android),
favicons du site (Next.js), icone du deck."""
import os
from PIL import Image, ImageDraw

BW = ["#ffffff", "#aaaaaa", "#555555", "#000000"]
INV = [3, 2, 1, 0]  # inversion 180 : chaque arc prend la couleur du quadrant oppose

ROOT = r"C:/Users/Pierre/Pictures/GB Camera"
APP  = ROOT + r"/dev/android dev/GBCamera-Android-Manager/app/src/main/res"
SITE = ROOT + r"/dev/website/app"
DECK = ROOT + r"/dev/android dev/GBCamera-Android-Manager/presentation"

def rounded_mask(size, radius_pct=0.24):
    m = Image.new("L", (size, size), 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, size-1, size-1],
                                        radius=int(size*radius_pct), fill=255)
    return m

def circle_mask(size):
    m = Image.new("L", (size, size), 0)
    ImageDraw.Draw(m).ellipse([0, 0, size-1, size-1], fill=255)
    return m

def quadrants(size, colors=BW):
    im = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    half = size // 2
    for i, c in enumerate(colors):
        quad = Image.new("RGBA", (half + 1, half + 1), c)
        im.paste(quad, (0 if i in (0, 2) else half, 0 if i in (0, 1) else half))
    return im

SECTORS = [(180, 270), (270, 360), (90, 180), (0, 90)]  # TL, TR, BL, BR (degres PIL)

def ring(size, stroke_pct=0.045, diameter_pct=0.62, colors=BW, order=INV, scale=1.0):
    """Cercle continu a 4 arcs inverses, sur canvas transparent.
    scale : diametre relatif (pour le foreground adaptatif, safe zone 61%)."""
    im = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    cx = size // 2
    R = int(size * diameter_pct * scale / 2)
    w = max(2, int(size * stroke_pct))
    for i, (a0, a1) in enumerate(SECTORS):
        d.arc([cx-R, cx-R, cx+R, cx+R], a0, a1, fill=colors[order[i]], width=w)
    return im

def full_icon(size, shape="rounded", scale=1.0):
    im = quadrants(size)
    im.putalpha(rounded_mask(size) if shape == "rounded" else circle_mask(size))
    im.alpha_composite(ring(size, scale=scale))
    return im

# ---------- 1. Android : icone complete legacy (mipmap) ----------
DENS = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
for dens, px in DENS.items():
    d = os.path.join(APP, "mipmap-" + dens)
    full_icon(px, "rounded").save(os.path.join(d, "ic_launcher.png"))
    full_icon(px, "circle").save(os.path.join(d, "ic_launcher_round.png"))

# ---------- 2. Android : foreground adaptatif (canvas 108dp, ring dans la safe zone) ----------
FG = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
for dens, px in FG.items():
    d = os.path.join(APP, "mipmap-" + dens)
    # canvas 108dp, ring a 60% (64.8dp) : tient dans la safe zone de 66dp
    ring(px, stroke_pct=0.045, diameter_pct=0.60).save(os.path.join(d, "ic_launcher_foreground.png"))

# ---------- 3. Site (Next.js app router) ----------
os.makedirs(SITE, exist_ok=True)
full_icon(512, "rounded").save(os.path.join(SITE, "icon.png"))
full_icon(180, "rounded").save(os.path.join(SITE, "apple-icon.png"))
full_icon(64, "rounded").save(os.path.join(SITE, "favicon-64.png"))
fav = full_icon(64, "rounded")
fav.save(os.path.join(SITE, "favicon.ico"), sizes=[(16, 16), (32, 32), (48, 48)])

# ---------- 4. Deck ----------
os.makedirs(DECK + "/img", exist_ok=True)
full_icon(512, "rounded").save(DECK + "/img/icon-512.png")

print("Kit genere.")
print("  app mipmaps :", sum(len(DENS.values()) * 3, ), "fichiers")
print("  site :", os.listdir(SITE)[:8])
print("  deck : img/icon-512.png")
