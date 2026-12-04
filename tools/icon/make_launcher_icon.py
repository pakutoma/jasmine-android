"""Generate Jasmine's launcher icon and keyboard symbol icon from one geometry definition.

Outputs (paths relative to the repository root):
  tools/icon/jasmine_icon.svg                    full icon (background + flower), 108x108
  app/src/main/res/drawable/ic_launcher_foreground.xml   adaptive-icon foreground
  app/src/main/res/drawable/ic_launcher_monochrome.xml   themed-icon (API 33) layer
  app/src/main/res/values/ic_launcher_background.xml     background color
  app/src/main/res/mipmap-*/ic_launcher{,_round}.webp    legacy icons for API 24-25
  app/src/main/ic_launcher-playstore.png                  512x512
  fastlane/metadata/android/en-US/images/icon.png         512x512
  core/src/main/res/drawable/symbol.xml                   24dp monochrome key icon (emoji/symbol selector)
  core/src/main/res/drawable/logo_key.xml                 36dp monochrome logo icon

Rasterizing needs headless Chrome (or Edge) and Pillow:
  python tools/icon/make_launcher_icon.py [--browser PATH]
"""

from __future__ import annotations

import argparse
import math
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

# Adaptive icon canvas is 108dp; the launcher mask keeps a 66dp circle in the center.
SIZE = 108
CX = CY = 54.0

BACKGROUND = "#2D6A4F"  # leaf green
PETAL = "#FFFFFF"
PETAL_CREASE = "#DCE8DA"
THROAT_SHADE = "#EAF2E8"
CENTER_RING = "#E3EDB8"
CENTER_DOT = "#F2C14E"

# Jasmine (Jasminum) is a sympetalous (合弁花) flower: five twisted corolla lobes
# united continuously at the corolla tube throat rather than separated petals.
PETAL_COUNT = 5
PETAL_ROTATION_OFFSET = -4.0  # degrees; tilts the flower a little off the vertical
CENTER_RING_R = 4.6
CENTER_DOT_R = 2.4
MONO_EYE_R = 5.4  # hollowed throat eye for crisp monochrome / 24dp key legibility

# Geometry of one lobe in local coordinates (origin at flower center, lobe pointing up -Y).
# Adjacent lobes meet seamlessly at the sinus points (angles -36 deg and +36 deg, radius SINUS_R)
# with a softly rounded U-shaped junction characteristic of a sympetalous corolla tube.
SINUS_R = 9.6
HALF_STEP_RAD = math.pi / PETAL_COUNT  # 36 deg
# Left sinus (angle = -90 - 36 deg in screen coords where -Y is up):
SX_L = -SINUS_R * math.sin(HALF_STEP_RAD)
SY_L = -SINUS_R * math.cos(HALF_STEP_RAD)
# Right sinus (angle = -90 + 36 deg):
SX_R = SINUS_R * math.sin(HALF_STEP_RAD)
SY_R = -SINUS_R * math.cos(HALF_STEP_RAD)

# Each lobe spans from its left sinus (SX_L, SY_L) up to its tip and down to its right sinus (SX_R, SY_R).
# Tangent at sinus is softened so adjacent lobes flow smoothly out of the fused corolla throat.
LOBE_SEGMENTS = (
    # Left margin: rounded throat transition from sinus -> graceful taper to slightly tilted tip
    ((-8.4, -12.6), (-8.2, -24.2), (-0.9, -33.2)),
    # Right margin: fuller jasmine curve from tip -> smooth fusion into right sinus
    ((7.0, -29.8), (10.2, -16.8), (SX_R, SY_R)),
)

# Soft crease along the center of each lobe (stops inside the fused throat)
CREASE_PATH = "M0.9,-7.8 C3.4,-14.2 3.8,-22.0 0.2,-29.2 C1.4,-22.0 0.7,-14.2 -0.9,-8.0 Z"


def _rot(x: float, y: float, deg: float) -> tuple[float, float]:
    rad = math.radians(deg)
    c, s = math.cos(rad), math.sin(rad)
    return (x * c - y * s, x * s + y * c)


def _fmt(v: float) -> str:
    s = f"{v:.2f}".rstrip("0").rstrip(".")
    return "0" if s == "-0" else s


def _angles() -> list[float]:
    step = 360.0 / PETAL_COUNT
    return [PETAL_ROTATION_OFFSET + i * step for i in range(PETAL_COUNT)]


def _corolla_path(cx: float = CX, cy: float = CY, scale: float = 1.0) -> str:
    """Single continuous closed path for the 5-lobed sympetalous jasmine corolla."""
    angles = _angles()
    start_x, start_y = _rot(SX_L, SY_L, angles[0])
    parts = [f"M{_fmt(cx + start_x * scale)},{_fmt(cy + start_y * scale)}"]
    for a in angles:
        for (c1, c2, end) in LOBE_SEGMENTS:
            x1, y1 = _rot(c1[0], c1[1], a)
            x2, y2 = _rot(c2[0], c2[1], a)
            xe, ye = _rot(end[0], end[1], a)
            parts.append(
                f"C{_fmt(cx + x1 * scale)},{_fmt(cy + y1 * scale)} "
                f"{_fmt(cx + x2 * scale)},{_fmt(cy + y2 * scale)} "
                f"{_fmt(cx + xe * scale)},{_fmt(cy + ye * scale)}"
            )
    parts.append("Z")
    return " ".join(parts)


