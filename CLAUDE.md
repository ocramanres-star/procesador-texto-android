# Instrucciones para Claude

PiWord: procesador de texto para tablet Android, compatible con Word (.docx). Uso personal, código privado.

## Fuente de verdad

- La especificación completa está en `docs/requisitos.md`. Léela antes de cualquier tarea.
- No implementes nada que no esté en la especificación. Si falta algo o hay una contradicción, pregunta a Ocram en lugar de inventarlo.
- Cita el ID del requisito (RF-xxx, RNF-xxx, DOCX-xxx) en commits, pull requests y pruebas.
- Los requisitos se cambian en el documento vivo y luego se reexporta `docs/requisitos.md`; no lo edites para "ajustar" el código.

## Principios que no se negocian

1. Lo que se ve en pantalla es exactamente lo que se imprime o exporta a PDF (WYSIWYG).
2. Ante cualquier duda de comportamiento, imitar a Microsoft Word de escritorio.
3. Toda función con equivalente en Word escribe en el .docx los mismos elementos OOXML nativos que Word.
4. Abrir y guardar un .docx nunca pierde nada: el XML que no se entienda se conserva intacto (DOCX-001).
5. Android (tablet con ratón y teclado) es la prioridad; Windows es secundario y nunca debe comprometer Android.

## Decisiones técnicas cerradas

- Kotlin + Compose Multiplatform (Android + escritorio JVM para Windows). Lógica en código común.
- Motor .docx propio y motor de maquetación/paginación propio sobre el lienzo de Compose.
- Fuentes libres métricamente compatibles (Carlito, Caladea, Liberation, STIX Two Math) + carpeta `fuentes/` del usuario.
- Configuración en JSON: `atajos.json`, `teclado.json`, `estilos.json`, `cinta.json`, `simbolos.json`, `interfaz.json`, `temas.json`.
- Solo dependencias con licencia permisiva (Apache 2.0, MIT, BSD, OFL para fuentes). Nada GPL ni comercial. Única excepción aprobada por Ocram: el diccionario español RLA-ES (MPL 1.1) para la ortografía (DT-005).
- Cada herramienta es un comando registrado; cinta y atajos solo referencian comandos.

## Forma de trabajar

- Trabajo por fases pequeñas; cada fase en su propia rama y pull request.
- Cada pull request incluye pruebas y explica, en español, qué requisitos cubre y cómo probarlo en la tablet.
- Idioma: interfaz, comentarios de cara al usuario, commits y pull requests en español. Identificadores de código en inglés.
