# PiWord

PiWord es un procesador de texto para tablet Android, compatible con documentos de Word (.docx), pensado para usarse con ratón y teclado como Word de escritorio. Se puede compilar también para Windows.

- Especificación: [docs/requisitos.md](docs/requisitos.md)
- Instrucciones para Claude: [CLAUDE.md](CLAUDE.md)

Estado: especificación en la versión 0.15. Fases 0 a 5 terminadas (abrir, ver, editar y guardar .docx; estilos, listas y tablas básicas); Fase 6 (resto de la pestaña Tabla) en curso.

Uso personal. Todos los derechos reservados.

## Estructura del código

- `shared/`: código común para Android y Windows (DT-001).
- `androidApp/`: app de Android, plataforma prioritaria (Android 8.0 o superior, RNF-004).
- `desktopApp/`: app de escritorio JVM para Windows, plataforma secundaria.
- `shared/src/commonMain/kotlin/com/procesadortexto/shared/docx/`: motor .docx propio (ZIP, XML sin pérdidas, paquete OPC; DT-002).
- `pruebas/corpus-docx/`: documentos reales para la prueba de ida y vuelta (DOCX-001).
- `herramientas/`: utilidades de desarrollo (generar los .docx de prueba).
- `.github/workflows/compilar.yml`: compila el APK (optimizado, el que se instala) y ejecuta las pruebas en cada cambio.
