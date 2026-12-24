#!/usr/bin/env python3
"""Icono de PiWord (elegido por Ocram el 2026-12-23): hoja con una π y tablet con la W.

Genera, desde un único dibujo de 260x260:
- androidApp/src/main/res/drawable/ic_launcher_foreground.xml (primer plano del icono adaptativo)
- herramientas/icono-app.svg (icono completo, con las letras ya convertidas en trazados)

Necesita fonttools y las fuentes DejaVu Sans Bold y DejaVu Sans Mono Bold. El PNG y el ICO de escritorio se sacan de
icono-app.svg con: python3 herramientas/generar_icono_app.py --escritorio (usa Playwright y Pillow).
"""
import os
import subprocess
import sys

from fontTools.misc.transform import Identity
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.svgLib.path import parse_path
from fontTools.ttLib import TTFont

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
SANS = TTFont("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf")
MONO = TTFont("/usr/share/fonts/truetype/dejavu/DejaVuSansMono-Bold.ttf")
VIOLET, DARK, FOLD, WHITE = "#7C3AED", "#4C1D95", "#C4B0F5", "#FFFFFF"

# El dibujo original va ampliado un 8 % desde el centro, y la hoja, girada 8 grados.
ALL = Identity.translate(130, 130).scale(1.08).translate(-130, -130)
SHEET = ALL.translate(100, 112).rotate(-8 * 3.141592653589793 / 180).translate(-100, -112)


def path(d, t):
    pen = SVGPathPen(None, ntos=lambda v: f"{v:.2f}".rstrip("0").rstrip("."))
    parse_path(d, TransformPen(pen, t))
    return pen.getCommands()


def letter(font, char, x, y, size, t):
    glyphs = font.getGlyphSet()
    name = font.getBestCmap()[ord(char)]
    s = size / font["head"].unitsPerEm
    pen = SVGPathPen(None, ntos=lambda v: f"{v:.2f}".rstrip("0").rstrip("."))
    glyphs[name].draw(TransformPen(pen, t.translate(x - glyphs[name].width * s / 2, y).scale(s, -s)))
    return pen.getCommands()


def rounded(x, y, w, h, r):
    a = f"a{r} {r} 0 0 1"
    return f"M{x + r} {y}h{w - 2 * r}{a} {r} {r}v{h - 2 * r}{a} {-r} {r}h{-(w - 2 * r)}{a} {-r} {-r}v{-(h - 2 * r)}{a} {r} {-r}z"


def layers(t):
    """Capas (color, trazado), de atrás adelante. El borde de la tablet es un marco relleno."""
    sheet, whole = t.transform(SHEET), t.transform(ALL)
    return [
        (WHITE, path("M61 35h64l40 40v115a12 12 0 0 1-12 12H61a12 12 0 0 1-12-12V47a12 12 0 0 1 12-12z", sheet)),
        (FOLD, path("M125 35v40h40z", sheet)),
        (VIOLET, letter(MONO, "π", 100, 140, 90, sheet)),
        (DARK, path(rounded(111.5, 141.5, 127, 83, 16.5), whole)),
        (WHITE, path(rounded(120.5, 150.5, 109, 65, 7.5), whole)),
        (VIOLET, letter(SANS, "W", 175, 188, 40, whole)),
        (DARK, path("M170.5 210a4.5 4.5 0 1 1 9 0a4.5 4.5 0 1 1-9 0z", whole)),
    ]


# Android enseña un círculo o un cuadrado de 72 de los 108 dp y lo recorta a su gusto: el dibujo
# entero (de 34 a 247 en horizontal y de 25 a 232 en vertical) tiene que caber en ese círculo.
android = Identity.translate(54, 54).scale(0.236).translate(-140, -128)
with open(os.path.join(ROOT, "androidApp/src/main/res/drawable/ic_launcher_foreground.xml"), "w", encoding="utf-8") as f:
    f.write('<?xml version="1.0" encoding="utf-8"?>\n<!-- Generado por herramientas/generar_icono_app.py: no lo edites a mano. -->\n')
    f.write('<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="108dp"\n    android:height="108dp"\n    android:viewportWidth="108"\n    android:viewportHeight="108">\n')
    for color, d in layers(android):
        f.write(f'    <path\n        android:fillColor="{color}"\n        android:pathData="{d}" />\n')
    f.write("</vector>\n")

svg = os.path.join(HERE, "icono-app.svg")
with open(svg, "w", encoding="utf-8") as f:
    f.write(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 260 260"><rect width="260" height="260" rx="58" fill="{VIOLET}"/>\n')
    for color, d in layers(Identity):
        f.write(f'<path fill="{color}" d="{d}"/>\n')
    f.write("</svg>\n")

if "--escritorio" in sys.argv:
    from PIL import Image

    png = os.path.join(ROOT, "desktopApp/src/main/resources/icono.png")
    js = (
        "const{chromium}=require('playwright');(async()=>{const b=await chromium.launch();"
        "const p=await b.newPage({viewport:{width:512,height:512}});"
        "await p.setContent('<style>body{margin:0}svg{width:512px;height:512px;display:block}</style>'+require('fs').readFileSync(process.argv[1],'utf8'));"
        "await p.screenshot({path:process.argv[2],omitBackground:true});await b.close()})()"
    )
    subprocess.run(["node", "-e", js, svg, png], check=True)
    Image.open(png).save(os.path.join(ROOT, "desktopApp/icono.ico"), sizes=[(s, s) for s in (16, 24, 32, 48, 64, 128, 256)])
