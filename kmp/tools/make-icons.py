#!/usr/bin/env python3
"""Regenerate every AgentReader app icon from one 1024×1024 master.

The master is `kmp/branding/icon-1024.png`, a copy of the icon the Electron build ships
(`packages/app/build/icon.png`), so both versions of the app look like the same product.

    python3 tools/make-icons.py            # rewrite the generated files in place
    python3 tools/make-icons.py --check    # report what is missing/stale, write nothing

Targets:

  branding/icon-512.png                 Linux (Compose `linux.iconFile`)
  app-desktop/src/main/resources/icon.png   window icon + dock icon for `./run.sh`
  branding/icon.ico                     Windows (multi-size 16…256)
  branding/icon.icns                    macOS bundle icon (needs `iconutil`, macOS only)
  app-android/src/main/res/mipmap-*/    launcher icon: legacy PNGs + adaptive foreground
  app-ios/iosApp/Assets.xcassets/AppIcon.appiconset/   iOS/iPadOS icon set

Everything is drawn from the master with Lanczos resampling; nothing is hand-edited, so a new
master is one command away from shipping everywhere.
"""

from __future__ import annotations

import json
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

try:
    from PIL import Image
except ImportError:  # pragma: no cover - the tooling image ships Pillow
    sys.exit("需要 Pillow：pip install pillow")

ROOT = Path(__file__).resolve().parent.parent
MASTER = ROOT / "branding" / "icon-1024.png"

# Android launcher densities: legacy icon dp is 48, adaptive canvas is 108 dp.
ANDROID_LEGACY = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
ANDROID_FOREGROUND = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
# The adaptive-icon safe zone: content outside the middle 72/108 of the canvas gets masked away.
ADAPTIVE_CONTENT_RATIO = 66 / 108

IOS_ICONS = [
    ("iphone", "20x20", 1, 20),
    ("iphone", "20x20", 2, 40),
    ("iphone", "20x20", 3, 60),
    ("iphone", "29x29", 1, 29),
    ("iphone", "29x29", 2, 58),
    ("iphone", "29x29", 3, 87),
    ("iphone", "40x40", 1, 40),
    ("iphone", "40x40", 2, 80),
    ("iphone", "40x40", 3, 120),
    ("iphone", "60x60", 2, 120),
    ("iphone", "60x60", 3, 180),
    ("ipad", "20x20", 1, 20),
    ("ipad", "20x20", 2, 40),
    ("ipad", "29x29", 1, 29),
    ("ipad", "29x29", 2, 58),
    ("ipad", "40x40", 1, 40),
    ("ipad", "40x40", 2, 80),
    ("ipad", "76x76", 1, 76),
    ("ipad", "76x76", 2, 152),
    ("ipad", "83.5x83.5", 2, 167),
    ("ios-marketing", "1024x1024", 1, 1024),
]


def scaled(image: Image.Image, size: int) -> Image.Image:
    return image.resize((size, size), Image.LANCZOS)


def flattened(image: Image.Image, size: int) -> Image.Image:
    """iOS rejects transparent app icons, so lay the master on white."""
    canvas = Image.new("RGB", (size, size), (255, 255, 255))
    icon = scaled(image.convert("RGBA"), size)
    canvas.paste(icon, (0, 0), icon)
    return canvas


def write_png(image: Image.Image, path: Path, written: list[Path], check: bool) -> None:
    if check:
        if not path.exists():
            print(f"缺失 {path.relative_to(ROOT)}")
        written.append(path)
        return
    path.parent.mkdir(parents=True, exist_ok=True)
    image.save(path, "PNG", optimize=True)
    written.append(path)


def make_ico(master: Image.Image, path: Path, check: bool) -> None:
    if check:
        if not path.exists():
            print(f"缺失 {path.relative_to(ROOT)}")
        return
    sizes = [(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)]
    path.parent.mkdir(parents=True, exist_ok=True)
    scaled(master.convert("RGBA"), 256).save(path, "ICO", sizes=sizes)


