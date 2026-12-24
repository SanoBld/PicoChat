#!/usr/bin/env python3
"""Writes BrandPaths.kt from the files of svg/. See README.md."""
import re
import xml.etree.ElementTree as ET
from pathlib import Path

from svgpathtools import parse_path

HERE = Path(__file__).parent
OUT = HERE.parent.parent / "shared/src/commonMain/kotlin/com/picochat/app/ui/components/BrandPaths.kt"
NAMED = {"gold": "#FFD700", "black": "#000000", "white": "#FFFFFF"}

HEAD = '''// Made by tools/brand-logos/make.py: do not edit by hand.
package com.picochat.app.ui.components

/** A straight gradient, in the units of the logo. */
internal class BrandGradient(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val stops: List<Pair<Float, Long>>)

/** One shape of a logo. Without [color] nor [gradient] it takes the colour of the text around it. */
internal class BrandLayer(
    val d: String,
    val evenOdd: Boolean = false,
    val color: Long? = null,
    val gradient: BrandGradient? = null,
    val alpha: Float = 1f,
)

internal class BrandSvg(val minX: Float, val minY: Float, val width: Float, val height: Float, val layers: List<BrandLayer>)

/** Logos of the AIs and services. "name-mono" is the version for a single colour, when the usual one would be a blot. */
internal object BrandPaths {
    val all: Map<String, BrandSvg> = mapOf(
'''


def tag(e):
    return e.tag.split("}")[-1]


def num(v):
    return f"{round(v, 3):g}f"


def argb(color, opacity=1.0):
    color = NAMED.get(color, color).lstrip("#")
    if len(color) == 3:
        color = "".join(c * 2 for c in color)
    if not re.fullmatch(r"[0-9a-fA-F]{6}", color):
        raise ValueError(f"unknown colour {color}")
    return f"0x{round(opacity * 255):02X}{color.upper()}"


def share(v):
    return float(v[:-1]) / 100 if v.endswith("%") else float(v)


TOKEN = re.compile(r"[A-Za-z]|[-+]?(?:\d*\.\d+|\d+\.?)(?:[eE][-+]?\d+)?")


def spaced(d):
    """The path with every number apart. In an arc the two flags may be glued to what follows ("00-.9"),
    which the app's parser reads as one number."""
    out, command, index, at = [], "", 0, 0
    while at < len(d):
        if d[at] in " ,\t\r\n":
            at += 1
            continue
        flag = command in "aA" and index % 7 in (3, 4) and d[at] in "01"
        token = d[at] if flag else TOKEN.match(d, at).group()
        at += len(token)
        if token.isalpha():
            command, index = token, 0
        else:
            index += 1
        out.append(token)
    return " ".join(out)


def outline(e):
    if tag(e) == "path":
        return spaced(e.get("d"))
    cx, cy = float(e.get("cx")), float(e.get("cy"))
    rx, ry = float(e.get("rx") or e.get("r")), float(e.get("ry") or e.get("r"))
    return f"M{cx - rx:g} {cy:g}a{rx:g} {ry:g} 0 1 0 {2 * rx:g} 0a{rx:g} {ry:g} 0 1 0 {-2 * rx:g} 0z"


def gradient(g, d):
    if tag(g) != "linearGradient" or g.get("gradientTransform"):
        raise ValueError(f"{tag(g)} not supported")
    x1, y1, x2, y2 = (share(g.get(k, v)) for k, v in (("x1", "0"), ("y1", "0"), ("x2", "100%"), ("y2", "0")))
    if g.get("gradientUnits") != "userSpaceOnUse":
        left, right, top, bottom = parse_path(d).bbox()
        x1, x2 = (left + x * (right - left) for x in (x1, x2))
        y1, y2 = (top + y * (bottom - top) for y in (y1, y2))
    stops = ", ".join(
        f"{num(share(s.get('offset', '0')))} to {argb(s.get('stop-color'), float(s.get('stop-opacity', 1)))}" for s in g
    )
    return f"BrandGradient({num(x1)}, {num(y1)}, {num(x2)}, {num(y2)}, listOf({stops}))"


def logo(file):
    root = ET.parse(file).getroot()
    ids = {e.get("id"): e for e in root.iter() if e.get("id")}
    layers = []
    for e in root:
        if tag(e) in ("title", "defs"):
            continue
        if tag(e) not in ("path", "circle", "ellipse") or e.get("transform"):
            raise ValueError(f"{tag(e)} not supported")
        d = outline(e)
        args = [f'"{d}"']
        if (e.get("fill-rule") or root.get("fill-rule")) == "evenodd":
            args.append("evenOdd = true")
        fill = e.get("fill") or root.get("fill") or "currentColor"
        if fill.startswith("url("):
            args.append(f"gradient = {gradient(ids[fill[5:-1]], d)}")
        elif fill != "currentColor":
            args.append(f"color = {argb(fill)}")
        if e.get("fill-opacity"):
            args.append(f"alpha = {num(float(e.get('fill-opacity')))}")
        layers.append(f"            BrandLayer({', '.join(args)}),\n")
    box = ", ".join(num(float(v)) for v in root.get("viewBox").split())
    return f'        "{file.stem}" to BrandSvg({box}, listOf(\n{"".join(layers)}        )),\n'


def main():
    parts = []
    for file in sorted((HERE / "svg").glob("*.svg")):
        try:
            parts.append(logo(file))
        except Exception as problem:
            raise SystemExit(f"{file.name}: {problem}")
    OUT.write_text(HEAD + "".join(parts) + "    )\n}\n")
    print(f"{len(parts)} logos written to {OUT.name}")


if __name__ == "__main__":
    main()
