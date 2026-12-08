#!/usr/bin/env python3
"""Genera los .docx de prueba de la Fase 1 (DOCX-001, DOCX-009, DOCX-010, DOCX-017).

Uso: python3 herramientas/generar_docx_prueba.py
Necesita python-docx (licencia MIT) solo para generar los archivos; la app no lo usa.
Los archivos se escriben en shared/src/desktopTest/resources/docx/ y se guardan en el
repositorio, así que no hace falta volver a generarlos salvo para añadir casos.
"""
import io
import os
import zipfile

import docx

SALIDA = os.path.join(os.path.dirname(__file__), "..", "shared", "src", "desktopTest", "resources", "docx")
FECHA = (2026, 12, 8, 10, 0, 0)


class SoloEscritura(io.RawIOBase):
    """Flujo no posicionable: obliga a zipfile a usar descriptores de datos (bit 3)."""

    def __init__(self):
        self.datos = bytearray()

    def writable(self):
        return True

    def write(self, b):
        self.datos += b
        return len(b)


def base_python_docx(con_comentario=True):
    d = docx.Document()
    d.add_heading("Documento de prueba de ida y vuelta", level=1)
    p = d.add_paragraph("Texto normal, ")
    p.add_run("negrita").bold = True
    p.add_run(", ")
    p.add_run("cursiva").italic = True
    p.add_run(" y caracteres especiales: ñ á é í ó ú ü ¿? ¡! € « » — 😀 & < >.")
    if con_comentario:
        r = d.add_paragraph("Este párrafo tiene un comentario.").runs[0]
        d.add_comment(r, text="Comentario de prueba (DOCX-009)", author="Ocram", initials="O")
    tabla = d.add_table(rows=2, cols=2)
    tabla.style = "Table Grid"
    for i, fila in enumerate(tabla.rows):
        for j, celda in enumerate(fila.cells):
            celda.text = f"Celda {i + 1},{j + 1}"
    d.sections[0].header.paragraphs[0].text = "Encabezado de prueba"
    d.core_properties.author = "Pruebas"
    buf = io.BytesIO()
    d.save(buf)
    return buf.getvalue()


def leer(zbytes):
    with zipfile.ZipFile(io.BytesIO(zbytes)) as z:
        return [(i.filename, z.read(i.filename)) for i in z.infolist()]


def escribir(nombre, partes, almacenadas=(), descriptores=False, directorios=(), comentario=b""):
    destino = SoloEscritura() if descriptores else io.BytesIO()
    with zipfile.ZipFile(destino, "w") as z:
        for d in directorios:
            z.writestr(zipfile.ZipInfo(d, FECHA), b"")
        for nombre_parte, datos in partes:
            info = zipfile.ZipInfo(nombre_parte, FECHA)
            info.compress_type = zipfile.ZIP_STORED if nombre_parte in almacenadas else zipfile.ZIP_DEFLATED
            if descriptores:
                with z.open(info, "w") as f:
                    f.write(datos)
            else:
                z.writestr(info, datos)
        z.comment = comentario
    datos = destino.datos if descriptores else destino.getvalue()
    with open(os.path.join(SALIDA, nombre), "wb") as f:
        f.write(bytes(datos))


def reemplazar(partes, nombre, viejo, nuevo):
    for i, (n, d) in enumerate(partes):
        if n == nombre:
            texto = d.decode("utf-8")
            assert viejo in texto, f"no se encuentra {viejo!r} en {nombre}"
            partes[i] = (n, texto.replace(viejo, nuevo, 1).encode("utf-8"))
            return
    raise KeyError(nombre)


W = 'xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"'

