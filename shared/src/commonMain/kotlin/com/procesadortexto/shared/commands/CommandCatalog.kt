package com.procesadortexto.shared.commands

/**
 * Un comando de la app (RNF-012): la cinta y los atajos solo lo nombran por [id].
 * [glyph] es el "icono" del botón (letras como en Word en español: N, K, S) y [label]
 * el texto que lo acompaña o el del tooltip.
 */
class CommandInfo(val id: String, val label: String, val glyph: String? = null, val requirement: String? = null)

/** Qué hace un comando en esta pantalla y si está disponible ahora mismo. */
class CommandHandler(
    val enabled: () -> Boolean = { true },
    /** null = no es un interruptor; true/false = botón activado o no (negrita…). */
    val checked: () -> Boolean? = { null },
    /** Si no es null, el botón abre un menú con estas opciones (fuente, tamaño, color…). */
    val menu: (() -> List<MenuOption>)? = null,
    /** Texto que muestra el botón en lugar del nombre (p. ej. la fuente actual). */
    val text: (() -> String?)? = null,
    val run: () -> Unit = {},
)

/** Una opción de un menú de la cinta; [swatch] es un color ARGB para las muestras de color. */
class MenuOption(
    val label: String,
    val checked: Boolean = false,
    val swatch: Long? = null,
    /** Botón ✕ a la derecha que quita la opción sin cerrar el menú (recientes, RF-040). */
    val remove: (() -> Unit)? = null,
    /** Pide confirmación antes de [action], con este texto. */
    val confirm: String? = null,
    /** Línea de separación encima de la opción (p. ej. antes de los estilos de carácter). */
    val separatorBefore: Boolean = false,
    val action: () -> Unit,
)