def _translate(path: str, cx: float = CX, cy: float = CY, scale: float = 1.0) -> str:
    """Shift and scale a relative path to the canvas center (absolute commands only)."""
    out = []
    for token in path.split():
        if token[0].isalpha():
            cmd, token = token[0], token[1:]
            out.append(cmd)
        if not token:
            continue
        x, y = (float(v) for v in token.split(","))
        out.append(f"{_fmt(x * scale + cx)},{_fmt(y * scale + cy)}")
    joined = []
    for item in out:
        if item.isalpha():
            joined.append(item)
        else:
            if joined and not joined[-1].isalpha():
                joined.append(" ")
            joined.append(item)
    return "".join(joined)


def _circle_path(r: float, cx: float = CX, cy: float = CY) -> str:
    return (
        f"M{_fmt(cx - r)},{_fmt(cy)} "
        f"A{_fmt(r)},{_fmt(r)} 0 1,1 {_fmt(cx + r)},{_fmt(cy)} "
        f"A{_fmt(r)},{_fmt(r)} 0 1,1 {_fmt(cx - r)},{_fmt(cy)} Z"
    )


def flower_svg_elements(mono: bool = False) -> str:
    corolla = _corolla_path()
    crease = _translate(CREASE_PATH)
    parts = []
    if mono:
        # Sympetalous corolla silhouette with a hollowed throat eye (even-odd rule).
        eye = _circle_path(MONO_EYE_R)
        parts.append(f'<path d="{corolla} {eye}" fill="{PETAL}" fill-rule="evenodd"/>')
    else:
        parts.append(f'<path d="{corolla}" fill="{PETAL}"/>')
        for a in _angles():
            parts.append(f'<g transform="rotate({a:g} {CX:g} {CY:g})">')
            parts.append(f'  <path d="{crease}" fill="{PETAL_CREASE}"/>')
            parts.append("</g>")
        parts.append(f'<path d="{_circle_path(CENTER_RING_R)}" fill="{CENTER_RING}"/>')
        parts.append(f'<path d="{_circle_path(CENTER_DOT_R)}" fill="{CENTER_DOT}"/>')
    return "\n".join(parts)


def full_svg(shape: str | None = None) -> str:
    """shape: None (full bleed square), "squircle" (legacy) or "circle" (round)."""
    if shape == "circle":
        bg = f'<circle cx="{CX:g}" cy="{CY:g}" r="{SIZE / 2 - 4:g}" fill="{BACKGROUND}"/>'
        scale = 1.0
    elif shape == "squircle":
        bg = f'<rect x="4" y="4" width="100" height="100" rx="22" fill="{BACKGROUND}"/>'
        scale = 1.0
    else:
        bg = f'<rect width="{SIZE}" height="{SIZE}" fill="{BACKGROUND}"/>'
        scale = 1.0
    flower = flower_svg_elements()
    if shape is not None:
        # Legacy icons are not masked by the launcher, so draw the flower a bit larger.
        scale = 1.22
    group_open = (
        f'<g transform="translate({CX:g} {CY:g}) scale({scale:g}) translate({-CX:g} {-CY:g})">'
    )
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {SIZE} {SIZE}" '
        f'width="{SIZE}" height="{SIZE}">\n{bg}\n{group_open}\n{flower}\n</g>\n</svg>\n'
    )


def vector_drawable(mono: bool) -> str:
    corolla = _corolla_path()
    crease = _translate(CREASE_PATH)
    lines = [
        '<?xml version="1.0" encoding="utf-8"?>',
        "<!-- Generated by tools/icon/make_launcher_icon.py; edit the script, not this file. -->",
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
        f'    android:width="{SIZE}dp"',
        f'    android:height="{SIZE}dp"',
        f'    android:viewportWidth="{SIZE}"',
        f'    android:viewportHeight="{SIZE}">',
    ]
    if mono:
        eye = _circle_path(MONO_EYE_R)
        lines += [
            "    <path",
            f'        android:fillColor="{PETAL}"',
            '        android:fillType="evenOdd"',
            f'        android:pathData="{corolla} {eye}" />',
        ]
    else:
        lines += [
            "    <path",
            f'        android:fillColor="{PETAL}"',
            f'        android:pathData="{corolla}" />',
        ]
        for a in _angles():
            lines += [
                "    <group",
                f'        android:pivotX="{CX:g}"',
                f'        android:pivotY="{CY:g}"',
                f'        android:rotation="{a:g}">',
                "        <path",
                f'            android:fillColor="{PETAL_CREASE}"',
                f'            android:pathData="{crease}" />',
                "    </group>",
            ]
        lines += [
            "    <path",
            f'        android:fillColor="{CENTER_RING}"',
            f'        android:pathData="{_circle_path(CENTER_RING_R)}" />',
            "    <path",
            f'        android:fillColor="{CENTER_DOT}"',
            f'        android:pathData="{_circle_path(CENTER_DOT_R)}" />',
        ]
    lines.append("</vector>")
    return "\n".join(lines) + "\n"


