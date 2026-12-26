package com.procesadortexto.shared.config

/** Contenido inicial de los archivos de configuración; se escriben en la carpeta si no existen. */
internal object Defaults {
    /**
     * Estilos iniciales de la especificación (RF-009) y los 9 niveles de las listas (RF-010):
     * número a 0,63 cm y texto a 1,25 cm en el nivel 1, y 1,25 cm más por cada nivel.
     */
    val ESTILOS = """
{
  // Estilos del documento (RF-009). Se usan en los documentos nuevos y cuando se aplica un
  // estilo que el documento no tiene. "word" es el nombre interno del estilo en Word.
  // Tamaño y espacios en puntos; "interlineado" en líneas (1.15 = 1,15); "color": "automatico" o RRGGBB.
  // "alineacion": izquierda, centro, derecha o justificada.
  "estilos": [
    { "nombre": "Normal", "word": "Normal", "fuente": "Calibri", "tamano": 11, "negrita": false, "cursiva": false, "color": "automatico", "alineacion": "izquierda", "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 8 },
    { "nombre": "Título", "word": "Title", "fuente": "Calibri Light", "tamano": 28, "negrita": true, "cursiva": false, "color": "automatico", "alineacion": "izquierda", "interlineado": 1, "espacioAntes": 0, "espacioDespues": 12 },
    { "nombre": "Subtítulo", "word": "Subtitle", "fuente": "Calibri", "tamano": 14, "negrita": false, "cursiva": false, "color": "5A5A5A", "alineacion": "izquierda", "interlineado": 1, "espacioAntes": 0, "espacioDespues": 10 },
    { "nombre": "Título 1", "word": "heading 1", "fuente": "Calibri Light", "tamano": 18, "negrita": true, "cursiva": false, "color": "automatico", "alineacion": "izquierda", "interlineado": 1, "espacioAntes": 12, "espacioDespues": 6 },
    { "nombre": "Título 2", "word": "heading 2", "fuente": "Calibri Light", "tamano": 14, "negrita": true, "cursiva": false, "color": "automatico", "alineacion": "izquierda", "interlineado": 1, "espacioAntes": 10, "espacioDespues": 4 },
    { "nombre": "Título 3", "word": "heading 3", "fuente": "Calibri Light", "tamano": 12, "negrita": true, "cursiva": false, "color": "automatico", "alineacion": "izquierda", "interlineado": 1, "espacioAntes": 8, "espacioDespues": 4 },
    { "nombre": "Cita", "word": "Quote", "fuente": "Calibri", "tamano": 11, "negrita": false, "cursiva": true, "color": "automatico", "alineacion": "izquierda", "interlineado": 1.15, "espacioAntes": 6, "espacioDespues": 6 },
    { "nombre": "Lista con viñetas", "word": "List Bullet", "fuente": "Calibri", "tamano": 11, "negrita": false, "cursiva": false, "color": "automatico", "alineacion": "izquierda", "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },
    { "nombre": "Lista numerada", "word": "List Number", "fuente": "Calibri", "tamano": 11, "negrita": false, "cursiva": false, "color": "automatico", "alineacion": "izquierda", "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 }
  ],

  // Listas numeradas (RF-010): cada una tiene 9 niveles, como Word, y aparece en la galería de
  // estilos con su nombre; la primera es la del botón Lista numerada.
  // "numero": 1 = 1, 2, 3; a = a, b, c; A = A, B, C; i = i, ii, iii; I = I, II, III, con el texto
  // que lo rodea (p. ej. "1." o "a)"). Varias letras ("1.1.") repiten los números de los niveles
  // de encima (numeración en cadena). También vale la forma de Word ("%1.%2."), con "formato": "1".
  // Posiciones en cm desde el margen izquierdo: dónde empieza el número y dónde el texto.
  "listasNumeradas": [
    {
      "nombre": "Lista numerada",
      "niveles": [
        { "numero": "1.", "posicionNumero": 0.63, "posicionTexto": 1.25, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 1
        { "numero": "a.", "posicionNumero": 1.88, "posicionTexto": 2.5, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 2
        { "numero": "i.", "posicionNumero": 3.13, "posicionTexto": 3.75, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 3
        { "numero": "1.", "posicionNumero": 4.38, "posicionTexto": 5, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 4
        { "numero": "a.", "posicionNumero": 5.63, "posicionTexto": 6.25, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 5
        { "numero": "i.", "posicionNumero": 6.88, "posicionTexto": 7.5, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 6
        { "numero": "1.", "posicionNumero": 8.13, "posicionTexto": 8.75, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 7
        { "numero": "a.", "posicionNumero": 9.38, "posicionTexto": 10, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 8
        { "numero": "i.", "posicionNumero": 10.63, "posicionTexto": 11.25, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 }  // nivel 9
      ]
    },
    {
      "nombre": "Esquema numerado",
      "niveles": [
        { "numero": "1.", "posicionNumero": 0.63, "posicionTexto": 1.38, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 1
        { "numero": "1.1.", "posicionNumero": 1.38, "posicionTexto": 2.38, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 2
        { "numero": "1.1.1.", "posicionNumero": 2.13, "posicionTexto": 3.38, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 3
        { "numero": "1.1.1.1.", "posicionNumero": 2.88, "posicionTexto": 4.38, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 4
        { "numero": "1.1.1.1.1.", "posicionNumero": 3.63, "posicionTexto": 5.38, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 5
        { "numero": "1.1.1.1.1.1.", "posicionNumero": 4.38, "posicionTexto": 6.38, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 6
        { "numero": "1.1.1.1.1.1.1.", "posicionNumero": 5.13, "posicionTexto": 7.38, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 7
        { "numero": "1.1.1.1.1.1.1.1.", "posicionNumero": 5.88, "posicionTexto": 8.38, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 8
        { "numero": "1.1.1.1.1.1.1.1.1.", "posicionNumero": 6.63, "posicionTexto": 9.38, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 }  // nivel 9
      ]
    }
  ],

  // Lista con viñetas: mismos datos, con el carácter de la viñeta (•, o, ▪ son las de Word).
  "listaVinetas": [
    { "vineta": "•", "posicionNumero": 0.63, "posicionTexto": 1.25, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 1
    { "vineta": "o", "posicionNumero": 1.88, "posicionTexto": 2.5, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 2
    { "vineta": "▪", "posicionNumero": 3.13, "posicionTexto": 3.75, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 3
    { "vineta": "•", "posicionNumero": 4.38, "posicionTexto": 5, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 4
    { "vineta": "o", "posicionNumero": 5.63, "posicionTexto": 6.25, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 5
    { "vineta": "▪", "posicionNumero": 6.88, "posicionTexto": 7.5, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 6
    { "vineta": "•", "posicionNumero": 8.13, "posicionTexto": 8.75, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 7
    { "vineta": "o", "posicionNumero": 9.38, "posicionTexto": 10, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 },  // nivel 8
    { "vineta": "▪", "posicionNumero": 10.63, "posicionTexto": 11.25, "interlineado": 1.15, "espacioAntes": 0, "espacioDespues": 4 }  // nivel 9
  ]
}
""".trimStart()