/** Todos los comandos que aparecen en la especificación; los que no tienen manejador llegan en fases posteriores. */
object CommandCatalog {
    val all: List<CommandInfo> = listOf(
        // Archivo
        CommandInfo("nuevo", "Nuevo", null, "RF-001"),
        CommandInfo("nuevoDesdePlantilla", "Nuevo desde plantilla", null, "RF-041"),
        CommandInfo("abrir", "Abrir", "📂", "RF-002"),
        CommandInfo("recientes", "Recientes", null, "RF-040"),
        CommandInfo("guardar", "Guardar", "💾", "RF-003"),
        CommandInfo("guardarComo", "Guardar como", null, "RF-003"),
        CommandInfo("guardarComoPlantilla", "Guardar como plantilla", null, "RF-041"),
        CommandInfo("imprimirPdf", "Imprimir a PDF", null, "RF-049"),
        CommandInfo("exportarPdf", "Exportar a PDF", null, "RF-049"),
        CommandInfo("imprimir", "Imprimir", null, "RF-026"),
        CommandInfo("historialVersiones", "Historial de versiones", null, "RF-032"),
        CommandInfo("opciones", "Opciones", "⚙", "RF-046"),
        CommandInfo("recargarConfiguracion", "Recargar configuración", "⟳", "RF-025"),
        // Barra rápida y portapapeles
        CommandInfo("deshacer", "Deshacer", "↶", "RF-006"),
        CommandInfo("rehacer", "Rehacer", "↷", "RF-006"),
        CommandInfo("pegar", "Pegar", "📋", "RF-005"),
        CommandInfo("pegadoEspecial", "Pegado especial", null, "RF-039"),
        CommandInfo("cortar", "Cortar", "✂", "RF-005"),
        CommandInfo("copiar", "Copiar", null, "RF-005"),
        CommandInfo("copiarFormato", "Copiar formato", null, "RF-039"),
        CommandInfo("pegarFormato", "Pegar formato", null, "RF-039"),
        CommandInfo("copiarEstilo", "Copiar estilo", null, "RF-055"),
        // Fuente
        CommandInfo("fuente", "Fuente", null, "RF-007"),
        CommandInfo("tamanoFuente", "Tamaño", null, "RF-007"),
        CommandInfo("aumentarTamano", "Aumentar tamaño", "A⁺", "RF-007"),
        CommandInfo("reducirTamano", "Reducir tamaño", "A⁻", "RF-007"),
        CommandInfo("negrita", "Negrita", "N", "RF-007"),
        CommandInfo("cursiva", "Cursiva", "K", "RF-007"),
        CommandInfo("subrayado", "Subrayado", "S", "RF-007"),
        CommandInfo("tachado", "Tachado", "abc", "RF-007"),
        CommandInfo("subindice", "Subíndice", "x₂", "RF-007"),
        CommandInfo("superindice", "Superíndice", "x²", "RF-007"),
        CommandInfo("colorFuente", "Color de fuente", "A", "RF-007"),
        CommandInfo("resaltado", "Resaltado", "ab", "RF-007"),
        CommandInfo("borrarFormato", "Borrar formato", null, "RF-016"),
        // Párrafo
        CommandInfo("vinetas", "Viñetas", "•≡", "RF-010"),
        CommandInfo("listaNumerada", "Lista numerada", "1≡", "RF-010"),
        CommandInfo("disminuirSangria", "Disminuir sangría", "⇤", "RF-008"),
        CommandInfo("aumentarSangria", "Aumentar sangría", "⇥", "RF-008"),
        CommandInfo("alinearIzquierda", "Alinear a la izquierda", "Izq", "RF-008"),
        CommandInfo("centrar", "Centrar", "Centro", "RF-008"),
        CommandInfo("alinearDerecha", "Alinear a la derecha", "Der", "RF-008"),
        CommandInfo("justificar", "Justificar", "Just", "RF-008"),
        CommandInfo("interlineado", "Interlineado", "↕", "RF-008"),
        CommandInfo("mostrarTodo", "Mostrar todo", "¶", "RF-031"),
        CommandInfo("parrafo", "Párrafo…", null, "RF-008"),
        CommandInfo("estilos", "Estilos", null, "RF-009"),
        CommandInfo("cuadroEstilos", "Administrar estilos…", null, "RF-062"),
        // Edición
        CommandInfo("buscar", "Buscar", "🔍", "RF-013"),
        CommandInfo("reemplazar", "Reemplazar", null, "RF-013"),
        CommandInfo("seleccionarTodo", "Seleccionar todo", null, "RF-005"),
        // Insertar
        CommandInfo("imagen", "Imagen", "🖼", "RF-012"),
        CommandInfo("tamanoImagen", "Tamaño de imagen", "⤡", "RF-027"),
        CommandInfo("ajusteTexto", "Ajustar texto", "⧉", "RF-027"),
        CommandInfo("recortar", "Recortar", "⌗", "RF-027"),
        CommandInfo("recortarMedidas", "Recortar con medidas", null, "RF-027"),
        CommandInfo("bordeImagen", "Borde de imagen", "▢", "RF-027"),
        CommandInfo("rellenoForma", "Relleno de forma", null, "DOCX-013"),
        CommandInfo("tabla", "Tabla", "▦", "RF-011"),
        CommandInfo("ecuacion", "Ecuación", "π", "RF-019"),
        CommandInfo("indice", "Índice", null, "RF-018"),
        CommandInfo("actualizarIndice", "Actualizar índice", null, "RF-018"),
        CommandInfo("saltoPagina", "Salto de página", "⤓", "RF-029"),
        CommandInfo("saltoColumna", "Salto de columna", null, "RF-030"),
        CommandInfo("saltoSeccionPagina", "Salto de sección (página siguiente)", null, "RF-030"),
        CommandInfo("saltoSeccionContinuo", "Salto de sección (continuo)", null, "RF-030"),
        CommandInfo("hipervinculo", "Hipervínculo", "🔗", "RF-037"),
        CommandInfo("abrirVinculo", "Abrir hipervínculo", null, "RF-037"),
        CommandInfo("quitarVinculo", "Quitar hipervínculo", null, "RF-037"),
        CommandInfo("encabezado", "Encabezado", null, "RF-033"),
        CommandInfo("piePagina", "Pie de página", null, "RF-033"),
        CommandInfo("numeroPagina", "Número de página", "#", "RF-033"),
        CommandInfo("primeraPaginaDiferente", "Primera página diferente", null, "RF-033"),
        CommandInfo("paresImparesDiferentes", "Páginas pares e impares diferentes", null, "RF-033"),
        CommandInfo("cerrarEncabezado", "Cerrar encabezado y pie de página", "✕", "RF-033"),
        CommandInfo("simbolo", "Símbolo", "Ω", "RF-042"),
        // Disposición
        CommandInfo("unaColumna", "Una columna", null, "RF-030"),
        CommandInfo("dosColumnas", "Dos columnas", null, "RF-030"),
        CommandInfo("tresColumnas", "Tres columnas", null, "RF-030"),
        CommandInfo("margenes", "Márgenes", null, "DOCX-007"),
        CommandInfo("orientacion", "Orientación", null, "DOCX-007"),
        CommandInfo("tamanoPapel", "Tamaño de papel", null, "DOCX-007"),
        // Referencias
        CommandInfo("notaPie", "Insertar nota al pie", null, "RF-038"),
        CommandInfo("insertarTitulo", "Insertar título", null, "RF-043"),
        CommandInfo("actualizarCampos", "Actualizar campos", null, "RF-043"),
        CommandInfo("notaFinal", "Insertar nota al final", null, "RF-038"),
        CommandInfo("archivosConfiguracion", "Archivos de configuración…", null, "RF-025"),
        CommandInfo("referenciaCruzada", "Referencia cruzada", null, "RF-043"),
        CommandInfo("administrarTitulos", "Administrar títulos", null, "RF-043"),
        CommandInfo("administrarReferencias", "Administrar referencias", null, "RF-043"),
        CommandInfo("modificarTitulo", "Modificar título…", null, "RF-043"),
        CommandInfo("modificarReferencia", "Modificar referencia cruzada…", null, "RF-043"),
        // Vista
        CommandInfo("panelNavegacion", "Panel de navegación", null, "RF-017"),
        CommandInfo("fijarPanelNavegacion", "Fijar el panel de navegación", null, "RF-017"),
        CommandInfo("panelSimbolos", "Símbolos de ecuación", null, "RF-021"),
        CommandInfo("zoom100", "100 %", null, "RF-036"),
        CommandInfo("anchoPagina", "Ancho de página", null, "RF-036"),
        CommandInfo("paginaCompleta", "Página completa", null, "RF-036"),
        CommandInfo("documentosAbiertos", "Documentos abiertos", null, "RF-044"),
        CommandInfo("cambiarDocumento", "Cambiar de documento", null, "RF-044"),
        CommandInfo("cerrarDocumento", "Cerrar documento", "✕", "RF-044"),
        CommandInfo("nuevaVentana", "Nueva ventana", null, "RF-051"),
        CommandInfo("pasarAVentana", "Pasar a otra ventana", null, "RF-051"),
        CommandInfo("vistaDoble", "Vista doble", null, "RF-044"),
        CommandInfo("modoOscuro", "Modo oscuro", "◐", "RF-045"),
        CommandInfo("modoTactil", "Modo táctil", "☝", "RF-048"),
        // Menú ☰ de la barra inferior (RF-063).
        CommandInfo("verBarraSuperior", "Barra superior", null, "RF-063"),
        CommandInfo("verBarraHerramientas", "Barra de herramientas", null, "RF-063"),
        CommandInfo("verBarraInferior", "Barra inferior", null, "RF-063"),
        CommandInfo("fijarBarraSuperior", "Fijar la barra superior", null, "RF-063"),
        CommandInfo("fijarBarraHerramientas", "Fijar la barra de herramientas", null, "RF-063"),
        CommandInfo("fijarBarraInferior", "Fijar la barra inferior", null, "RF-063"),
        CommandInfo("girarBarraSuperior", "Girar la barra superior", null, "RF-063"),
        CommandInfo("girarBarraHerramientas", "Girar la barra de herramientas", null, "RF-063"),
        CommandInfo("girarBarraInferior", "Girar la barra inferior", null, "RF-063"),
        CommandInfo("girarPanelNavegacion", "Girar el panel de navegación", null, "RF-063"),
        CommandInfo("modoVisualizacion", "Modo visualización", null, "RF-063"),
        // Vista > Revisión (RF-034).
        CommandInfo("revisarOrtografia", "Ortografía", null, "RF-034"),
        CommandInfo("revisarGramatica", "Gramática", null, "RF-034"),
        CommandInfo("diccionarioPersonal", "Diccionario personal", null, "RF-034"),
        CommandInfo("idiomaRevision", "Idioma", null, "RF-034"),
        // Pestaña Tabla (RF-011): aparece con el cursor en una tabla.
        CommandInfo("insertarFilaArriba", "Insertar arriba", null, "RF-011"),
        CommandInfo("insertarFilaAbajo", "Insertar abajo", null, "RF-011"),
        CommandInfo("insertarColumnaIzquierda", "Insertar a la izquierda", null, "RF-011"),
        CommandInfo("insertarColumnaDerecha", "Insertar a la derecha", null, "RF-011"),
        CommandInfo("eliminarFila", "Eliminar fila", null, "RF-011"),
        CommandInfo("eliminarColumna", "Eliminar columna", null, "RF-011"),
        CommandInfo("eliminarTabla", "Eliminar tabla", null, "RF-011"),
        CommandInfo("combinarCeldas", "Combinar celdas", null, "RF-011"),
        CommandInfo("dividirCeldas", "Dividir celdas", null, "RF-011"),
        CommandInfo("alineacionCelda", "Alineación", null, "RF-011"),
        CommandInfo("sombreadoCelda", "Sombreado", null, "RF-011"),
        CommandInfo("regla", "Regla", null, "RF-054"),
        CommandInfo("pantallaCompleta", "Pantalla completa", null, "RF-060"),
        CommandInfo("estiloBorde", "Estilo de borde", null, "RF-011"),
        CommandInfo("grosorBorde", "Grosor de pluma", null, "RF-011"),
        CommandInfo("colorBorde", "Color de pluma", null, "RF-011"),
        CommandInfo("bordesTabla", "Bordes", null, "RF-011"),
        CommandInfo("anchoColumna", "Ancho de columna", null, "RF-011"),
        CommandInfo("altoFila", "Alto de fila", null, "RF-011"),
        CommandInfo("distribuirColumnas", "Distribuir columnas", null, "RF-011"),
        CommandInfo("ajustarContenido", "Ajustar al contenido", null, "RF-011"),
        CommandInfo("alineacionTabla", "Alineación de la tabla", null, "RF-011"),
        CommandInfo("sangriaTabla", "Sangría de la tabla", null, "RF-011"),
        CommandInfo("filaEncabezado", "Repetir fila de encabezado", null, "RF-011"),
    )

    private val byId = all.associateBy { it.id }

    fun info(id: String): CommandInfo? = byId[id]

    val ids: Set<String> = byId.keys

    /**
     * Comandos que ya no existen (abrir y guardar en la nube, quitados por Ocram el 2026-12-17: el
     * guardado es solo local). Si aún están en cinta.json o atajos.json se quitan sin avisar.
     */
    val RETIRED: Set<String> = setOf("abrirOneDrive", "guardarOneDrive")
}
