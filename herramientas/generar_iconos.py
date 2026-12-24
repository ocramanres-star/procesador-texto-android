#!/usr/bin/env python3
"""Genera FluentIcons.kt a partir de los SVG de herramientas/iconos (RF-061).

Cada icono son capas "R:trazado" separadas por "|", ya en coordenadas de 24 x 24, donde R dice de
qué color va: T (tinta, el del texto del tema), A (azul del distintivo), R (rojo), Y (amarillo) y
H (hueco: borra lo de debajo, para separar el distintivo del icono). Los iconos son de Microsoft
Fluent UI System Icons (licencia MIT, en herramientas/iconos) o están hechos con ellos.

Uso, desde la raíz del repositorio: pip install fonttools; python3 herramientas/generar_iconos.py
"""
import glob
import os
import re
import xml.etree.ElementTree as ET

from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.svgLib.path import parse_path

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "../shared/src/commonMain/kotlin/com/procesadortexto/shared/ui/FluentIcons.kt")
ROLES = {"#424242": "T", "#185abd": "A", "#e81123": "R", "#ffd800": "Y", "#ffffff": "H"}


def number(v):
    return f"{v:.2f}".rstrip("0").rstrip(".").replace("-0.", "-.") or "0"


def matrix(t):
    a = b = 0.0
    k = 1.0
    for fn, args in re.findall(r"(\w+)\(([^)]*)\)", t or ""):
        v = [float(x) for x in re.split(r"[\s,]+", args.strip())]
        if fn == "translate":
            a, b = a + k * v[0], b + k * (v[1] if len(v) > 1 else 0)
        elif fn == "scale":
            k *= v[0]
        else:
            raise SystemExit(f"transform sin soportar: {fn}")
    return k, 0, 0, k, a, b


def layers(e, m, out):
    tag = e.tag.split("}")[-1]
    if tag == "g":
        m = matrix(e.get("transform"))
    for c in e:
        layers(c, m, out)
    if tag not in ("path", "rect"):
        return
    role = ROLES[e.get("fill").lower()]
    pen = SVGPathPen(None, number)
    if tag == "rect":
        x, y, w, h = (float(e.get(n)) for n in ("x", "y", "width", "height"))
        d = f"M{x} {y}h{w}v{h}h{-w}z"
    else:
        d = e.get("d")
    parse_path(d, TransformPen(pen, m))
    if e.get("fill-rule") == "evenodd":
        role = role.lower()
    out.append((role, pen.getCommands()))
    if e.get("stroke"):
        out.append((f"H{e.get('stroke-width')}", pen.getCommands()))


icons = {}
for f in sorted(glob.glob(os.path.join(HERE, "iconos/*.svg"))):
    out = []
    layers(ET.parse(f).getroot(), (1, 0, 0, 1, 0, 0), out)
    icons[os.path.basename(f)[:-4]] = "|".join(f"{r}:{d}" for r, d in out)

with open(OUT, "w", encoding="utf-8") as k:
    k.write("package com.procesadortexto.shared.ui\n\n")
    k.write("/**\n * Trazados de los iconos de serie, uno por comando y por pestaña de la cinta (RF-061). Archivo generado por\n")
    k.write(" * herramientas/generar_iconos.py: no lo edites a mano. Iconos de Microsoft Fluent UI System Icons\n")
    k.write(" * (Copyright (c) 2020 Microsoft Corporation, licencia MIT: herramientas/iconos) o hechos con ellos.\n */\n")
    k.write("internal val FLUENT_ICON_LAYERS: Map<String, String> = mapOf(\n")
    for n, v in icons.items():
        k.write(f'    "{n}" to "{v}",\n')
    k.write(")\n")
print(len(icons), os.path.getsize(OUT))
