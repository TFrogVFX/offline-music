"""Makes a small test library: invented songs, played by a tiny synthesizer, with drawn covers.

Used by the GitHub build to try the app on an emulated phone. Usage: python3 tools/test_music.py <folder>
Needs numpy, pillow and ffmpeg.
"""
import math
import os
import subprocess
import sys

import numpy as np
from PIL import Image, ImageDraw

RATE = 44100

# file, title, artist, album, track, seconds, tempo, root note, cover, shape of the song (level per part)
SONGS = [
    ("Slow Harbor/01 Paper Lanterns.mp3", "Paper Lanterns", "Haru Tsukumo", "Slow Harbor", 1, 151, 92, 45, "lantern", [.25, .5, .8, .55, 1, .9, .3]),
    ("Slow Harbor/02 Long After Closing.mp3", "Harbor Lights, Long After Closing Time", "Haru Tsukumo", "Slow Harbor", 2, 174, 84, 43, "lantern", [.2, .45, .7, .7, .4, .95, .5]),
    ("Slow Harbor/03 Tide Table.mp3", "Tide Table", "Haru Tsukumo", "Slow Harbor", 3, 128, 100, 47, "lantern", [.4, .8, .5, 1, .6]),
    ("Echo.mp3", "Echo", "Vanta Kid", None, None, 142, 128, 41, "arc", [.3, .6, 1, 1, .25, .7, 1, 1, .4]),
    ("Static Bloom.mp3", "Static Bloom", "Vanta Kid", None, None, 163, 140, 40, "bloom", [.35, .35, .8, 1, .3, .5, 1, .9, .2]),
    ("yoru no senro.mp3", "夜の線路", "Mio Hanare", None, None, 187, 110, 44, "rails", [.2, .5, .5, .9, .4, .9, 1, .3]),
    ("Sommerregen.mp3", "Sommerregen", "Linden & Rauch", None, None, 133, 96, 48, "rain", [.3, .55, .8, .5, .85, .35]),
    ("Glass Elevator.mp3", "Glass Elevator to the Ninth Floor", "Odd Meridian", None, None, 156, 122, 42, "floors", [.3, .5, .7, .85, 1, .4, 1, .5]),
    ("Kite.mp3", "Kite", "Odd Meridian", None, None, 118, 104, 50, "kite", [.5, .8, .6, 1, .7]),
    ("Rooftop Season.mp3", "Rooftop Season (Extended Night Version)", "Polar Arcade", None, None, 204, 118, 46, "roof", [.2, .4, .6, .9, 1, .5, .3, .8, 1, .4]),
    ("Overcast.mp3", "Overcast", "Polar Arcade", None, None, 147, 88, 45, "grey", [.45, .6, .8, .8, .5, .9, .4]),
    ("Linden & Rauch - Zugvögel.mp3", None, None, None, None, 109, 90, 43, None, [.4, .7, .9, .5]),
    ("recording_07.mp3", None, None, None, None, 96, 100, 45, None, [.6, .6, .7]),
    ("door slam.mp3", "Door Slam", "Sound effect", None, None, 4, 120, 40, None, [1]),
]


def tone(note):
    return 440 * 2 ** ((note - 69) / 12)