    /** Atajos de la especificación (sección "Atajos de teclado") más los habituales de Word. */
    val ATAJOS = """
{
  // Atajos de teclado (RF-023): "comando": ["Ctrl+N", ...]. Modificadores: Ctrl, Mayús, Alt.
  // Teclas: letras, números, F1-F12, Intro, Tab, Espacio, Supr, Retroceso, Inicio, Fin, RePág, AvPág, Esc.
  // Los nombres de los comandos son los mismos que en cinta.json.
  "atajos": {
    "guardar": ["Ctrl+S"],
    "deshacer": ["Ctrl+Z"],
    "rehacer": ["Ctrl+Y"],
    "copiar": ["Ctrl+C"],
    "cortar": ["Ctrl+X"],
    "pegar": ["Ctrl+V"],
    "seleccionarTodo": ["Ctrl+A"],
    "negrita": ["Ctrl+N"],
    "cursiva": ["Ctrl+I"],
    "subrayado": ["Ctrl+U"],
    "buscar": ["Ctrl+F"],
    "reemplazar": ["Ctrl+H"],
    "saltoPagina": ["Ctrl+Intro"],
    "saltoColumna": ["Ctrl+Mayús+Intro"],
    "mostrarTodo": ["Ctrl+Mayús+8"],
    "hipervinculo": ["Ctrl+K"],
    "copiarFormato": ["Ctrl+Mayús+C"],
    "pegarFormato": ["Ctrl+Mayús+V"],
    "cambiarDocumento": ["Ctrl+Tab"],
    "ecuacion": ["Alt+Mayús+0"],
    "panelSimbolos": ["Alt+Mayús+S"]
  }
}
""".trimStart()

