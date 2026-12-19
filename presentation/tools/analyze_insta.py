# -*- coding: utf-8 -*-
"""Analyse les vidéos Instagram : durée, résolution, et détection du rendu
Game Boy Camera (dominance de ~4 tons sur une frame centrale)."""
import subprocess, os, sys, collections
from PIL import Image

FFPROBE = r"C:/Users/Pierre/AppData/Local/Microsoft/WinGet/Packages/Gyan.FFmpeg.Shared_Microsoft.Winget.Source_8wekyb3d8bbwe/ffmpeg-9.0.2-full_build-shared/bin/ffprobe.exe"
FFMPEG  = r"C:/Users/Pierre/AppData/Local/Microsoft/WinGet/Packages/Gyan.FFmpeg.Shared_Microsoft.Winget.Source_8wekyb3d8bbwe/ffmpeg-9.0.2-full_build-shared/bin/ffmpeg.exe"
D = r"C:/Users/Pierre/Pictures/GB Camera/videos/instagram-pierre_banwarth"

def probe(path):
    dur = subprocess.run([FFPROBE, "-v", "error", "-show_entries", "format=duration",
                          "-of", "csv=p=0", path], capture_output=True, text=True).stdout.strip()
    dim = subprocess.run([FFPROBE, "-v", "error", "-select_streams", "v:0",
                          "-show_entries", "stream=width,height", "-of", "csv=p=0", path],
                         capture_output=True, text=True).stdout.strip()
    return dur, dim

def frame_analysis(path):
    """Extrait une frame au tiers de la vidéo, mesure la dominance des 4 tons."""
    try:
        out = subprocess.run([FFMPEG, "-v", "error", "-ss", "1", "-i", path,
                              "-frames:v", "1", "-vf", "scale=160:-1", "-f", "image2pipe",
                              "-vcodec", "png", "-"], capture_output=True)
        if not out.stdout:
            return None
        import io
        im = Image.open(io.BytesIO(out.stdout)).convert("RGB")
        im = im.quantize(colors=16).convert("RGB")
        cnt = collections.Counter(im.getdata())
        total = sum(cnt.values())
        top4 = sum(c for _, c in cnt.most_common(4)) / total
        top6 = sum(c for _, c in cnt.most_common(6)) / total
        return round(top4, 2), round(top6, 2)
    except Exception as e:
        return None

files = sorted(f for f in os.listdir(D) if f.endswith(".mp4"))
for f in files:
    p = os.path.join(D, f)
    dur, dim = probe(p)
    a = frame_analysis(p)
    gb = "GB?" if a and a[0] > 0.9 else ("mixte" if a and a[0] > 0.7 else "autre")
    print(f"{f[:-4]} | {dur}s | {dim} | top4={a[0] if a else '?'} top6={a[1] if a else '?'} | {gb}")