def play(seconds, bpm, root, levels, seed):
    """Kick, hat, bass and chords, louder and quieter along the parts of the song."""
    rnd = np.random.default_rng(seed)
    n = int(seconds * RATE)
    t = np.arange(n, dtype=np.float32) / RATE
    beat = 60 / bpm
    level = np.interp(t, np.linspace(0, seconds, len(levels) * 2), np.repeat(levels, 2)).astype(np.float32)
    phase = (t % beat).astype(np.float32)
    kick = np.sin(2 * np.pi * (48 * phase + 3.2 * (1 - np.exp(-phase * 28)))) * np.exp(-phase * 9)
    half = ((t + beat / 2) % beat).astype(np.float32)
    hat = rnd.standard_normal(n).astype(np.float32) * np.exp(-half * 70) * .35
    bar = (t // (beat * 4)).astype(int)
    steps = np.array([0, 5, 3, 7])[bar % 4]
    bass = np.zeros(n, np.float32)
    pad = np.zeros(n, np.float32)
    for s in set(steps.tolist()):
        on = steps == s
        f = tone(root + s)
        for h in (1, 2, 3):
            bass[on] += np.sin(2 * np.pi * f / 2 * h * t[on]).astype(np.float32) / h
        for iv in (12, 15, 19, 22):
            for d in (-.6, .7):
                pad[on] += np.sin(2 * np.pi * (tone(root + s + iv) + d) * t[on]).astype(np.float32) * .25
    duck = 1 - .6 * np.exp(-phase * 6)
    drums = np.clip((level - .35) * 2.2, 0, 1)
    mix = kick * drums * .9 + hat * drums + bass * duck * level * .32 + pad * duck * (.25 + .5 * level) * .3
    mix *= np.minimum(1, np.minimum(t / .4, (seconds - t) / 1.5).clip(0))
    return (np.tanh(mix * .9) * 30000).astype("<i2")


def cover(kind, size=800):
    """Flat, drawn covers in strong colours."""
    s = size
    im = Image.new("RGB", (s, s))
    d = ImageDraw.Draw(im)

    def fill(c):
        d.rectangle((0, 0, s, s), c)
    if kind == "lantern":
        fill("#7c1f2b")
        for i, (x, y, r) in enumerate([(.28, .34, .15), (.62, .24, .1), (.7, .62, .2), (.3, .76, .09)]):
            d.line((x * s, 0, x * s, y * s), fill="#3f0f17", width=5)
            d.ellipse(((x - r) * s, (y - r * 1.12) * s, (x + r) * s, (y + r * 1.12) * s), fill=["#f2b25a", "#e98a3c", "#f6cf8b", "#e98a3c"][i])
    elif kind == "arc":
        fill("#1747a6")
        for i in range(6):
            r = (1.05 - i * .16) * s
            d.ellipse((s - r, s - r, s + r, s + r), fill="#e9edf5" if i % 2 == 0 else "#1747a6")
    elif kind == "bloom":
        fill("#d8a400")
        for i in range(12):
            a = i / 12 * 2 * math.pi
            x, y = s / 2 + math.cos(a) * s * .24, s / 2 + math.sin(a) * s * .24
            d.ellipse((x - s * .13, y - s * .13, x + s * .13, y + s * .13), fill="#20180a" if i % 2 else "#f4e3b0")
        d.ellipse((s * .4, s * .4, s * .6, s * .6), fill="#c2401c")
    elif kind == "rails":
        fill("#1d2b3f")
        for i in range(14):
            y = s * (.45 + .55 * (i / 13) ** 1.9)
            w = s * (.04 + .5 * (i / 13) ** 1.9)
            d.rectangle((s / 2 - w, y, s / 2 + w, y + 3 + 16 * (i / 13) ** 2), fill="#54708f")
        for k in (-1, 1):
            d.polygon([(s / 2 + k * 6, s * .45), (s / 2 + k * 12, s * .45), (s / 2 + k * s * .36, s), (s / 2 + k * s * .31, s)], fill="#e6c9a0")
        d.ellipse((s * .66, s * .12, s * .8, s * .26), fill="#f1ead9")
    elif kind == "rain":
        fill("#1f6d62")
        for i in range(60):
            x, y = (i * 137) % s, (i * 251) % s
            d.line((x, y, x - 26, y + 92), fill="#8fd0bf", width=6)
        d.rectangle((0, s * .78, s, s), fill="#123f39")
    elif kind == "floors":
        fill("#5b3a8c")
        for i in range(9):
            d.rectangle((s * .3, s * (.08 + i * .1), s * .7, s * (.145 + i * .1)), fill="#ffd9c4" if i == 0 else "#8d6cc0")
    elif kind == "kite":
        fill("#9fc6d8")
        d.polygon([(s * .55, s * .12), (s * .8, s * .4), (s * .5, s * .74), (s * .27, s * .36)], fill="#d6432b")
        d.polygon([(s * .55, s * .12), (s * .8, s * .4), (s * .5, s * .74)], fill="#a92e1b")
        d.line((s * .5, s * .74, s * .34, s), fill="#22323a", width=6)
    elif kind == "roof":
        fill("#e2743d")
        d.ellipse((s * .3, s * .22, s * .78, s * .7), fill="#ffd28a")
        for i, h in enumerate([.34, .5, .28, .44, .38]):
            d.rectangle((s * i * .2, s * (1 - h), s * (i + 1) * .2, s), fill="#3a1d2c" if i % 2 else "#52283a")
    elif kind == "grey":
        fill("#6d6f72")
        for i in range(5):
            d.rectangle((0, s * (.12 + i * .17), s, s * (.2 + i * .17)), fill=["#85878a", "#a1a3a6", "#c3c5c7", "#8f9194", "#55575a"][i])
    return im


def main(out):
    os.makedirs(out, exist_ok=True)
    for i, (file, title, artist, album, track, seconds, bpm, root, art, levels) in enumerate(SONGS):
        path = os.path.join(out, file)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        cmd = ["ffmpeg", "-v", "error", "-y", "-f", "s16le", "-ar", str(RATE), "-ac", "1", "-i", "-"]
        if art:
            cover(art).save("/tmp/cover.jpg", quality=90)
            cmd += ["-i", "/tmp/cover.jpg", "-map", "0:a", "-map", "1:v", "-c:v", "copy", "-disposition:v", "attached_pic"]
        cmd += ["-c:a", "libmp3lame", "-b:a", "128k", "-id3v2_version", "3"]
        for k, v in (("title", title), ("artist", artist), ("album", album), ("track", track)):
            if v:
                cmd += ["-metadata", f"{k}={v}"]
        subprocess.run(cmd + [path], input=play(seconds, bpm, root, levels, i).tobytes(), check=True)
        print(f"{seconds:4d} s  {file}")


if __name__ == "__main__":
    main(sys.argv[1])
