"""Render the original Say It! mark as PNG and a multi-size Windows ICO (requires Pillow)."""
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1] / "launcher/Brand"
ROOT.mkdir(parents=True, exist_ok=True)
SCALE = 8
icon = Image.new("RGBA", (64 * SCALE,) * 2)
draw = ImageDraw.Draw(icon)


def poly(points, fill):
    draw.polygon([(x * SCALE, y * SCALE) for x, y in points], fill=fill)


draw.rounded_rectangle((0, 0, 64 * SCALE - 1, 64 * SCALE - 1), radius=15 * SCALE,
                       fill="#10241F", outline="#2B5145", width=SCALE)
# The top and two faces meet at the same isometric vertices.
poly([(12, 23), (31, 12), (50, 23), (31, 34)], "#AEFFE0")
poly([(12, 23), (31, 34), (31, 54), (12, 43)], "#57E4AB")
poly([(31, 34), (50, 23), (50, 43), (31, 54)], "#2BA379")
# A three-bar voice waveform inset in the near face.
poly([(16, 30), (19, 32), (19, 38), (16, 36)], "#10241F")
poly([(21, 31), (24, 33), (24, 44), (21, 42)], "#10241F")
poly([(26, 37), (29, 39), (29, 45), (26, 43)], "#10241F")
# Two pixels breaking away from the top-right corner.
draw.rectangle((48 * SCALE, 12 * SCALE, 53 * SCALE - 1, 17 * SCALE - 1), fill="#76E9BC")
draw.rectangle((54 * SCALE, 7 * SCALE, 58 * SCALE - 1, 11 * SCALE - 1), fill="#E6FFB2")

icon.resize((64, 64), Image.Resampling.LANCZOS).save(ROOT / "sayit-profile.png", optimize=True)
icon.resize((256, 256), Image.Resampling.LANCZOS).save(
    ROOT / "sayit.ico", sizes=[(n, n) for n in (16, 24, 32, 40, 48, 64, 96, 128, 256)])