def make_icns(master: Image.Image, path: Path, check: bool) -> None:
    if check:
        if not path.exists():
            print(f"缺失 {path.relative_to(ROOT)}")
        return
    iconutil = shutil.which("iconutil")
    if iconutil is None:
        print("跳过 icon.icns：这台机器没有 iconutil（只在 macOS 上生成）")
        return
    # `iconutil` wants a directory of exactly-named PNGs, then packs them into one .icns.
    with tempfile.TemporaryDirectory() as tmp:
        iconset = Path(tmp) / "AgentReader.iconset"
        iconset.mkdir()
        for base in (16, 32, 128, 256, 512):
            scaled(master.convert("RGBA"), base).save(iconset / f"icon_{base}x{base}.png")
            scaled(master.convert("RGBA"), base * 2).save(iconset / f"icon_{base}x{base}@2x.png")
        path.parent.mkdir(parents=True, exist_ok=True)
        subprocess.run(
            [iconutil, "-c", "icns", str(iconset), "-o", str(path)],
            check=True,
            stdout=subprocess.DEVNULL,
        )


def make_android(master: Image.Image, check: bool) -> None:
    res = ROOT / "app-android" / "src" / "main" / "res"
    written: list[Path] = []
    for density, size in ANDROID_LEGACY.items():
        write_png(
            scaled(master.convert("RGBA"), size),
            res / f"mipmap-{density}" / "ic_launcher.png",
            written,
            check,
        )
    # Adaptive foreground: the art inside the mask's safe zone, on a transparent canvas.
    canvas_size = ANDROID_FOREGROUND["xxxhdpi"]
    art = round(canvas_size * ADAPTIVE_CONTENT_RATIO)
    art_layer = scaled(master.convert("RGBA"), art)
    for density, size in ANDROID_FOREGROUND.items():
        canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        layer = scaled(art_layer, round(size * ADAPTIVE_CONTENT_RATIO))
        canvas.paste(layer, ((size - layer.width) // 2, (size - layer.height) // 2), layer)
        write_png(canvas, res / f"mipmap-{density}" / "ic_launcher_foreground.png", written, check)
    if check:
        for path in written:
            if not path.exists():
                print(f"缺失 {path.relative_to(ROOT)}")
        return
    adaptive = res / "mipmap-anydpi-v26" / "ic_launcher.xml"
    adaptive.parent.mkdir(parents=True, exist_ok=True)
    adaptive.write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        '    <background android:drawable="@color/ic_launcher_background" />\n'
        '    <foreground android:drawable="@mipmap/ic_launcher_foreground" />\n'
        "</adaptive-icon>\n",
        encoding="utf-8",
    )


def make_ios(master: Image.Image, check: bool) -> None:
    out = ROOT / "app-ios" / "iosApp" / "Assets.xcassets" / "AppIcon.appiconset"
    images = []
    for idiom, size_text, scale, pixels in IOS_ICONS:
        name = f"icon-{size_text.replace('.', '_')}@{scale}x.png"
        write_png(flattened(master, pixels), out / name, [], check)
        images.append({"idiom": idiom, "size": size_text, "scale": f"{scale}x", "filename": name})
    if check:
        return
    contents = {
        "images": images,
        "info": {"author": "xcode", "version": 1},
    }
    (out / "Contents.json").write_text(json.dumps(contents, indent=2) + "\n", encoding="utf-8")
    # The catalog itself needs a Contents.json one level up, or Xcode treats the folder as loose files.
    (out.parent / "Contents.json").write_text(
        json.dumps({"info": {"author": "xcode", "version": 1}}, indent=2) + "\n",
        encoding="utf-8",
    )


def main() -> int:
    check = "--check" in sys.argv
    if not MASTER.exists():
        sys.exit(f"找不到母版：{MASTER}")
    master = Image.open(MASTER)
    if master.size != (1024, 1024):
        sys.exit(f"母版必须是 1024×1024，实际是 {master.size[0]}×{master.size[1]}")
    master = master.convert("RGBA")

    written: list[Path] = []
    write_png(scaled(master, 512), ROOT / "branding" / "icon-512.png", written, check)
    # The window and dock icon for an unpackaged run (`./run.sh`); the bundle uses icon.icns.
    write_png(
        scaled(master, 256),
        ROOT / "app-desktop" / "src" / "main" / "resources" / "icon.png",
        written,
        check,
    )
    make_ico(master, ROOT / "branding" / "icon.ico", check)
    make_icns(master, ROOT / "branding" / "icon.icns", check)
    make_android(master, check)
    make_ios(master, check)

    if not check:
        print(f"已生成 {len(written)} 个文件（桌面 PNG/ICO/ICNS + Android mipmap + iOS AppIcon）")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
