#!/usr/bin/env python3
"""Genera los .docx de prueba de maquetación de la Fase 2 (RF-014, RNF-001).

Uso: python3 herramientas/generar_docx_maquetacion.py
Necesita python-docx (licencia MIT) solo para generar los archivos; la app no lo usa.
Los archivos se escriben en shared/src/desktopTest/resources/maquetacion/ y se guardan en
el repositorio. Su referencia de saltos de página (referencia.txt) se obtuvo convirtiéndolos
a PDF con LibreOffice (que imita la maquetación de Word); cuando haya PDF de Word, se cambia.
"""
import os
os.chdir(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "shared", "src", "desktopTest", "resources", "maquetacion"))
import random, docx
from docx.shared import Pt, Cm
from docx.enum.text import WD_ALIGN_PARAGRAPH, WD_BREAK, WD_TAB_ALIGNMENT, WD_TAB_LEADER
from docx.enum.section import WD_ORIENT
random.seed(7)
WORDS = ("el la de que y en un una por con para como más pero sus le ya o este sí porque esta entre cuando muy sin sobre también "
 "me hasta hay donde quien desde todo nos durante todos uno les ni contra otros ese eso ante ellos e esto mí antes algunos qué unos yo otro "
 "otras otra él tanto esa estos mucho quienes nada muchos cual poco ella estar estas algunas algo nosotros documento procesador texto página "
 "maquetación paginación compatibilidad tableta teclado ratón formato estilo párrafo sangría interlineado espaciado extraordinariamente "
 "internacionalización responsabilidades").split()
def frase(n):
    w=[random.choice(WORDS) for _ in range(n)]
    w[0]=w[0].capitalize()
    return " ".join(w)+"."
def texto(nfrases):
    return " ".join(frase(random.randint(5,18)) for _ in range(nfrases))

# 1: texto normal con títulos y listas
d=docx.Document()
d.styles["Normal"].font.name="Calibri"
d.add_heading("Documento de prueba de paginación", 0)
for s in range(8):
    d.add_heading(f"Sección {s+1}: {frase(4)}", 1)
    for k in range(random.randint(3,7)):
        p=d.add_paragraph(texto(random.randint(1,6)))
        if k%3==1: p.alignment=WD_ALIGN_PARAGRAPH.JUSTIFY
        if k==2:
            r=p.add_run(" Negrita y cursiva mezcladas en medio. "); r.bold=True; r.italic=True
    if s==3:
        for i in range(5): d.add_paragraph(frase(random.randint(4,25)), style="List Bullet")
        for i in range(5): d.add_paragraph(frase(random.randint(4,25)), style="List Number")
    if s==5:
        d.add_paragraph().add_run().add_break(WD_BREAK.PAGE)
d.save("01-texto-titulos-listas.docx")

# 2: Times 12 doble espacio
d=docx.Document()
st=d.styles["Normal"]; st.font.name="Times New Roman"; st.font.size=Pt(12)
st.paragraph_format.line_spacing=2.0; st.paragraph_format.space_after=Pt(0)
st.paragraph_format.first_line_indent=Cm(1.25)
for k in range(40):
    p=d.add_paragraph(texto(random.randint(1,5)))
    p.alignment=WD_ALIGN_PARAGRAPH.JUSTIFY
d.save("02-times-doble.docx")

# 3: tabla larga
d=docx.Document()
d.add_paragraph(texto(3))
t=d.add_table(rows=45, cols=3); t.style="Table Grid"
for i,row in enumerate(t.rows):
    row.cells[0].text=str(i+1); row.cells[1].text=frase(random.randint(2,12)); row.cells[2].text=frase(random.randint(2,30))
d.add_paragraph(texto(4))
d.save("03-tabla.docx")

# 4: tabulaciones e índice con puntos
d=docx.Document()
for i in range(60):
    p=d.add_paragraph()
    p.paragraph_format.tab_stops.add_tab_stop(Cm(15.9), WD_TAB_ALIGNMENT.RIGHT, WD_TAB_LEADER.DOTS)
    p.add_run(f"{i+1}.\t" if False else f"Capítulo {i+1} {frase(random.randint(2,8))}\t{random.randint(1,300)}")
    if i%10==0:
        p2=d.add_paragraph(f"A\tB\tC\tD {frase(3)}\tE")
d.save("04-tabulaciones.docx")

# 5: Arial 10, márgenes estrechos, apaisado, viudas
d=docx.Document()
sec=d.sections[0]; sec.orientation=WD_ORIENT.LANDSCAPE; sec.page_width, sec.page_height = sec.page_height, sec.page_width
sec.left_margin=sec.right_margin=Cm(1.5); sec.top_margin=sec.bottom_margin=Cm(1.5)
st=d.styles["Normal"]; st.font.name="Arial"; st.font.size=Pt(10)
for k in range(70):
    d.add_paragraph(texto(random.randint(1,9)))
d.save("05-arial-apaisado.docx")

random.seed(3)  # 06
W="uno dos tres cuatro cinco seis siete ocho nueve diez once doce trece catorce quince dieciséis".split()
def fr(n): return " ".join(random.choice(W) for _ in range(n))+"."
# 06: títulos que caen arriba de página por salto natural (¿se suprime el espacio anterior?)
d=docx.Document(); d.styles["Normal"].font.name="Calibri"
for s in range(12):
    d.add_heading("Título "+str(s+1), 1)
    for k in range(4): d.add_paragraph(" ".join(fr(12) for _ in range(random.randint(1,5))))
d.save("06-titulos-arriba.docx")