# Revisiones de control de cambios (DOCX-010): inserción, eliminación y cambio de formato.
REVISIONES = (
    '<w:p><w:r><w:t xml:space="preserve">Revisiones: </w:t></w:r>'
    '<w:ins w:id="901" w:author="Ocram" w:date="2026-12-08T10:00:00Z"><w:r><w:t>texto insertado</w:t></w:r></w:ins>'
    '<w:del w:id="902" w:author="Ocram" w:date="2026-12-08T10:01:00Z"><w:r><w:delText xml:space="preserve"> texto borrado</w:delText></w:r></w:del>'
    '<w:r><w:rPr><w:b/><w:rPrChange w:id="903" w:author="Ocram" w:date="2026-12-08T10:02:00Z"><w:rPr/></w:rPrChange></w:rPr>'
    '<w:t xml:space="preserve"> formato cambiado</w:t></w:r></w:p>'
)

CUSTOM_XML = (
    "﻿<?xml version='1.0' encoding='UTF-8' standalone='yes'?>\r\n"
    "<!-- XML de cliente: la app no lo entiende y debe conservarlo tal cual -->\r\n"
    "<datos xmlns='urn:ejemplo:datos'  version = '1' >\r\n"
    "  <valor tipo=\"texto\">Entidades: &amp; &lt; &gt; &quot; &apos; &#241; &#xF1;</valor>\r\n"
    "  <codigo><![CDATA[if (a < b && c > d) { /* tal cual */ }]]></codigo>\r\n"
    "  <?instruccion de-proceso?>\r\n"
    "  <vacio   />\r\n"
    "</datos >\r\n"
)


def comentarios_y_revisiones():
    partes = leer(base_python_docx())
    reemplazar(partes, "word/document.xml", "<w:sectPr", REVISIONES + "<w:sectPr")
    # Parte desconocida enlazada con un tipo de relación que la app no conoce.
    reemplazar(partes, "word/_rels/document.xml.rels", "</Relationships>",
               '<Relationship Id="rIdDesconocida" Type="urn:ejemplo:relaciones:desconocida" '
               'Target="extension/datos-desconocidos.bin"/></Relationships>')
    reemplazar(partes, "word/_rels/document.xml.rels", "</Relationships>",
               '<Relationship Id="rIdCustomXml" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/customXml" '
               'Target="../customXml/item2.xml"/></Relationships>')
    reemplazar(partes, "[Content_Types].xml", "</Types>",
               '<Default Extension="bin" ContentType="application/octet-stream"/></Types>')
    partes.append(("word/extension/datos-desconocidos.bin", bytes(range(256)) * 4))
    partes.append(("customXml/item2.xml", CUSTOM_XML.encode("utf-8")))
    escribir("comentarios-y-revisiones.docx", partes, almacenadas=("[Content_Types].xml",))


def macros():
    partes = leer(base_python_docx(con_comentario=False))
    reemplazar(partes, "[Content_Types].xml",
               "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml",
               "application/vnd.ms-word.document.macroEnabled.main+xml")
    reemplazar(partes, "[Content_Types].xml", "</Types>",
               '<Default Extension="bin" ContentType="application/vnd.ms-office.vbaProject"/></Types>')
    reemplazar(partes, "word/_rels/document.xml.rels", "</Relationships>",
               '<Relationship Id="rIdVba" Type="http://schemas.microsoft.com/office/2006/relationships/vbaProject" '
               'Target="vbaProject.bin"/></Relationships>')
    partes.append(("word/vbaProject.bin", b"\xd0\xcf\x11\xe0 proyecto VBA ficticio " * 20))
    escribir("macros.docm", partes)


def estructura_zip_rara():
    """ZIP con descriptores de datos, carpetas, partes sin comprimir y comentario de ZIP."""
    partes = leer(base_python_docx(con_comentario=False))
    escribir("estructura-zip-rara.docx", partes, almacenadas=("word/styles.xml",), descriptores=True,
             directorios=("word/", "docProps/"), comentario="Comentario del ZIP".encode("utf-8"))


def basico():
    with open(os.path.join(SALIDA, "basico.docx"), "wb") as f:
        f.write(base_python_docx(con_comentario=False))


if __name__ == "__main__":
    os.makedirs(SALIDA, exist_ok=True)
    basico()
    comentarios_y_revisiones()
    macros()
    estructura_zip_rara()
    print("Generados en", os.path.abspath(SALIDA))