    val CINTA = """
{
  // Cinta de pestañas (RF-015): cada botón nombra un comando. Para mover un botón, muévelo aquí.
  // "version": los botones que añadan versiones nuevas de la app se agregan solos si este número es menor.
  "version": 13,
  "barraRapida": ["guardar", "deshacer", "rehacer"],
  // "iconos" (RF-061): icono de cada comando. "#comando" = el de serie de otro comando; "disco.svg" =
  // un archivo de la carpeta iconos/; otro texto = un símbolo o emoji. Un archivo iconos/<comando>.svg,
  // .png o .jpg sustituye al de serie sin ponerlo aquí. También se cambia con clic derecho en el botón.
  "iconos": {},
  "pestanas": [
    {
      "nombre": "Archivo",
      "grupos": [
        { "nombre": "Opciones", "botones": ["opciones"] },
        { "nombre": "Documento", "botones": ["nuevo", "nuevoDesdePlantilla", "abrir", "recientes", "guardar", "guardarComo", "guardarComoPlantilla"] },
        { "nombre": "PDF e impresión", "botones": ["imprimirPdf", "exportarPdf", "imprimir"] },
        { "nombre": "Versiones", "botones": ["historialVersiones"] },
        { "nombre": "Configuración", "botones": ["archivosConfiguracion"] }
      ]
    },
    {
      "nombre": "Inicio",
      "grupos": [
        { "nombre": "Portapapeles", "botones": ["pegar", "pegadoEspecial", "cortar", "copiar", "copiarFormato", "copiarEstilo"] },
        { "nombre": "Fuente", "botones": ["fuente", "tamanoFuente", "aumentarTamano", "reducirTamano", "negrita", "cursiva", "subrayado", "tachado", "subindice", "superindice", "colorFuente", "resaltado", "borrarFormato"] },
        { "nombre": "Párrafo", "botones": ["vinetas", "listaNumerada", "disminuirSangria", "aumentarSangria", "alinearIzquierda", "centrar", "alinearDerecha", "justificar", "interlineado", "mostrarTodo", "parrafo"] },
        { "nombre": "Estilos", "botones": ["estilos", "cuadroEstilos"] },
        { "nombre": "Edición", "botones": ["buscar", "reemplazar", "seleccionarTodo"] }
      ]
    },
    {
      "nombre": "Insertar",
      "grupos": [
        { "nombre": "Páginas", "botones": ["saltoPagina"] },
        { "nombre": "Tablas e ilustraciones", "botones": ["tabla", "imagen"] },
        { "nombre": "Vínculos", "botones": ["hipervinculo"] },
        { "nombre": "Encabezado y pie", "botones": ["encabezado", "piePagina", "numeroPagina"] },
        { "nombre": "Símbolos", "botones": ["ecuacion", "simbolo", "panelSimbolos"] }
      ]
    },
    {
      "nombre": "Disposición",
      "grupos": [
        { "nombre": "Saltos", "botones": ["saltoPagina", "saltoColumna", "saltoSeccionPagina", "saltoSeccionContinuo"] },
        { "nombre": "Columnas", "botones": ["unaColumna", "dosColumnas", "tresColumnas"] },
        { "nombre": "Página", "botones": ["margenes", "orientacion", "tamanoPapel"] }
      ]
    },
    {
      "nombre": "Referencias",
      "grupos": [
        { "nombre": "Índice", "botones": ["indice", "actualizarIndice"] },
        { "nombre": "Notas al pie", "botones": ["notaPie", "notaFinal"] },
        { "nombre": "Títulos", "botones": ["insertarTitulo", "referenciaCruzada", "actualizarCampos", "administrarTitulos", "administrarReferencias"] }
      ]
    },
    {
      "nombre": "Vista",
      "grupos": [
        { "nombre": "Mostrar", "botones": ["panelNavegacion", "mostrarTodo", "regla"] },
        { "nombre": "Zoom", "botones": ["zoom100", "anchoPagina", "paginaCompleta"] },
        { "nombre": "Ventana", "botones": ["documentosAbiertos", "nuevaVentana", "pasarAVentana", "vistaDoble"] },
        { "nombre": "Revisión", "botones": ["revisarOrtografia", "revisarGramatica", "diccionarioPersonal", "idiomaRevision"] },
        { "nombre": "Apariencia", "botones": ["modoOscuro", "modoTactil"] }
      ]
    },
    {
      // Pestaña de contexto (RF-011): solo aparece con el cursor dentro de una tabla, como en Word.
      "nombre": "Tabla",
      "contexto": "tabla",
      "grupos": [
        { "nombre": "Crear", "botones": ["tabla"] },
        { "nombre": "Filas y columnas", "botones": ["insertarFilaArriba", "insertarFilaAbajo", "insertarColumnaIzquierda", "insertarColumnaDerecha", "eliminarFila", "eliminarColumna", "eliminarTabla"] },
        { "nombre": "Celdas", "botones": ["combinarCeldas", "dividirCeldas", "alineacionCelda", "sombreadoCelda"] },
        { "nombre": "Bordes", "botones": ["estiloBorde", "grosorBorde", "colorBorde", "bordesTabla"] },
        { "nombre": "Tamaño", "botones": ["anchoColumna", "altoFila", "distribuirColumnas", "ajustarContenido"] },
        { "nombre": "Tabla", "botones": ["alineacionTabla", "sangriaTabla", "filaEncabezado"] }
      ]
    },
    {
      // Pestaña de contexto (RF-027): solo aparece con una imagen seleccionada, como en Word.
      "nombre": "Formato de imagen",
      "contexto": "imagen",
      "grupos": [
        { "nombre": "Estilos de imagen", "botones": ["bordeImagen", "rellenoForma"] },
        { "nombre": "Organizar", "botones": ["ajusteTexto"] },
        { "nombre": "Tamaño", "botones": ["recortar", "recortarMedidas", "tamanoImagen"] }
      ]
    },
    {
      // Pestaña de contexto (RF-033): solo aparece al escribir en un encabezado o pie, como en Word.
      "nombre": "Encabezado y pie de página",
      "contexto": "encabezado",
      "grupos": [
        { "nombre": "Encabezado y pie", "botones": ["encabezado", "piePagina", "numeroPagina"] },
        { "nombre": "Opciones", "botones": ["primeraPaginaDiferente", "paresImparesDiferentes"] },
        { "nombre": "Cerrar", "botones": ["cerrarEncabezado"] }
      ]
    }
  ]
}
""".trimStart()

