# -*- coding: utf-8 -*-
"""Extrait les photos Game Boy Camera : base Room du téléphone + portfolio web.
Sortie : photos.js (donnees tons 2bpp base64) + PNG de reference + contact sheets."""
import sqlite3, base64, json, math, os, io
from PIL import Image

TMP = r"C:/Users/Pierre/AppData/Local/Temp"
DB = TMP + r"/gbphone/Database"
WEB = TMP + r"/personnal-website/public/images/photos"
OUT = r"C:/Users/Pierre/Pictures/GB Camera/dev/android dev/GBCamera-Android-Manager/presentation"
RAW = OUT + r"/img/photos_raw"
os.makedirs(RAW, exist_ok=True)

# ---------- decode tuiles GB (identique a TileCodec/ImageCodec de l'app) ----------
def rev8(b):
    r = 0
    for _ in range(8):
        r = (r << 1) | (b & 1); b >>= 1
    return r

def decode_tiles(data, w, h):
    tones = bytearray(w * h)
    x0 = y0 = 0
    for i in range(0, len(data), 16):
        tile = data[i:i+16]
        for y in range(8):
            if y*2+1 >= len(tile): break
            low = rev8(tile[y*2]); high = rev8(tile[y*2+1])
            for x in range(8):
                tones[(y0+y)*w + (x0+x)] = ((high >> x) & 1)*2 + ((low >> x) & 1)
        x0 += 8
        if x0 >= w:
            x0 = 0; y0 += 8
        if y0 >= h: break
    return tones

GRAY = [(255,255,255),(170,170,170),(85,85,85),(0,0,0)]