def mono_key_vector_drawable(dp_size: int = 24, fill_fraction: float = 0.86) -> str:
    """Single-color sympetalous jasmine icon scaled cleanly for keyboard keys and logos."""
    vp = 100.0
    center = vp / 2.0
    # Flower tip radius is ~33.2 in 108dp launcher space -> diameter ~66.4
    scale = (vp * fill_fraction) / 66.4
    corolla = _corolla_path(cx=center, cy=center, scale=scale)
    eye = _circle_path(MONO_EYE_R * scale, cx=center, cy=center)
    lines = [
        '<?xml version="1.0" encoding="utf-8"?>',
        "<!-- Generated by tools/icon/make_launcher_icon.py; edit the script, not this file. -->",
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
        f'    android:width="{dp_size}dp"',
        f'    android:height="{dp_size}dp"',
        '    android:viewportWidth="100"',
        '    android:viewportHeight="100">',
        "    <path",
        '        android:fillColor="#FF000000"',
        '        android:fillType="evenOdd"',
        f'        android:pathData="{corolla} {eye}" />',
        "</vector>",
    ]
    return "\n".join(lines) + "\n"


def find_browser(explicit: str | None) -> str:
    candidates = [explicit] if explicit else []
    candidates += [
        r"C:\Program Files\Google\Chrome\Application\chrome.exe",
        r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe",
        "google-chrome",
        "chromium",
        "chromium-browser",
    ]
    for c in candidates:
        if c and (Path(c).exists() or shutil.which(c)):
            return c
    sys.exit("No Chrome/Edge found; pass --browser")


def rasterize(browser: str, svg: str, px: int, work: Path, name: str) -> Path:
    html = work / f"{name}.html"
    html.write_text(
        "<!doctype html><html><head><style>html,body{margin:0;background:transparent}"
        f"svg{{display:block;width:{px}px;height:{px}px}}</style></head><body>"
        + svg
        + "</body></html>",
        encoding="utf-8",
    )
    png = work / f"{name}.png"
    subprocess.run(
        [
            browser,
            "--headless=new",
            "--disable-gpu",
            "--hide-scrollbars",
            "--force-device-scale-factor=1",
            "--default-background-color=00000000",
            f"--window-size={px},{px}",
            f"--screenshot={png}",
            html.as_uri(),
        ],
        check=True,
        capture_output=True,
    )
    return png


def main() -> None:
    from PIL import Image

    ap = argparse.ArgumentParser()
    ap.add_argument("--browser")
    args = ap.parse_args()
    browser = find_browser(args.browser)

    res = ROOT / "app/src/main/res"
    core_drawable = ROOT / "core/src/main/res/drawable"
    (ROOT / "tools/icon/jasmine_icon.svg").write_text(full_svg(), encoding="utf-8")
    (res / "drawable/ic_launcher_foreground.xml").write_text(
        vector_drawable(mono=False), encoding="utf-8"
    )
    (res / "drawable/ic_launcher_monochrome.xml").write_text(
        vector_drawable(mono=True), encoding="utf-8"
    )
    (core_drawable / "symbol.xml").write_text(
        mono_key_vector_drawable(dp_size=24, fill_fraction=0.86), encoding="utf-8"
    )
    (core_drawable / "logo_key.xml").write_text(
        mono_key_vector_drawable(dp_size=36, fill_fraction=0.88), encoding="utf-8"
    )
    (res / "values/ic_launcher_background.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
        f'    <color name="ic_launcher_background">{BACKGROUND}</color>\n</resources>\n',
        encoding="utf-8",
    )

    with tempfile.TemporaryDirectory() as tmp:
        work = Path(tmp)
        big = 1024
        square = Image.open(rasterize(browser, full_svg(), big, work, "square")).convert("RGBA")
        legacy = Image.open(rasterize(browser, full_svg("squircle"), big, work, "legacy")).convert("RGBA")
        round_ = Image.open(rasterize(browser, full_svg("circle"), big, work, "round")).convert("RGBA")

        square.resize((512, 512), Image.LANCZOS).save(ROOT / "app/src/main/ic_launcher-playstore.png")
        square.resize((512, 512), Image.LANCZOS).save(
            ROOT / "fastlane/metadata/android/en-US/images/icon.png"
        )
        for density, px in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
            d = res / f"mipmap-{density}"
            legacy.resize((px, px), Image.LANCZOS).save(d / "ic_launcher.webp", lossless=True)
            round_.resize((px, px), Image.LANCZOS).save(d / "ic_launcher_round.webp", lossless=True)
    print("ok")


if __name__ == "__main__":
    main()