    val INTERFAZ = UiConfig().toJson()

    val TEMAS = """
{
  // Temas de la interfaz (RF-064). Lo más cómodo es cambiarlos en Archivo > Opciones > Temas.
  // De serie, claros: PiWord, Arena, Menta, Lavanda, Rosa. Oscuros: PiWord, Negro, Grafito, Bosque, Vino.
  // El modo (claro, oscuro o como el sistema) está en interfaz.json, en "tema".
  "temaClaro": "PiWord",
  "temaOscuro": "PiWord",
  // Los propios. Ejemplo; lo que no se ponga queda como en "original":
  // { "nombre": "Mi tema", "modo": "claro", "original": "Arena", "colores": { "destacado": "#8A4B08" },
  //   "partes": { "menus": { "fondo": "#FFFFFF", "texto": "#1B1F24", "fuente": "Carlito", "negrita": true, "cursiva": false, "subrayado": false, "tachado": false } } }
  "temas": []
}
""".trimStart()

    val TECLADO = """
{
  // Distribuciones de teclado (RF-024, RF-025). Cada tecla, por su posición física:
  // [normal, Mayús, AltGr, Mayús+AltGr]. Las letras que no aparecen escriben su letra.
  // "acentos": teclas muertas; la letra siguiente se combina con ellas.
  // "circunflejoDirecto": true = Mayús+` escribe ^ al momento (false = tecla muerta para â, ê…).
  "distribucionActiva": "es-ES",
  "distribuciones": {
    "es-ES": {
      "nombre": "Español (España)",
      "circunflejoDirecto": true,
      "teclas": {
        "Backquote": ["º", "ª", "\\"],
        "Digit1": ["1", "!", "|"],
        "Digit2": ["2", "\"", "@"],
        "Digit3": ["3", "·", "#"],
        "Digit4": ["4", "${'$'}", "~"],
        "Digit5": ["5", "%", "€"],
        "Digit6": ["6", "&", "¬"],
        "Digit7": ["7", "/"],
        "Digit8": ["8", "("],
        "Digit9": ["9", ")"],
        "Digit0": ["0", "="],
        "Minus": ["'", "?"],
        "Equal": ["¡", "¿"],
        "KeyE": ["e", "E", "€"],
        "BracketLeft": ["`", "^", "["],
        "BracketRight": ["+", "*", "]"],
        "Semicolon": ["ñ", "Ñ"],
        "Quote": ["´", "¨", "{"],
        "Backslash": ["ç", "Ç", "}"],
        "IntlBackslash": ["<", ">"],
        "Comma": [",", ";"],
        "Period": [".", ":"],
        "Slash": ["-", "_"]
      },
      "acentos": {
        "´": { "a": "á", "e": "é", "i": "í", "o": "ó", "u": "ú", "y": "ý", "A": "Á", "E": "É", "I": "Í", "O": "Ó", "U": "Ú", "Y": "Ý" },
        "`": { "a": "à", "e": "è", "i": "ì", "o": "ò", "u": "ù", "A": "À", "E": "È", "I": "Ì", "O": "Ò", "U": "Ù" },
        "^": { "a": "â", "e": "ê", "i": "î", "o": "ô", "u": "û", "A": "Â", "E": "Ê", "I": "Î", "O": "Ô", "U": "Û" },
        "¨": { "a": "ä", "e": "ë", "i": "ï", "o": "ö", "u": "ü", "y": "ÿ", "A": "Ä", "E": "Ë", "I": "Ï", "O": "Ö", "U": "Ü" }
      }
    }
  }
}
""".trimStart()
}