def tones_to_png(tones, w, h, path, pal=None):
    pal = pal or GRAY
    im = Image.new("RGB", (w, h))
    px = im.load()
    for i, t in enumerate(tones):
        px[i % w, i // w] = pal[t]
    if path:
        im.save(path)

def pack_b64(tones):
    """2 bits/pixel, 4 pixels par octet, MSB d'abord."""
    out = bytearray()
    for i in range(0, len(tones), 4):
        b = 0
        for j in range(4):
            t = tones[i+j] if i+j < len(tones) else 0
            b = (b << 2) | t
        out.append(b)
    return base64.b64encode(bytes(out)).decode()

def entropy(tones, w, h):
    """Entropie de la zone photo (hors cadre pour les 160x144)."""
    x0, y0, x1, y1 = 0, 0, w, h
    if (w, h) == (160, 144):
        x0, y0, x1, y1 = 16, 16, 144, 128
    cnt = [0, 0, 0, 0]
    for y in range(y0, y1):
        for x in range(x0, x1):
            cnt[tones[y*w+x]] += 1
    n = sum(cnt)
    if n == 0: return 0.0
    e = 0.0
    for c in cnt:
        if c:
            p = c / n
            e -= p * math.log2(p)
    return e

photos = []   # {id, w, h, d, name, ent, src}
seen = set()

# ---------- 1. base du telephone ----------
con = sqlite3.connect(DB)
cur = con.cursor()
rows = cur.execute("""SELECT g.hashCode, g.image_name, g.palette_id, g.creation_date, i.data
    FROM GbcImage g JOIN image_data i ON i.image_id = g.hashCode""").fetchall()

def dims(length):
    return (128, 112) if length == 3584 else (160, 144)

cands = []
for hcode, name, pal, date, data in rows:
    if len(data) not in (3584, 5760): continue
    w, h = dims(len(data))
    tones = decode_tiles(data, w, h)
    e = entropy(tones, w, h)
    cands.append({"key": hcode, "name": name, "pal": pal, "date": date,
                  "w": w, "h": h, "tones": tones, "ent": e})

early = [c for c in cands if c["date"] < "2026-12-05"]
recent = [c for c in cands if c["date"] >= "2026-12-15"]
print("early:", len(early), "recent:", len(recent))

def pick(batch, n):
    batch = sorted(batch, key=lambda c: -c["ent"])
    return batch[:n]

sel_early = pick(early, 14)
sel_recent = pick(recent, 12)

def add(c, tag):
    pid = tag + "_" + c["key"][:8]
    if pid in seen: return
    seen.add(pid)
    photos.append({"id": pid, "w": c["w"], "h": c["h"], "d": c["date"][:10],
                   "name": c["name"], "pal": c["pal"], "src": pack_b64(c["tones"])})
    tones_to_png(c["tones"], c["w"], c["h"],
                 os.path.join(RAW, pid + ".png"))

for c in sel_early: add(c, "tel")
for c in sel_recent: add(c, "tel")

# ---------- 2. portfolio web ----------
for f in sorted(os.listdir(WEB)):
    if not f.endswith(".png"): continue
    im = Image.open(os.path.join(WEB, f)).convert("RGB")
    W, H = im.size
    sw = W // 128 if (W / 128.0).is_integer() and (H / 112.0).is_integer() else None
    if sw:
        w, h = 128, 112
    else:
        sw = W // 160; w, h = 160, 144
        if W != 160*sw or H != 144*sw: continue
    px = im.load()
    tones = bytearray(w*h)
    for y in range(h):
        for x in range(w):
            r, g, b = px[x*sw, y*sw]
            lum = (r*299 + g*587 + b*114) // 1000
            t = 0 if lum > 212 else (1 if lum > 127 else (2 if lum > 42 else 3))
            tones[y*w+x] = t
    pid = "web_" + f.replace(".png", "").replace("photo-", "")
    if pid in seen: continue
    seen.add(pid)
    photos.append({"id": pid, "w": w, "h": h, "d": "", "name": f, "pal": "bw",
                   "src": pack_b64(tones)})
    tones_to_png(tones, w, h, os.path.join(RAW, pid + ".png"))

print("photos retenues:", len(photos))
tot = sum(len(p["src"]) for p in photos)
print("taille b64 totale:", tot // 1024, "Ko")

# ---------- 3. photos.js ----------
js = "/* Photos Game Boy Camera extraites de la base de l'app (telephone) et du portfolio.\n"
js += "   Tons 2 bits/pixel (0=clair .. 3=sombre), base64, paquets de 4 pixels MSB d'abord. */\n"
js += "var PHOTOS = " + json.dumps(photos, ensure_ascii=False) + ";\n"
with open(os.path.join(OUT, "img", "photos.js"), "w", encoding="utf-8") as fh:
    fh.write(js)
print("img/photos.js ecrit")

# ---------- 4. contact sheets (reference visuelle) ----------
def contact(items, path, cols=6):
    if not items: return
    tw, th = 160, 144
    rows = (len(items) + cols - 1) // cols
    sheet = Image.new("RGB", (cols*tw, rows*(th+14)), (30, 30, 30))
    from PIL import ImageDraw
    dr = ImageDraw.Draw(sheet)
    for k, p in enumerate(items):
        tones = None
        cx, cy = (k % cols)*tw, (k // cols)*(th+14)
        # re-decode depuis src
        raw = base64.b64decode(p["src"])
        tones = bytearray()
        for b in raw:
            tones.extend([(b >> 6) & 3, (b >> 4) & 3, (b >> 2) & 3, b & 3])
        im = Image.new("RGB", (p["w"], p["h"]))
        px = im.load()
        for i, t in enumerate(tones):
            px[i % p["w"], i // p["w"]] = GRAY[t]
        sheet.paste(im, (cx, cy))
        dr.text((cx+3, cy+p["h"]+2), p["id"], fill=(150, 255, 80))
    sheet.save(path)
    print("contact sheet:", path)

contact([p for p in photos if p["id"].startswith("tel")], os.path.join(RAW, "_contact_tel.png"))
contact([p for p in photos if p["id"].startswith("web")], os.path.join(RAW, "_contact_web.png"))
