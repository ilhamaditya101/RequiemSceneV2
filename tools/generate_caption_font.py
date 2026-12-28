#!/usr/bin/env python3
"""Membuat font teks keyframe (untuk resource pack) dan tabel lebarnya untuk plugin.

Hasilnya sudah ikut di repo, jadi ini hanya perlu dijalankan kalau mau ganti font:

    python3 tools/generate_caption_font.py "/path/ke/SourceSans3[wght].ttf"

Butuh Pillow. Font bawaan: Source Sans 3 (SIL Open Font License).
"""
import json
import shutil
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
PACK = ROOT / "resourcepack"
ASSETS = PACK / "assets/requiemscene"
JAVA = ROOT / "src/main/java/dev/ilhamaditya/requiemscene/CaptionMetrics.java"

CELL_W, CELL_H = 48, 56           # sama dengan REQUIEM_CELL di rendertype_text.vsh
EM, BASELINE, PAD = 40, 40, 4
MIDDLE = 27                       # baris tengah huruf kapital di dalam sel
COLUMNS = 20
MARKER = (221, 7, 141, 3)         # sama dengan REQUIEM_CAPTION di rendertype_text.vsh
WEIGHTS = (400, 600)              # biasa, tebal (&l)
SIZES = {"small": 44, "medium": 56, "large": 70}   # "height" provider bitmap
BOLD_BASE = 0xE100
CHARS = ([chr(c) for c in range(33, 127)]
         + [chr(c) for c in range(0xA1, 0x100) if c != 0xAD]
         + list("‘’“”„…–—•‹›€™→←↑↓♥♦♪◆"))


def load(path, weight):
    font = ImageFont.truetype(str(path), EM)
    font.set_variation_by_axes([weight])
    return font


def draw_cell(font, char):
    left, top, right, bottom = font.getbbox(char, anchor="ls")
    assert left + PAD >= 1 and right + PAD <= CELL_W - 1, f"{char!r} terlalu lebar"
    assert top + BASELINE >= 1 and bottom + BASELINE <= CELL_H - 1, f"{char!r} terlalu tinggi"
    mask = Image.new("L", (CELL_W, CELL_H), 0)
    ImageDraw.Draw(mask).text((PAD, BASELINE), char, font=font, fill=255, anchor="ls")
    box = mask.getbbox()
    assert box and box[2] > 1, f"{char!r} tidak punya gambar"
    cell = Image.new("RGBA", (CELL_W, CELL_H), (255, 255, 255, 0))
    cell.putalpha(mask)
    cell.putpixel((0, 0), MARKER)
    return cell, box[2]   # box[2] = kolom terakhir berisi + 1, sama seperti cara Minecraft menghitung


def java_string(chars):
    out = []
    for c in chars:
        if c in '"\\':
            out.append("\\" + c)
        elif ord(c) < 127:
            out.append(c)
        else:
            out.append(f"\\u{ord(c):04x}")
    return "".join(out)


def java_array(values, fmt):
    lines = [", ".join(fmt(v) for v in values[i:i + 16]) for i in range(0, len(values), 16)]
    return "{\n            " + ",\n            ".join(lines) + "}"


def main(font_path):
    fonts = [load(font_path, w) for w in WEIGHTS]
    codes, inks, advances = [], [[], []], [[], []]
    total = len(CHARS) * len(WEIGHTS)
    rows = (total + COLUMNS - 1) // COLUMNS
    atlas = Image.new("RGBA", (COLUMNS * CELL_W, rows * CELL_H), (255, 255, 255, 0))
    index = 0
    for weight, font in enumerate(fonts):
        for i, char in enumerate(CHARS):
            cell, ink = draw_cell(font, char)
            atlas.paste(cell, (index % COLUMNS * CELL_W, index // COLUMNS * CELL_H))
            codes.append(char if weight == 0 else chr(BOLD_BASE + i))
            inks[weight].append(ink)
            advances[weight].append(font.getlength(char))
            index += 1
    codes += ["\0"] * (rows * COLUMNS - len(codes))
    grid = ["".join(codes[r * COLUMNS:(r + 1) * COLUMNS]) for r in range(rows)]
    space = fonts[0].getlength(" ")

    (ASSETS / "textures/ui").mkdir(parents=True, exist_ok=True)
    (ASSETS / "font").mkdir(parents=True, exist_ok=True)
    atlas.save(ASSETS / "textures/ui/caption.png", optimize=True)
    for name, height in SIZES.items():
        scale = height / CELL_H
        spacing = {" ": round(space * scale)}
        for i, value in enumerate(1 << b for b in range(12)):
            spacing[chr(0xF821 + i)] = value
            spacing[chr(0xF831 + i)] = -value
        providers = [
            {"type": "space", "advances": spacing},
            {"type": "bitmap", "file": "requiemscene:ui/caption.png",
             "height": height, "ascent": round(7 + MIDDLE * scale), "chars": grid},
        ]
        (ASSETS / f"font/caption_{name}.json").write_text(
            json.dumps({"providers": providers}, indent=2) + "\n", encoding="utf-8")

    licence = Path(font_path).with_name("OFL.txt")
    if licence.exists():
        shutil.copyfile(licence, PACK / "LICENSE-font.txt")

    number = lambda v: f"{v:.2f}f".replace(".00f", "f")
    JAVA.write_text(f"""package dev.ilhamaditya.requiemscene;

/** Dibuat oleh tools/generate_caption_font.py, jangan diedit tangan. */
final class CaptionMetrics {{
    static final int CELL_HEIGHT = {CELL_H}, PAD = {PAD}, BOLD_BASE = 0x{BOLD_BASE:X};
    static final float EM = {EM}f, SPACE = {number(space)};
    /** "height" provider bitmap untuk small, medium, large. */
    static final int[] HEIGHTS = {{{", ".join(str(h) for h in SIZES.values())}}};
    static final String CHARS = "{java_string(CHARS)}";
    /** Kolom berisi gambar di tiap sel; Minecraft memakainya untuk menghitung advance. */
    static final int[] INK = {java_array(inks[0], str)};
    static final int[] INK_BOLD = {java_array(inks[1], str)};
    /** Advance asli font, dalam piksel tekstur. */
    static final float[] ADVANCE = {java_array(advances[0], number)};
    static final float[] ADVANCE_BOLD = {java_array(advances[1], number)};
}}
""", encoding="utf-8")
    print(f"{total} glyph, atlas {atlas.width}x{atlas.height}")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
