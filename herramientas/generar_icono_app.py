#!/usr/bin/env python3
"""Icono de PiWord (pedido por Ocram el 2026-12-25): hoja blanca con una π sobre fondo azul, a juego con PiExplorer.

Genera, desde un único dibujo en la cuadrícula de 108x108 del icono adaptativo de Android:
- androidApp/src/main/res/drawable/ic_launcher_foreground.xml (primer plano del icono adaptativo)
- androidApp/src/main/res/values/colors.xml (color del fondo)
- herramientas/icono-app.svg (icono completo, con las esquinas redondeadas de PiExplorer)

El PNG y el ICO de escritorio se sacan de icono-app.svg con:
python3 herramientas/generar_icono_app.py --escritorio (usa Playwright y Pillow).
"""
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
RES = os.path.join(ROOT, "androidApp/src/main/res")
BLUE, FOLD, WHITE = "#185ABD", "#A9D3F8", "#FFFFFF"

# Capas (color, trazado), de atrás adelante. Android enseña los 72x72 centrales y los recorta a su gusto; el
# dibujo cabe entero en el círculo de 66 de diámetro que ningún recorte toca. La π es la misma que la de PiExplorer.
LAYERS = [
    (WHITE, "M40 29H59L72 42V75a4 4 0 0 1-4 4H40a4 4 0 0 1-4-4V33a4 4 0 0 1 4-4z"),
    (FOLD, "M59 29L72 42H63a4 4 0 0 1-4-4z"),
    (
        BLUE,
        "M65.04 48.42V52.82H61.88V63.23Q61.88 65.75 62.36 66.36Q62.84 66.98 64.21 66.98Q64.69 66.98 65.03 66.96"
        "Q65.36 66.94 65.67 66.9V70.57Q64.81 70.83 63.84 70.94Q62.88 71.06 61.8 71.06Q60.26 71.06 59.15 70.73"
        "Q58.03 70.4 57.45 69.77Q56.84 69.15 56.58 68.31Q56.31 67.47 56.31 65.75V65.07V52.82H50.96V70.3H45.4V52.82"
        "H42.23V48.42Z",
    ),
]
NOTE = '<?xml version="1.0" encoding="utf-8"?>\n<!-- Generado por herramientas/generar_icono_app.py: no lo edites a mano. -->\n'

with open(os.path.join(RES, "drawable/ic_launcher_foreground.xml"), "w", encoding="utf-8") as f:
    f.write(NOTE)
    f.write('<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="108dp"\n    android:height="108dp"\n    android:viewportWidth="108"\n    android:viewportHeight="108">\n')
    for color, d in LAYERS:
        f.write(f'    <path\n        android:fillColor="{color}"\n        android:pathData="{d}" />\n')
    f.write("</vector>\n")

with open(os.path.join(RES, "values/colors.xml"), "w", encoding="utf-8") as f:
    f.write(f'{NOTE}<resources>\n    <color name="ic_launcher_background">{BLUE}</color>\n</resources>\n')

svg = os.path.join(HERE, "icono-app.svg")
with open(svg, "w", encoding="utf-8") as f:
    f.write(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="18 18 72 72"><rect x="18" y="18" width="72" height="72" rx="9.4" fill="{BLUE}"/>\n')
    for color, d in LAYERS:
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
