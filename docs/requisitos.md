# Especificación de requisitos: PiWord, procesador de texto Android compatible con Word

Versión 0.59 · 2026-12-27 · Ocram

> Copia exportada del documento vivo de requisitos. Si hay diferencias, manda el documento vivo; cualquier cambio de requisitos se hace allí y se vuelve a exportar aquí.

## Cómo usar este documento

Este documento es la especificación única y viva de la app; se exporta a Markdown y se entrega tal cual a Claude para programarla.

- Cada requisito tiene un identificador estable (RF-001, RNF-001, DOCX-001) que no se reutiliza aunque se elimine el requisito.
- Prioridad con escala MoSCoW: **Debe** (MVP), **Debería**, **Podría**, **No ahora**.
- Estado de cada requisito: **Propuesto** (deducido por Claude, pendiente de confirmar), **Confirmado** (validado por Ocram), **Descartado**.
- Cada requisito lleva criterios de aceptación comprobables; sin ellos no está listo para programarse.
- Las suposiciones van marcadas con **[SUP-n]** y se listan en su sección.

Estado actual (versión 0.22): todos los requisitos vigentes están **Confirmados** por Ocram. Lo que queda por decidir aparece como "Pendiente de Ocram".

## Visión y alcance

PiWord es una app de Android para crear, abrir, editar y guardar documentos de Word (.docx) sin perder nada del contenido ni del formato del archivo original.

**Nombre e icono:** la app se llama PiWord y su icono es una hoja blanca con la esquina doblada y una π azul sobre fondo azul (#185ABD), a juego con el de PiExplorer.

**Objetivo principal:** que un documento abierto y guardado en la app se vea y se comporte igual al volver a abrirlo en Microsoft Word.

**Principios de diseño (confirmados):**

1. **Lo que se ve es lo que se imprime (WYSIWYG):** la pantalla muestra el documento exactamente como saldrá impreso o exportado a PDF, y visualmente la app se parece a Word.
2. **Word de escritorio es la referencia:** ante cualquier duda de comportamiento (ratón, teclado, herramientas), se imita a Microsoft Word de escritorio.
3. **Resultado compatible con Word:** toda herramienta que también exista en Word guarda en el .docx los mismos elementos nativos que Word, de modo que al abrir el archivo en Word se ve igual y sigue siendo editable.
4. **Configurable sin programar:** atajos, teclado, estilos, cinta y símbolos se definen en archivos de configuración editables a mano.
5. **Extensible:** añadir o modificar herramientas de la cinta debe ser fácil en el futuro.

**Plataformas (confirmado):** la plataforma principal es una **tablet Android** manejada con ratón y teclado emparejados por Bluetooth. La misma base de código debe poder compilarse también para **Windows**, pero Android es siempre la prioridad: si algo de Windows entra en conflicto con Android, gana Android.

**Qué significa "100 % compatible" en este proyecto [SUP-1]:**

1. **Fidelidad de ida y vuelta:** abrir y guardar un .docx sin editarlo no elimina ni altera ningún elemento, aunque la app no sepa mostrarlo.
2. **Fidelidad visual:** lo que la app sabe mostrar se ve como en Word (fuentes, márgenes, saltos de página dentro de una tolerancia medible).
3. **Edición:** el usuario puede editar las funciones listadas en la sección de compatibilidad; el resto se conserva intacto aunque no sea editable.

**Dentro del alcance (MVP) [SUP-2]:** documentos .docx; texto con formato; párrafos y estilos; listas; tablas; imágenes; encabezados y pies; secciones; guardado solo local, en el almacenamiento del dispositivo (la sincronización con la nube la hace el usuario con apps externas).

**Fuera del alcance inicial [SUP-3]:** edición colaborativa en tiempo real; macros VBA (se conservan, no se ejecutan); formatos .doc binario antiguo, .odt y .pdf como formato de edición; iOS, macOS y Linux.

**Usuario objetivo:** personas que trabajan con documentos de Word en una tablet Android con ratón y teclado, y esperan la misma experiencia que en Word de escritorio.

## Requisitos funcionales

Hay 66 requisitos funcionales: 65 confirmados por Ocram y 1 descartado por ahora (RF-028).

| ID | Requisito | Prioridad | Estado | Criterio de aceptación |
| --- | --- | --- | --- | --- |
| RF-001 | Crear un documento nuevo en blanco | Debe | Confirmado | Se crea un .docx válido que Word abre sin avisos de reparación |
| RF-002 | Abrir documentos .docx y .txt desde el almacenamiento de Android y desde cualquier gestor de archivos; la app aparece como opción en "Abrir con". La app no tiene funciones propias de servicios en la nube | Debe | Confirmado | Un .docx tocado en el gestor de archivos se abre en la app; un archivo de 50 páginas abre en menos de 3 s |
| RF-003 | Guardar (Ctrl+S) y Guardar como en .docx, solo en local (almacenamiento del dispositivo); la sincronización con la nube la hace el usuario con apps externas. Guardar escribe encima del archivo de origen. Un archivo abierto desde el explorador de archivos que no deja escribirlo (content://media) pide permiso al sistema o, si no se puede, permiso una vez para su carpeta; en último caso se abre Guardar como | Debe | Confirmado | El archivo guardado abre en Word sin avisos y supera la prueba de ida y vuelta (DOCX-001) |
| RF-004 | Autoguardado y recuperación tras cierre inesperado: cada 30 s se guarda una copia de recuperación en el almacenamiento privado de la app (no en el archivo); al abrir la app tras un cierre sin guardar se ofrece Recuperar o Descartar, y lo recuperado se guarda en el archivo original | Debe | Confirmado | Tras forzar el cierre, se recupera el trabajo con una pérdida máxima de 30 s |
| RF-005 | Editar texto: escribir, borrar, seleccionar, copiar (Ctrl+C), cortar (Ctrl+X) y pegar (Ctrl+V). Copiar muchísimo texto (más de 200.000 caracteres) no lo pasa al portapapeles del sistema, que no lo admite: se pega dentro de la app; si no hay memoria para pegarlo, se avisa en vez de cerrarse. Lo copiado con formato en otra app (Chrome, Gmail, Word, OneNote…) llega como HTML y se pega convertido a elementos de Word: párrafos, títulos (h1-h6 → Título 1-6), listas con viñetas y numeradas (con sus niveles), tablas (con celdas combinadas en horizontal), vínculos, imágenes (incrustadas o descargadas de internet; las que no se pueden descargar se quedan fuera con un aviso), negrita, cursiva, subrayado, tachado, superíndice y subíndice, color, resaltado, fuente, tamaño y alineación. Ctrl+V mantiene el formato de origen; Pegado especial (RF-039) permite Combinar formato (el texto toma el formato del destino y conserva negrita, cursiva, subrayado, vínculos, listas y tablas) o Solo texto. Una imagen o una tabla pegada tiene antes y después el espaciado del estilo del párrafo donde se pega. Un pegado es un solo paso de deshacer | Debe | Confirmado | Pegar desde otra app conserva negrita, cursiva y enlaces; un fragmento de una página web con un título, una lista y una tabla se pega como Título 1, lista y tabla de Word, y se abre igual en Word |
| RF-006 | Deshacer (Ctrl+Z) y rehacer (Ctrl+Y) | Debe | Confirmado | Al menos 100 pasos por sesión |
| RF-007 | Formato de carácter: negrita (Ctrl+N), cursiva (Ctrl+I), subrayado (Ctrl+U), fuente, tamaño, tachado, color, resaltado, superíndice y subíndice | Debe | Confirmado | Cada atributo aplicado se ve igual al abrir el archivo en Word |
| RF-008 | Formato de párrafo: alineación, sangrías, interlineado, espaciado antes y después. El cuadro Párrafo muestra cada cambio al momento en el documento (vista previa en vivo); Aceptar lo deja y Cancelar lo quita. Sus campos numéricos tienen botones para subir y bajar un 5 % de la unidad de referencia (0,05 cm; 0,5 pt; 0,05 líneas) | Debe | Confirmado | Los valores coinciden con Word al 0,1 pt |
| RF-009 | Estilos del documento definidos y editables a mano en estilos.json, con la configuración inicial de Estilos iniciales. El menú Estilos de la cinta muestra los estilos de párrafo y, al final y separados por una línea, los de carácter | Debe | Confirmado | Cambiar un valor en estilos.json cambia todos los párrafos con ese estilo; el estilo se guarda como estilo nativo de Word |
| RF-010 | Listas numeradas de 9 niveles; cada nivel con sangría, interlineado y espacio entre párrafos configurables de forma independiente en estilos.json. Se pueden definir varios estilos de lista numerada, cada uno con su nombre, que aparecen en la galería de estilos; el primero es el del botón Lista numerada. Cada nivel elige su tipo de número (1, a, A, i, I) y el texto que lo rodea (p. ej. "A)" o "(i)"), y puede repetir los números de los niveles superiores para numerar en cadena (1.1, 1.1.1) | Debe | Confirmado | Cambiar la sangría del nivel 2 en el archivo solo afecta al nivel 2; la numeración coincide con Word; con un estilo de niveles 1., 1.1. y 1.1.1. los párrafos se numeran 1., 1.1., 1.1.1. y 2. igual que en Word, y un segundo estilo A), B) se aplica desde la galería a otra lista del mismo documento sin cambiar la primera |
| RF-011 | Crear y editar tablas básicas desde una pestaña propia de la cinta. Con la tabla entera seleccionada, Retroceso la borra; Supr solo vacía sus celdas, como en Word | Debe | Confirmado | Ver pestaña Tabla, selección y movimiento en tablas, y DOCX-005 |
| RF-012 | Insertar imágenes de tres formas: botón de la cinta, arrastrar desde otra app y pegar (Ctrl+V) | Debe | Confirmado | Las tres vías insertan la imagen como imagen nativa del .docx (DOCX-006) |
| RF-013 | Buscar (Ctrl+F) y buscar y reemplazar (Ctrl+H). Ctrl+F y Ctrl+H dejan siempre el cursor en el campo Buscar, listo para escribir, también con la búsqueda ya abierta. Se busca en el panel de navegación (RF-017), en el sitio de los títulos, también si el panel está oculto; al cerrar la búsqueda vuelven los títulos, y el panel sigue a la vista hasta cerrarlo con su ✕, aunque antes estuviera oculto. Cada resultado sale en la lista como una frase entre puntos suspensivos con la coincidencia resaltada; al pulsarlo, el documento va a ella. Al buscar y al cerrar la búsqueda, el panel no cambia de sitio ni de tamaño, tampoco en una ventana estrecha; si la coincidencia queda fuera de la vista, también a lo ancho, el documento se desplaza hasta ella. En Reemplazar, Tab pasa de Buscar a Reemplazar con y Mayús+Tab vuelve. Reemplazar todo no mueve la vista del documento | Debe | Confirmado | Encuentra coincidencias en cuerpo, tablas, encabezados y pies. Pulsar el tercer resultado de la lista selecciona la tercera coincidencia y la deja a la vista |
| RF-014 | Vista de diseño de página WYSIWYG: lo que se ve es lo que se imprime o exporta a PDF | Debe | Confirmado | Una captura de la página en pantalla y el PDF exportado coinciden; saltos de página como en Word (RNF-001) |
| RF-015 | Interfaz con cinta de pestañas como Word, cada pestaña con los botones de sus herramientas | Debe | Confirmado | Ver sección Interfaz de usuario |
| RF-016 | Pestaña Inicio con las herramientas de edición típicas de Word | Debe | Confirmado | Ver sección Interfaz de usuario |
| RF-017 | Panel de navegación con los títulos del documento, como en Word. Tiene las mismas propiedades que las demás barras: siempre visible, sin fijar (sale por su barrita, RF-063) u oculto, con su pin en el panel y en el menú ☰; y en Opciones, su lado de la ventana (de serie, la izquierda), su grosor, y el tamaño y la fuente de su texto | Debe | Confirmado | Al tocar un título el documento salta a él; el panel se actualiza al editar títulos. Al quitar su pin, el panel se esconde y sale al pulsar su barrita |
| RF-018 | Generar un índice al inicio del documento con los títulos, como campo TOC de Word con números de página y botón Actualizar; también se actualiza con el clic derecho sobre el índice | Debe | Confirmado | El índice se ve igual en Word y Word lo puede actualizar |
| RF-019 | Editor de ecuaciones como el de Word, guardado como ecuación nativa (OMML), editable en cualquier momento, incluidas las creadas en Word. Como en Word, la ecuación se escribe directamente en el documento, ya construida y en un recuadro, sin barra aparte. El cursor se ve dentro de la ecuación construida: se mueve con las flechas (también arriba y abajo, entre numerador, denominador e índices) o con un clic en un punto concreto, y un hueco (⬚) se selecciona al llegar a él. Al moverse por el texto con las flechas y llegar a una ecuación, el cursor entra en ella y sigue dentro. Intro o salir con las flechas acepta; Esc cancela. Dentro de una estructura (por ejemplo una raíz, un exponente o un denominador) se sigue escribiendo dentro aunque se escriba un espacio o un operador; solo se sale con Tab o con la flecha derecha. Tab sale siempre de la estructura en la que está el cursor (nunca salta a la siguiente), igual en todas (raíz, fracción, índices, seno, coseno…). Dentro de la ecuación, Ctrl+Z deshace la última acción hecha en ella, no la ecuación entera; después de salir de ella, Ctrl+Z sigue deshaciendo uno a uno los cambios hechos dentro. Al terminar de escribir el nombre de una función (sin, cos, log…) se crea la estructura de función y el cursor entra en su argumento; lo que se escribe después va dentro. Retroceso con el argumento vacío lo quita y deja el nombre como texto, con todas sus letras. Si el argumento lleva algún operador (x+1), se muestra entre paréntesis; espacio, Tab o la flecha derecha salen del argumento, que se conserva por si luego se añade algo dentro. Los espacios que se escriben se ven en la ecuación. Retroceso en una ecuación sin nada la quita, y una ecuación que se queda vacía al salir de ella también desaparece. Si la ecuación es lo último de la línea, un clic a su derecha pone el cursor detrás de ella. El atajo Insertar ecuación es Alt+Mayús+0 | Debe | Confirmado | Una ecuación creada en la app se edita en Word y viceversa |
| RF-020 | Atajos de texto para símbolos de ecuaciones como en Word (p. ej. \alpha o \frac seguido de espacio) | Debe | Confirmado | Los atajos de la autocorrección matemática de Word producen el mismo símbolo o estructura |
| RF-021 | Panel con los símbolos y estructuras de ecuación más típicos, que se abre y se cierra con un botón en Insertar > Símbolos (cerrado por defecto, también al insertar una ecuación); mientras el cursor está dentro de una ecuación, ese botón también aparece en la cinta superior, a la derecha de la última pestaña; al pasar el ratón se muestra el atajo de cada uno | Debe | Confirmado | Cada botón del panel muestra su atajo en un tooltip |
| RF-022 | El atajo de cada símbolo sale de simbolos.json y se ve en el tooltip de su botón del panel de símbolos; no hay menú, cuadro ni documento aparte con los atajos | Debe | Confirmado | Panel, tooltips y autocorrección usan siempre los mismos atajos |
| RF-023 | Atajos de teclado configurables en atajos.json; cualquier herramienta de la cinta se puede asignar a un atajo | Debe | Confirmado | Ver sección Atajos de teclado |
| RF-024 | Idioma de la distribución del teclado físico elegible en un menú; por defecto español de España. En español, Mayús+` escribe ^ al momento (no como tecla muerta) y el ˆ que mande el sistema se escribe ^; se puede desactivar en teclado.json ("circunflejoDirecto") | Debe | Confirmado | Con un teclado español, ñ, tildes y símbolos salen como en Windows |
| RF-025 | Cambiar el símbolo que produce una tecla desde el archivo teclado.json. Archivo > Archivos de configuración abre un panel con la lista de los archivos de configuración (al hacer clic en Abrir se edita en una ventana nueva, que avisa si el JSON tiene errores al guardar y aplica los cambios en todas las ventanas), y los botones Recargar configuración, Restaurar valores por defecto (pide confirmación) y Abrir la carpeta con el explorador de archivos | Debe | Confirmado | Un cambio en el archivo surte efecto al recargar la configuración o reiniciar la app |
| RF-026 | Exportar a PDF e imprimir | Debe | Confirmado | El PDF coincide con la vista en pantalla |
| RF-027 | Recortar imágenes, redimensionarlas, alinearlas y elegir su ajuste al texto (en línea, cuadrado, estrecho, arriba y abajo, detrás y delante del texto), como en Word. El cuadro Tamaño de imagen tiene ▲▼ en ancho y alto, "Bloquear relación de aspecto" y "Restablecer" (tamaño original), con vista previa al momento que Cancelar revierte; Recortar está en el menú del clic derecho sobre la imagen; sobre los tiradores el puntero muestra la flecha de cambiar el tamaño; al copiar y pegar una imagen se conservan su tamaño, recorte y ajuste. Con una imagen o forma seleccionada, Retroceso y Supr la borran entera. Arrastrar una imagen en línea la lleva a otro punto del texto (un cursor de puntos marca dónde caerá). Una imagen flotante se mueve arrastrándola (ratón o dedo) o, seleccionada, con las flechas del teclado (un paso de 0,32 cm; Ctrl+flecha, un píxel); como en Word, su ancla pasa al párrafo donde se suelta y su posición se guarda de forma que Word la vea en el mismo sitio. Estrecho rodea el contorno real de la imagen (sus zonas no transparentes, wp:wrapPolygon); en una imagen sin transparencia es igual que Cuadrado, como en Word. Recortar muestra tiradores de recorte en bordes y esquinas que se arrastran con el ratón o el dedo, con lo recortado sombreado (Esc, Intro o un clic fuera terminan); el cuadro con medidas sigue como "Recortar con medidas". Borde de imagen: estilo (continuo, puntos, guiones, doble…), grosor y color, con vista previa al momento. En el clic derecho sobre la imagen: Ajustar texto (submenú), Borde de imagen y Recortar (con medidas y Tamaño de imagen, solo en la cinta) | Debe | Confirmado | Una imagen recortada y con ajuste cuadrado en la app se ve igual en Word y Word puede deshacer el recorte; una imagen movida (también a otro párrafo), con borde y con ajuste Estrecho se ve en Word en el mismo sitio (±1 mm) y con el mismo aspecto |
| RF-028 | Control de cambios editable (activar seguimiento, aceptar y rechazar) | No ahora | Descartado por ahora | Las revisiones que ya traiga un archivo de Word se conservan intactas (DOCX-010) |
| RF-029 | Insertar salto de página (Ctrl+Enter, como Word) | Debe | Confirmado | El salto se guarda como salto de página nativo y en Word cae en el mismo sitio |
| RF-030 | Poner partes del texto en 2 columnas (y volver a 1), mediante saltos de sección continuos y salto de columna, como en Word. Un salto de sección se borra con Suprimir o Retroceso, y al volver a una columna se quitan los saltos que sobran | Debe | Confirmado | Un fragmento a 2 columnas en mitad de una página se ve igual en Word |
| RF-031 | Mostrar u ocultar marcas de formato para depurar el documento: saltos de página, de sección y de columna, marcas de párrafo, tabulaciones y espacios, como "Mostrar todo" de Word | Debe | Confirmado | Cada tipo de salto se muestra con su etiqueta (p. ej. "Salto de sección (continuo)"), que llega hasta el borde de su columna y no de la página; las marcas no se imprimen ni salen en el PDF |
| RF-032 | Historial de versiones: cada guardado crea una copia en el almacenamiento privado de la app; un panel lista las versiones con fecha y hora, permite previsualizarlas y restaurarlas (restaurar crea una versión nueva). Si el archivo no se puede guardar en su sitio (p. ej. solo lectura), la versión se guarda igualmente como copia local en el historial; cuando el archivo se guarda de verdad, esas copias locales se borran. Se conservan las 10 últimas por documento (configurable en Opciones > Archivos). El historial ocupa como mucho 500 MB (al pasar, se borran las versiones más antiguas) y se borra el de los documentos que no se abren en 90 días; Opciones > Archivos muestra el espacio usado y un botón Vaciar historial con confirmación | Debe | Confirmado | Tras guardar 3 veces, se restaura la primera versión y el archivo es idéntico byte a byte al guardado entonces |
| RF-033 | Encabezados y pies de página con número de página; primera página distinta y pares/impares. Como en Word: doble clic en la zona del encabezado o del pie para escribir en él (el cuerpo se ve atenuado y aparece la pestaña Encabezado y pie de página, con Primera página diferente, Pares e impares diferentes y Cerrar); Esc o doble clic en el cuerpo vuelve al texto. El número de página aparece en todas las páginas y solo hay uno: elegir otra posición lo mueve y volver a pulsar la marcada (o Quitar números de página) lo quita | Debe | Confirmado | Ver DOCX-007 |
| RF-034 | Revisor ortográfico y gramatical en español, sin conexión, como en Word: subraya en rojo (ondulado) las faltas de ortografía y en azul (doble línea) los posibles fallos de gramática, puntuación y espaciado redundante (espacios dobles, espacio antes de coma o punto, signos repetidos, palabra repetida, falta de ¿ o ¡, mayúscula tras punto). Clic derecho muestra sugerencias, Omitir y Agregar al diccionario; las palabras del diccionario personal también se sugieren, marcadas como tales. Pestaña Vista, grupo Revisión: activar o desactivar la ortografía (rojo) y la gramática (azul), Diccionario personal (ver, añadir y quitar palabras) e Idioma de revisión (español incluido; otros idiomas se descargan de los diccionarios de LibreOffice o se añaden desde un archivo .oxt o .zip; la gramática solo en español). Clic en el idioma de la barra inferior abre el mismo cuadro | Debe | Confirmado | "Hola  mundo ,esto es es una prueva" marca en azul el espacio doble, el espacio antes de la coma y la palabra repetida, y en rojo "prueva"; los subrayados no se imprimen ni se guardan en el .docx |
| RF-035 | Contador de palabras y de páginas en la barra inferior (página actual / total; palabras de la selección si la hay). El orden de todo lo que hay en la barra inferior se elige en Opciones (RF-059) | Debe | Confirmado | El recuento coincide con Word en el corpus de prueba ±1 % |
| RF-036 | Zoom del documento con Ctrl+rueda del ratón, control deslizante en la barra inferior y ajustes "ancho de página" y "página completa". Al cambiar el zoom, el documento queda centrado en horizontal y en la misma zona vertical. El documento se desplaza en horizontal arrastrando el dedo hacia los lados, con Mayús+rueda o la rueda horizontal del ratón, y con la barra de desplazamiento horizontal | Debe | Confirmado | Zoom de 10 % a 500 %; el zoom no altera la paginación |
| RF-037 | Hipervínculos: insertar y editar (Ctrl+K), abrir con Ctrl+clic como Word | Debe | Confirmado | Ver DOCX-008 |
| RF-038 | Notas al pie y notas al final: insertar, editar y renumerar automáticamente. Las notas al final van detrás del último párrafo del documento, con la raya de separación, numeradas i, ii, iii como en Word, y se escriben en su sitio como las notas al pie | Debe | Confirmado | Ver DOCX-011 |
| RF-039 | Copiar formato (brocha; Ctrl+Mayús+C y Ctrl+Mayús+V como Word) y pegado especial (mantener formato, combinar formato, solo texto) | Debe | Confirmado | Pegar como solo texto aplica el estilo del párrafo destino |
| RF-040 | Documentos recientes en la pantalla de inicio y en Archivo > Recientes, con fecha y ubicación (los 20 últimos). Junto a cada documento, una x lo quita de la lista sin pedir confirmación; un icono de papelera, con su tooltip, borra toda la lista tras confirmarlo. Los archivos no se borran | Debe | Confirmado | Tocar un documento reciente lo abre, si el permiso sigue vigente |
| RF-041 | Plantillas: crear un documento a partir de una plantilla (.dotx y .docx) y guardar un documento como plantilla | Debe | Confirmado | Un .dotx de Word abre como documento nuevo con sus estilos |
| RF-042 | Insertar símbolo: cuadro con caracteres especiales y símbolos usados recientemente | Debe | Confirmado | El símbolo insertado se ve igual en Word |
| RF-043 | Pies de figura y tabla numerados automáticamente y referencias cruzadas a títulos, figuras y tablas. Ctrl+clic en una referencia cruzada lleva a su destino. Actualizar campos (en Referencias > Títulos y en el clic derecho de un título o una referencia) renumera los títulos y actualiza las referencias tras borrar una figura o cambiar un título. En el cuadro Título se puede crear un rótulo nuevo y cambiar el nombre de un rótulo (Ilustración, Figura…), lo que cambia todos sus títulos y referencias. Al poner el título a una imagen seguida (o precedida) de otra en el mismo párrafo, se parte el párrafo para que el título quede justo debajo (o encima) de ella. Con el clic derecho en un título o en una referencia cruzada se modifican (rótulo y texto del título; destino y contenido de la referencia). En Referencias > Títulos, Administrar títulos lista todos los títulos con buscador (Ir, Modificar, Eliminar; los títulos vacíos se marcan) y los rótulos disponibles, y Administrar referencias lista las referencias cruzadas y su destino (las que lo han perdido, en rojo). Si al actualizar campos queda algún error (referencia sin destino, título vacío), un aviso los lista con un vínculo a cada sitio del documento; la referencia sin destino muestra «¡Error! No se encuentra el origen de la referencia.» en rojo y negrita hasta que se arregle o se elimine. Borrar todo el texto de un título borra su campo. En los cuadros Insertar título y Modificar título, el rótulo y el número se ven al abrirlos y cambian al momento al elegir otro rótulo. El título de una imagen flotante (o de una forma) va en un cuadro de texto agrupado con ella (como el grupo de Word), de modo que se mueve y cambia de tamaño con la imagen; su texto se selecciona y se edita como cualquier otro (con el ratón o el dedo), se modifica con el clic derecho, y al eliminarlo la imagen queda sola. "Insertar título" sale en el clic derecho solo con una imagen seleccionada o el cursor en una tabla. Entre el rótulo y el número y el texto que escribe el usuario en el cuadro Título siempre queda un espacio (salvo si el texto empieza por un signo como «:» o «.»). Modificar título permite además elegir el estilo del título y su alineación (izquierda, centrada o derecha) respecto a la imagen o la tabla; el estilo y la alineación se aplican a todos los títulos del mismo rótulo | Debe | Confirmado | Los pies y referencias son campos nativos de Word y se actualizan igual en Word |
| RF-044 | Varios documentos abiertos a la vez, en pestañas de documento; Ctrl+Tab cambia entre ellos. La barra de pestañas aparece con dos o más documentos; cada pestaña marca con • los cambios sin guardar y tiene ✕ para cerrarla. Un documento nuevo sin tocar se sustituye al abrir otro, como en Word, y al salir se ofrece guardar todos los modificados. Vista doble: con el clic derecho (o la pulsación larga) en una pestaña, Añadir a vista doble, o con Vista > Ventana > Vista doble, se ven dos documentos a la vez en la misma ventana, uno a cada lado (uno encima del otro si es estrecha), con un separador que se arrastra; el que se pulsa pasa a ser el activo, y son suyas la cinta y la barra inferior. Cada vista tiene su propia barra de pestañas, con una o varias; lo que se abre va a la vista activa, y una pestaña pasa de una vista a la otra con el clic derecho > Pasar a la otra vista, o arrastrándola hasta allí. Al quedarse una vista sin pestañas se acaba la vista doble | Debe | Confirmado | Copiar y pegar entre dos documentos abiertos conserva el formato |
| RF-045 | Modo oscuro de la interfaz; el documento se sigue viendo en blanco (WYSIWYG) | Debe | Confirmado | La página mantiene sus colores reales en modo oscuro |
| RF-046 | Cambiar la fuente y el tamaño de los botones y textos de la cinta y de la interfaz desde el archivo interfaz.json y desde un menú de Opciones. Los iconos de la app siguen el diseño plano (flat design): sin sombras ni detalles de más, pero con colores en el relleno (abrir, guardar, buscar, papelera, pegar, insertar imagen, modo táctil, y todos los nuevos) | Debe | Confirmado | Cambiar el tamaño de botón en el archivo o en Opciones se aplica a toda la cinta sin descolocar los grupos |
| RF-047 | Fuentes externas: el usuario copia archivos .ttf u .otf (p. ej. Arial, Calibri, Cambria Math) en la carpeta fuentes/ de la app y aparecen en la lista de fuentes. Si la fuente original está instalada se usa esa; si no, su equivalente libre. La app no incluye ni distribuye fuentes con licencia | Debe | Confirmado | Tras copiar Calibri en fuentes/ y reiniciar, un documento en Calibri se muestra con Calibri y sus saltos de página no cambian respecto a Carlito |
| RF-048 | Modo táctil: un interruptor (barra rápida y pestaña Vista, con atajo configurable) cambia entre el modo ratón y teclado, que es el predeterminado, y el modo táctil. En modo táctil se selecciona texto como en cualquier app de Android: una pulsación larga (más corta que la del sistema, 0,3 s) sobre una palabra la selecciona; sin levantar el dedo, arrastrar amplía la selección; al soltar quedan dos tiradores en los extremos que se arrastran para ajustarla, y un toque fuera de ella la quita y coloca el cursor. Tocar con dos dedos a la vez (sin moverlos) equivale al clic derecho y abre el menú contextual; si los dedos se separan o se juntan es el pellizco de zoom (RF-052), y si se mueven juntos, desplazamiento. En modo táctil también se escribe con el teclado en pantalla de Android y los botones de la cinta se agrandan para el dedo. El modo ratón y teclado tiene prioridad: toda función se diseña primero para él y el modo táctil no puede quitar ni cambiar su comportamiento. En Android el modo se elige solo: al arrancar y al conectar un ratón o un teclado se pone el de ratón y teclado, y sin ninguno de los dos, el táctil; el interruptor vale hasta el siguiente cambio, y en Opciones > Controles > Táctil se puede desactivar. El modo elegido se guarda en interfaz.json | Debe | Confirmado | Con el modo táctil activo y sin teclado físico se puede abrir un documento, seleccionar una palabra con pulsación larga, ampliar la selección arrastrando sin levantar el dedo hasta otra línea, ajustar su inicio y su final con los tiradores, escribir con el teclado en pantalla y guardar; al desactivarlo, la cinta vuelve a su tamaño y todo funciona igual que antes con ratón y teclado |
| RF-049 | Dos formas de crear un PDF: (1) Imprimir a PDF, que pide elegir la carpeta y el nombre del PDF; (2) Exportar, que crea sin preguntar el PDF con el mismo nombre que el .docx y en la misma carpeta. Si ya existe un PDF con ese nombre, pregunta si reemplazarlo. La primera vez que se exporta en una carpeta, Android puede pedir permiso para escribir en ella; la app lo recuerda. Si la ubicación del .docx no admite crear archivos (algunos proveedores en la nube), la app lo avisa y ofrece elegir carpeta. En el aviso de PDF guardado, el nombre del archivo es un vínculo que lo abre con la app predeterminada y, a su lado, un icono de carpeta abre directamente en el explorador de archivos la carpeta donde se ha guardado, sin preguntar con qué app | Debe | Confirmado | Exportar informe.docx crea informe.pdf en la misma carpeta; Imprimir a PDF guarda el PDF en la carpeta elegida; en ambos casos el PDF coincide con la vista en pantalla (RF-026) |
| RF-050 | Orientación horizontal preferida: la app se puede usar con la tablet en horizontal y en vertical, pero el modo horizontal es el predeterminado y el preferido. Toda decisión de diseño (cinta, paneles laterales, barra inferior, cuadros de diálogo, zoom inicial) se toma primero para horizontal; la disposición vertical se adapta a partir de ella y no puede quitar funciones ni cambiar el comportamiento del modo horizontal. Si hay conflicto entre ambas, gana la horizontal | Debe | Confirmado | En horizontal, la pestaña Inicio de la cinta muestra todos sus grupos sin plegarlos y la página cabe entera a lo ancho con el zoom "ancho de página"; al girar a vertical todas las funciones siguen accesibles (los grupos pueden plegarse); al volver a horizontal la disposición es la misma que antes de girar, y girar nunca cambia la paginación (RF-026) |
| RF-051 | Varias instancias de la app: se pueden tener abiertas a la vez varias ventanas (instancias) de la app, tanto en Android (pantalla dividida, ventanas flotantes o de escritorio) como en Windows. Cada instancia tiene sus propios documentos y pestañas (RF-044) y se edita, guarda y cierra de forma independiente. Una instancia nueva se abre con el comando Nueva ventana (pestaña Vista, grupo Ventana) o, en Windows, al volver a lanzar la app. Cada documento solo puede estar abierto en una instancia: si se intenta abrir un documento que ya está abierto (desde Abrir, Recientes, el gestor de archivos u otra app), no se abre una segunda copia, sino que se trae al frente la instancia que lo tiene, con ese documento activo. Los cambios hechos en Opciones desde una instancia se aplican al momento en todas las instancias abiertas. Un documento abierto desde otra app (Abrir con) que no esté ya abierto se abre en una ventana nueva de la app, salvo que la app no tenga ninguna abierta; en ambos casos se abre a pantalla completa (maximizado), sin dividir la pantalla con otra app. Una pestaña pasa a una ventana nueva, con sus cambios sin guardar y su Deshacer, con el clic derecho > Abrir en ventana nueva, o arrastrándola fuera de la barra de pestañas con el botón izquierdo o con el dedo tras mantenerla pulsada. Un documento se pasa a otra ventana ya abierta, como pestaña, con Vista > Ventana > Pasar a otra ventana o con el clic derecho en su pestaña; si era el único de su ventana, esta se cierra | Debe | Confirmado | Con informe.docx abierto en la instancia A, abrir una instancia B y abrir desde ella informe.docx trae al frente la instancia A con informe.docx activo, y en ningún momento hay dos copias abiertas; abrir otro.docx en B funciona, A y B se ven a la vez en pantalla dividida (Android) o en dos ventanas (Windows), y editar y guardar en una no cambia nada en la otra; cambiar el tamaño de los botones en Opciones desde A cambia al momento la cinta de B |
| RF-052 | Zoom con pellizco en modo táctil: con el modo táctil activo (RF-048), separar dos dedos sobre el documento amplía la vista y juntarlos la reduce, como en cualquier app de Android. El zoom sigue a los dedos de forma continua, se centra en el punto entre ellos y tiene los mismos límites que el zoom de RF-036 (10 % a 500 %); el control de zoom de la barra inferior muestra en todo momento el valor nuevo. El pellizco solo cambia la vista: no mueve el cursor, no selecciona texto y no altera la paginación. Fuera del modo táctil el zoom sigue siendo el de RF-036 | Debe | Confirmado | En modo táctil, con un documento de varias páginas al 100 %, separar los dedos amplía hasta 500 % como máximo y juntarlos reduce hasta 10 % como mínimo; el porcentaje de la barra inferior coincide siempre con lo que se ve; el texto que estaba entre los dedos sigue bajo ellos; el número de páginas y los saltos de línea son los mismos antes y después; el cursor y la selección no cambian |
| RF-053 | Desplazar la cinta con el ratón: cuando la cinta no cabe entera y se desplaza en horizontal, además de arrastrarla con el dedo se puede mover con el ratón. Girar la rueda con el puntero sobre la cinta la desplaza a izquierda o derecha, y mantener pulsado el botón central (la rueda) y arrastrar la mueve como con el dedo. Funciona igual con el modo táctil activado o no. La barra de arriba (barra rápida, pestañas y nombre del documento) y la cinta de herramientas se desplazan cada una por su cuenta, y solo si no caben en la ventana; lo mismo la barra inferior. El botón de pantalla completa no se desplaza | Debe | Confirmado | Con la cinta más ancha que la ventana (por ejemplo en vertical o con botones grandes), girar la rueda sobre la cinta la desplaza sin mover el documento; pulsar el botón central y arrastrar la mueve siguiendo al ratón; al soltar no se ejecuta ningún botón; arrastrar con el dedo sigue funcionando |
| RF-054 | Regla horizontal como en Word: una regla sobre el documento, que se muestra u oculta en Vista > Mostrar > Regla, indica en cm los márgenes de la página (zonas grises) y las sangrías del párrafo donde está el cursor. Tiene los cuatro marcadores de Word: sangría de primera línea, sangría francesa, sangría izquierda (mueve las dos anteriores a la vez) y sangría derecha. Arrastrarlos cambia al momento la sangría de los párrafos seleccionados y se escribe en el .docx con w:ind, igual que Word; deshacer lo revierte en un paso. La regla sigue el zoom (RF-036). Mientras se arrastra un marcador se ve una línea vertical de puntos sobre el documento y una etiqueta con la medida y su unidad (p. ej. «Sangría izquierda: 2,25 cm») | Debe | Confirmado | Con la regla visible, arrastrar la sangría izquierda 2 cm en un párrafo lo mueve 2 cm y deja w:ind w:left="1134" en el .docx, el mismo XML que deja Word con ese cambio; la sangría de primera línea solo mueve la primera línea (w:firstLine) y la francesa produce w:hanging; Ctrl+Z lo deshace en un paso; ocultar y mostrar la regla no cambia el documento |
| RF-055 | Copiar estilo: herramienta del grupo Portapapeles que funciona como Copiar formato (brocha), pero copia y pega el estilo con nombre (de párrafo y de carácter) en lugar del formato directo. Se pulsa con el cursor en el texto de origen y luego se selecciona (o se pulsa) el destino; Esc la cancela. El formato directo del destino se conserva, como al aplicar un estilo en Word | Debe | Confirmado | Copiar el estilo de un Título 1 y pegarlo en un párrafo normal lo convierte en Título 1 (w:pStyle) sin perder su negrita directa; el párrafo aparece en el panel de navegación |
| RF-056 | Todo cuadro o panel emergente (Símbolo, Párrafo, Insertar tabla, cuadros de números, Opciones, guardar cambios, salir…) se mueve arrastrando su barra superior, para ver otras partes del documento. Su contenido desplazable (como la lista de símbolos) se desplaza con el dedo, con la rueda del ratón y arrastrando con el botón central. Intro equivale a Aceptar (o al botón principal del cuadro). Cada panel lleva en su barra un pin: sin pin, pulsar fuera lo cierra; con el pin puesto sigue abierto al pulsar fuera, y se puede trabajar en el documento, hasta cerrarlo o quitar el pin y pulsar fuera. Arrastrando cualquiera de sus esquinas cambia de tamaño | Debe | Confirmado | Con el cuadro Símbolo abierto, arrastrar su título lo mueve y la rueda desplaza la lista de símbolos |
| RF-057 | Botón Atrás del sistema y Esc: si hay algo a medias (Copiar formato, Copiar estilo, menú contextual, barra Buscar), Atrás o Esc solo lo cancela, sin salir de la app. Si Atrás o Esc fueran a cerrar la app, antes se pide confirmación; si el documento tiene cambios sin guardar, el cuadro lo dice y ofrece Guardar y salir, Salir sin guardar y Cancelar | Debe | Confirmado | Con la brocha activa, Esc o Atrás la cancelan y la app sigue abierta; sin nada a medias, Atrás muestra "¿Salir de la app?" y Cancelar deja la app como estaba |
| RF-058 | Los avisos (guardado, etc.) desaparecen solos a los 5 segundos; el tiempo se cambia en Opciones (0 = no desaparecen). Junto al aviso, un pequeño disco que se va vaciando muestra el tiempo que falta. Los errores se quedan hasta cerrarlos. Los avisos y errores del documento y de la configuración también se pueden cerrar con ✕ | Debe | Confirmado | Tras guardar, el aviso se va solo a los 5 s; con 10 s en Opciones, a los 10 s |
| RF-059 | Cuadro Opciones organizado en grupos y, dentro de cada uno, pestañas: Interfaz (Barra superior, Barra de herramientas, Barra inferior, Barra de pestañas, Panel de navegación y Desplazamiento), Apariencia (General y Temas, RF-064), Controles (RF-065), Revisión, Avisos y Archivos; cada cambio se aplica al momento siempre que sea posible, Cancelar lo revierte, y hay un botón para restaurar las opciones predeterminadas, que pide confirmación. Dentro de cada pestaña, las opciones van por grupos con su título, separados por una línea; cada barra tiene su pestaña, con todo lo suyo, incluida su personalización, y la fuente de la interfaz se elige en un desplegable. La barra superior y la de herramientas se ajustan por separado: tamaño de toda la barra, de los botones, de los iconos y del texto, y su fuente. En Barra inferior, dos controles para su tamaño y el de su texto y, en Personalización, el orden de todos sus elementos (arrastrándolos o con flechas), con un hueco que separa lo que va al principio de lo que va al final; el botón ☰ va siempre el primero. En Desplazamiento, casillas para ver u ocultar las barras de desplazamiento vertical y horizontal (se arrastran con el ratón o el dedo). También se elige el lado de la ventana (arriba, abajo, izquierda o derecha) de la barra superior, la de herramientas, las pestañas de documentos y la barra inferior, cada una por separado; a los lados se ponen en vertical. También se elige cómo se reparten las herramientas: un número fijo de filas (con la barra arriba o abajo) y de columnas (a un lado), con las herramientas de cada grupo repartidas por igual hasta ocupar todo su sitio, o un máximo de herramientas por línea dentro de cada grupo | Debe | Confirmado | Mover el tamaño de los botones cambia la cinta al momento; Cancelar la deja como estaba. Con dos filas, cada grupo reparte sus herramientas en dos; con la barra de herramientas a la izquierda, sus grupos van uno debajo de otro |
| RF-060 | La app arranca por defecto en pantalla completa: las barras del sistema (estado y navegación) están ocultas y reaparecen al deslizar desde el borde. Un botón fijo a la derecha del todo de la cinta (y el interruptor de Opciones) cambia entre pantalla completa y normal: si la app está en una ventana, la pone a pantalla completa y al pulsarlo de nuevo vuelve al tamaño anterior; en modo normal nada queda debajo de las barras del sistema | Debe | Confirmado | En la tablet la cinta no queda bajo la hora ni las notificaciones; con pantalla completa no se ven las barras y aparecen al deslizar desde arriba |
| RF-061 | Cada botón de la cinta tiene un icono; en Opciones se elige cómo se muestran, por separado, las pestañas (Archivo, Inicio…), la barra rápida y las herramientas: solo texto, icono y texto (el texto, a elegir: debajo, a la derecha o a la izquierda del icono), o solo icono. Cuando no se ve el nombre del botón, aparece como información emergente al pasar el ratón. Con solo icono tampoco se ven la fuente y el tamaño, que salen en la información emergente. Los nombres de los grupos se muestran o no, con su propia fuente y tamaño, sea cual sea el modo. El icono de cada pestaña se cambia con el clic derecho o la pulsación larga sobre ella. Los iconos de serie son de un solo diseño (Fluent UI, licencia MIT), uno por herramienta, y toman el color del tema. Los menús del clic derecho, el de las pestañas de documento y el menú ☰ llevan a la izquierda de cada opción el icono de su herramienta. Los iconos se personalizan bajo demanda: clic derecho o pulsación larga sobre cualquier herramienta (cinta o barra rápida) abre un menú, encabezado con su nombre, para cambiar su icono (un icono de serie, un símbolo o emoji, o una imagen SVG, PNG o JPG del dispositivo, que se copia a la carpeta iconos/ de la configuración con el nombre del comando) o restaurar el de serie, y para ver, cambiar (botón Grabar, que cambia de color mientras graba y muestra cada tecla pulsada, con los modificadores delante y separadas por "+", hasta soltarlas todas; o escribiéndolo a mano, p. ej. Ctrl+Alt+K; si ya lo usa otra herramienta, pregunta Cancelar, Eliminar, que se lo quita a la otra, o Sustituir, que le da a la otra el atajo que tenía esta), quitar o restaurar su atajo de teclado en atajos.json. Los iconos elegidos se guardan en la sección "iconos" de cinta.json; un archivo iconos/<comando>.svg, .png o .jpg sustituye al icono de serie sin tocar cinta.json. Un SVG de un solo color toma el color del tema (modo oscuro); uno con varios colores se respeta. Los cambios se aplican al momento en todas las ventanas. Personalizar la cinta: el mismo menú permite mover la herramienta a la izquierda o a la derecha (al llegar al extremo de un grupo pasa al de al lado), quitarla de la cinta, y añadirla a la barra rápida o quitarla de ella; y en Opciones > Interfaz, bajo el título Personalización, hay a la izquierda todas las herramientas, con un buscador, y a la derecha la barra rápida (en Barra superior) o las pestañas y los grupos (en Barra de herramientas): se arrastran herramientas, grupos y pestañas, y se crean, renombran, ordenan y borran pestañas y grupos. Un botón en cada una restaura la barra rápida o la cinta original, con confirmación; los iconos y atajos elegidos se conservan. Se guarda en cinta.json. Las pestañas de contexto (tabla, imagen y encabezado) y la última de las demás no se pueden borrar | Debe | Confirmado | Con "solo icono" la cinta muestra iconos y, al pasar el ratón por uno, sale su nombre; cambiar el modo en Opciones cambia la cinta al momento. Cambiar el icono de Guardar por un emoji desde su menú se ve al momento en la cinta y la barra rápida y sigue tras reiniciar; Restaurar icono lo devuelve; asignar Ctrl+Mayús+G a una herramienta desde el mismo menú funciona al momento. Quitar una herramienta de la cinta sigue tras reiniciar; una pestaña nueva con herramientas arrastradas aparece al momento; Restaurar la cinta original la deja como de fábrica |
| RF-062 | Cuadro Estilos para crear, modificar y eliminar estilos de párrafo y de carácter desde la app, como en Word: nombre, tipo, basado en, estilo del párrafo siguiente, fuente, párrafo y bordes. Incluye "Actualizar estilo para que coincida con la selección" y la opción de guardar el cambio también en estilos.json, para documentos nuevos (como "Documentos nuevos basados en esta plantilla" de Word). Si al crear o renombrar un estilo ya existe otro con ese nombre, la app pregunta si sobrescribirlo o cancelar; si es de otro tipo, sobrescribir borra el anterior y crea el nuevo. "Duplicar" crea un estilo igual con un número añadido al nombre | Debe | Confirmado | Modificar Título 1 cambia todos sus párrafos y Word muestra el estilo cambiado; con la opción marcada, un documento nuevo ya trae el estilo cambiado |
| RF-063 | Menú ☰ y modo visualización: a la izquierda de la barra inferior, un botón de tres rayas horizontales fijo (no se desplaza con la barra) y separado del resto por una línea vertical. Su menú tiene: Ver barra superior, Ver barra de herramientas, Ver barra inferior y Ver panel de navegación, con un tic a la izquierda si no están ocultas y, a la derecha, un pin y un botón de girar. Pin puesto, la barra queda fija, y a la vista si estaba oculta; quitado, se esconde y sale al llevar el ratón a su lado de la pantalla o al pulsarlo. Cada toque en el botón de girar pasa la barra al lado siguiente en el sentido de las agujas del reloj (arriba, derecha, abajo, izquierda). Lo mismo se elige en la pestaña de cada barra en Opciones; tras una línea, Modo visualización; tras otra, Opciones, para que siempre se pueda llegar a ellas; y tras otra línea, los títulos del documento, que llevan a su sitio al pulsarlos. Una barra sin fijar sale por encima del documento al llevar el ratón al borde de la pantalla en el que está colocada, o al pulsar ese borde, y se va al apartarlo; una barrita en ese borde, horizontal o vertical según el lado, dice dónde pulsar, como en PiExplorer; si en ese lado hay una barra fija más hacia el borde, la barrita va detrás de ella, justo donde va a salir la barra; una barra oculta no sale ni tiene barrita. El botón ☰ está siempre a la vista: si la barra inferior no se ve, queda suelto en la esquina. El modo visualización muestra el documento como página HTML adaptada al ancho de la pantalla, sin poder editarlo: los vínculos internos llevan a su punto del documento y los externos se abren en el navegador; pulsarlo de nuevo (o Esc o Atrás) vuelve a la edición. Al entrar se ocultan la barra superior, la de herramientas y la inferior, y queda a la vista solo el botón ☰: las barras salen con el ratón en su borde, o al tocar ese borde con el dedo, y al volver a la edición quedan como estaban. En la barra superior, el nombre del archivo va tras una línea vertical y en un tono algo distinto, porque no se pulsa | Debe | Confirmado | Ocultar cada barra la quita y su tic desaparece, también al volver a abrir la app; quitar su pin la esconde, y el ratón en el borde la saca; en el modo visualización una entrada del índice lleva a su título y una dirección web abre el navegador; entrar y salir no cambia el .docx |
| RF-064 | Temas de la interfaz, en Opciones > Apariencia > Temas: claro, oscuro o como el sistema, y qué tema se usa en cada caso. Los de serie son los mismos que en PiExplorer, para que las dos apps vayan a juego: claros PiWord (allí, PiExplorer), Arena, Menta, Lavanda y Rosa; oscuros PiWord, Negro, Grafito, Bosque y Vino. No se modifican: a partir de cualquiera se crea un tema propio, que se puede modificar, cambiar de nombre, duplicar, eliminar y restaurar al original del que salió. Un tema tiene once colores generales (destacado, fondos de las pestañas, de las barras, de la pantalla de inicio y de los recuadros, texto, texto secundario, selección, al pasar por encima, al arrastrar encima y líneas), de los que salen los de todas las partes. Además, cada parte de la app (barra superior, pestaña elegida, nombre del documento, herramientas, nombres de los grupos, pestañas de documentos, barra inferior, Buscar, paneles, cuadros, menús, información emergente, pantalla de inicio, avisos, errores y advertencias) puede tener sus propios colores, su fuente y sus efectos: negrita, cursiva, subrayado y tachado; también se cambian los colores de lo que rodea a la página, la regla, el texto seleccionado, lo encontrado al buscar y los subrayados del revisor. La página no cambia (RF-045). El tamaño del texto de cada barra sigue en su pestaña de Opciones (RF-059). Cada color se elige con deslizadores, por su código o entre los del tema, y se ve al momento. Si un texto se lee mal sobre su fondo, el editor lo avisa. Se guarda en temas.json y se aplica en todas las ventanas | Debe | Confirmado | Elegir Arena cambia los colores de toda la app al momento y Cancelar los deja como estaban; un tema propio con las herramientas en negrita y otro color sigue tras reiniciar; Restaurar el original lo deja como el tema del que salió |
| RF-065 | Controles, en Opciones > Controles, con una pestaña para cada forma de usar la app, como en PiExplorer. Táctil: el modo táctil (RF-048), qué hace mantener pulsado, el doble toque, el triple toque (de serie, seleccionar la línea) y tocar con dos dedos, y el zoom con pellizco (RF-052). Ratón: qué hacen el botón derecho y el central, y si Ctrl + rueda cambia el zoom. Teclado: la distribución (RF-024) y la lista de todas las herramientas con su atajo, con buscador, para cambiarlo, quitarlo o restaurarlo (RF-023). Lápiz: si la punta se comporta como el ratón o como el dedo, qué hace su botón y si hace de cursor al acercarse. Cada gesto puede no hacer nada, abrir el menú contextual, seleccionar la palabra, seleccionar la línea o pegar. En Comportamiento, los tiempos de mantener pulsado y de doble pulsación y la distancia para empezar a arrastrar. Una zona de prueba dice qué gesto se ha reconocido y qué hace. Se guarda en interfaz.json ("controles"); los atajos, en atajos.json | Debe | Confirmado | Poner Pegar en el botón central del ratón pega al pulsarlo en el documento; cambiar un atajo desde la lista surte efecto al momento y Cancelar lo devuelve |
| RF-066 | Exportar e importar la configuración, en Opciones > Archivos y en el panel Archivos de configuración. Exportar muestra los archivos que hay (los .json, el diccionario personal, los iconos propios y los diccionarios de otros idiomas), se eligen y se guardan en un .zip. Importar abre un .zip, lee qué archivos trae, marca los que tienen errores y deja elegir cuáles se aplican: cada uno sustituye al actual, menos las palabras del diccionario, los iconos y los diccionarios, que se añaden | Debe | Confirmado | Exportar solo atajos.json e interfaz.json e importar el .zip en otro dispositivo deja elegir entre esos dos, y solo cambia lo elegido |

Pendiente de Ocram: las nuevas funciones que vaya dictando.

## Interfaz de usuario

La interfaz imita a Word de escritorio: una cinta de pestañas arriba, el documento paginado en el centro y paneles laterales ocultables.

**Cinta de pestañas (RF-015).** Las pestañas, grupos y botones se definen en el archivo cinta.json; cada herramienta es un comando independiente, de modo que añadir o mover un botón solo requiere editar ese archivo y, si la función es nueva, añadir un módulo sin tocar el núcleo.

**Pestaña Archivo:** nuevo (en blanco o desde plantilla), abrir, recientes, guardar, guardar como, guardar como plantilla, imprimir a PDF eligiendo carpeta, exportar a PDF junto al .docx (RF-049), imprimir, historial de versiones, Opciones (apariencia de la interfaz, RF-046; primer grupo de la pestaña, aparte de Configuración) y Archivos de configuración (RF-025).

**Pestaña Inicio (RF-016):**

| Grupo | Herramientas |
| --- | --- |
| Barra rápida | Guardar, Deshacer, Rehacer |
| Portapapeles | Pegar, pegado especial, Cortar, Copiar, copiar formato (brocha), copiar estilo (RF-055) |
| Fuente | Tipo de letra, tamaño, aumentar y reducir tamaño, negrita, cursiva, subrayado, tachado, subíndice, superíndice, color de fuente, resaltado, borrar formato |
| Párrafo | Viñetas, lista numerada, aumentar y disminuir sangría, alineación (izquierda, centro, derecha, justificada), interlineado, mostrar todo: marcas de formato y saltos (RF-031); ajustes finos en un cuadro de diálogo |
| Estilos | Galería de estilos (Normal, Título, Subtítulo, Título 1–3, Cita, listas) |
| Edición | Buscar, Reemplazar, Seleccionar todo |

**Pestaña Insertar:**

| Grupo | Herramientas |
| --- | --- |
| Páginas | Salto de página |
| Tablas e ilustraciones | Tabla, Imagen |
| Vínculos | Hipervínculo (RF-037) |
| Encabezado y pie | Encabezado, pie de página, número de página (RF-033) |
| Símbolos | Ecuación (RF-019), símbolo (RF-042) |

**Pestaña Disposición (RF-029, RF-030):**

| Grupo | Herramientas |
| --- | --- |
| Saltos | Salto de página, salto de columna, salto de sección (página siguiente y continuo) |
| Columnas | Una, dos o tres columnas para la sección actual o el texto seleccionado; al aplicarlo a una selección se insertan los saltos de sección continuos automáticamente, como en Word |
| Página | Márgenes, orientación y tamaño de papel |

**Pestaña Referencias:**

| Grupo | Herramientas |
| --- | --- |
| Índice | Insertar índice, actualizar índice (RF-018) |
| Notas al pie | Insertar nota al pie, insertar nota al final (RF-038) |
| Títulos | Insertar pie de figura o tabla, referencia cruzada, actualizar campos (RF-043) |

**Pestaña Vista:**

| Grupo | Herramientas |
| --- | --- |
| Mostrar | Panel de navegación (RF-017), panel de símbolos (RF-021), mostrar todo (RF-031), regla (RF-054) |
| Zoom | Zoom, 100 %, ancho de página, página completa (RF-036) |
| Ventana | Documentos abiertos (RF-044), nueva ventana y pasar a otra ventana (RF-051), vista doble (RF-044) |
| Revisión | Ortografía, gramática, diccionario personal e idioma de revisión (RF-034) |
| Apariencia | Modo claro u oscuro (RF-045), modo táctil o ratón y teclado (RF-048) |

**Pestaña Tabla (RF-011):** aparece al situar el cursor en una tabla, como en Word.

| Grupo | Herramientas |
| --- | --- |
| Crear | Insertar tabla indicando filas y columnas |
| Filas y columnas | Insertar arriba, abajo, a la izquierda o a la derecha; eliminar fila, columna o tabla |
| Celdas | Combinar y dividir; alineación vertical y horizontal del texto; sombreado |
| Bordes | Estilo, grosor y color; aplicar a toda la tabla, a la selección o quitar |
| Tamaño | Ancho de columnas, alto de filas, distribuir uniformemente, ajustar al contenido |
| Tabla | Alineación en la página, sangría, fila de encabezado repetida en cada página |

**Selección y movimiento en tablas (RF-011):** como en Word.

- Al pasar el ratón por la tabla aparece un icono en su esquina superior izquierda; al pulsarlo se selecciona toda la tabla.
- Con el ratón a la izquierda de una fila, el puntero cambia a una flecha y al pulsar se selecciona la fila entera. Arrastrando se seleccionan varias filas.
- Con el ratón justo encima del borde superior de una columna, el puntero cambia a una flecha hacia abajo y al pulsar se selecciona la columna entera. Arrastrando se seleccionan varias columnas.
- Una selección que abarca varias celdas se muestra y se trata como un rectángulo de celdas completas, no como texto seguido.
- Las flechas arriba y abajo del teclado mueven el cursor a la celda de arriba o de abajo de la misma columna al salir de la primera o la última línea de la celda. Desde la primera fila, la flecha arriba sale de la tabla hacia el párrafo anterior; desde la última, la flecha abajo sale hacia el siguiente.
- Un clic en cualquier punto de una celda (también en su parte derecha, aunque tenga poco texto) pone el cursor en esa celda.
- Con el cursor al principio de la primera celda de una tabla que no tiene ningún párrafo encima (al principio del documento o justo después de otra tabla), Intro añade un párrafo vacío encima de la tabla, como en Word; la flecha izquierda, que no tiene adónde ir, recuerda en la barra de estado que se pulse Intro.
- Criterio de aceptación: con una tabla de 3 × 3, pulsar el icono de la esquina, el lado izquierdo de la fila 2 y el borde superior de la columna 3 selecciona exactamente la tabla, la fila y la columna; Combinar celdas sobre la columna seleccionada la deja en una sola celda; y desde la celda central las flechas llevan a la celda de arriba y a la de abajo.

**Pestaña Imagen (RF-027):** aparece al seleccionar una imagen.

| Grupo | Herramientas |
| --- | --- |
| Estilos de imagen | Borde de imagen (estilo, grosor y color) |
| Tamaño | Recortar (tiradores), Recortar con medidas, ancho y alto, mantener proporción, restablecer tamaño |
| Organizar | Ajuste al texto (en línea, cuadrado, estrecho, arriba y abajo, detrás, delante), posición y alineación en la página |

**Historial de versiones (RF-032):** en la pestaña Archivo (Historial): ver historial, previsualizar una versión, restaurar, guardar una copia de una versión como archivo nuevo.

**Barra inferior:** menú ☰ fijo a la izquierda (RF-063), página actual y total, número de palabras, idioma del corrector y control de zoom (RF-034, RF-035, RF-036).

**Paneles laterales:** navegación por títulos a la izquierda (RF-017) y símbolos de ecuación (RF-021); ambos se ocultan o muestran con un botón y con un atajo configurable.

**Ratón y teclado como en escritorio (confirmado).** Con ratón y teclado la app no se comporta como un móvil sino como Word de escritorio:

- Selección con Shift + teclas de cursor, Shift + Inicio/Fin y Ctrl + Shift + flechas.
- Doble clic selecciona una palabra; triple clic selecciona el párrafo; Ctrl + clic selecciona la frase (como en Word).
- Ctrl + flechas mueve por palabras y párrafos; Inicio y Fin van al principio y final de línea; Ctrl+A selecciona todo.
- Clic en el margen izquierdo selecciona la línea; arrastrar con el ratón selecciona texto.
- Rueda del ratón para desplazarse; botón derecho abre un menú contextual, cuyos submenús se abren al pasar el ratón por encima (con el dedo, al tocarlos); el puntero cambia a cursor de texto sobre el documento.
- Ningún gesto táctil es necesario cuando se usa ratón y teclado. Para usar la tablet sin ellos existe el modo táctil (RF-048), que se activa a mano.

## Atajos de teclado

Los atajos se definen en atajos.json y cualquier herramienta de la cinta se puede asignar a uno (RF-023); botón y atajo ejecutan el mismo comando. Ocram irá dictando el resto.

| Atajo | Acción | Estado |
| --- | --- | --- |
| Ctrl+C | Copiar | Confirmado |
| Ctrl+X | Cortar | Confirmado |
| Ctrl+V | Pegar (texto e imágenes) | Confirmado |
| Ctrl+Z | Deshacer | Confirmado |
| Ctrl+Y | Rehacer | Confirmado |
| Ctrl+S | Guardar | Confirmado |
| Ctrl+N | Negrita | Confirmado |
| Ctrl+I | Cursiva | Confirmado |
| Ctrl+U | Subrayado | Confirmado |
| Ctrl+F | Buscar | Confirmado |
| Ctrl+H | Buscar y reemplazar | Confirmado |
| Ctrl+A | Seleccionar todo | Confirmado |
| Ctrl+Enter | Salto de página | Confirmado |
| Ctrl+Mayús+Enter | Salto de columna | Confirmado |
| Ctrl+Mayús+8 | Mostrar u ocultar marcas de formato y saltos | Confirmado |
| Ctrl+K | Insertar o editar hipervínculo | Confirmado |
| Ctrl+clic | Abrir hipervínculo | Confirmado |
| Ctrl+Mayús+C / Ctrl+Mayús+V | Copiar formato / pegar formato | Confirmado |
| Ctrl+rueda del ratón | Zoom | Confirmado |
| Ctrl+Tab | Cambiar de documento abierto | Confirmado |

## Archivos de configuración

Todo lo configurable se guarda en archivos de texto editables a mano; formato: JSON, en una carpeta de configuración accesible desde el gestor de archivos.

| Archivo | Contenido | Estado |
| --- | --- | --- |
| atajos.json | Atajo de teclado de cada comando | Confirmado |
| teclado.json | Distribución del teclado y símbolo que produce cada tecla; la distribución activa se elige en un menú, por defecto español de España | Confirmado |
| estilos.json | Estilos del documento, incluidos los niveles de la lista numerada | Confirmado |
| cinta.json | Pestañas, grupos y botones de la cinta | Confirmado |
| simbolos.json | Símbolos de ecuación con su atajo; de él salen el panel, los tooltips y el documento de referencia | Confirmado |
| interfaz.json | Apariencia de la interfaz: fuente y tamaño de los textos de la cinta, tamaño de los botones e iconos, modo claro, oscuro o como el sistema, número de versiones del historial, filas de la cinta o herramientas por línea y posición de cada barra. Incluye también los controles (RF-065), el pin de cada barra (RF-063) y el orden de la barra inferior (RF-059). También editable desde Archivo > Opciones (RF-046) | Confirmado |
| temas.json | Temas propios de la interfaz (colores generales y colores, fuente y efectos de cada parte) y el tema elegido para el modo claro y para el oscuro. También editable desde Archivo > Opciones > Apariencia > Temas (RF-064) | Confirmado |
| fuentes/ (carpeta) | Fuentes .ttf u .otf añadidas por el usuario (RF-047) | Confirmado |

Si un archivo tiene un error, la app arranca con los valores por defecto y muestra qué línea falla.

Archivo > Archivos de configuración muestra estos archivos y permite abrir cada uno para editarlo en una ventana nueva, recargarlos, restaurar los valores por defecto (con confirmación) y abrir su carpeta con el explorador (RF-025).

## Estilos iniciales

Configuración inicial de estilos.json (confirmada). Cada estilo define fuente, tamaño, color, negrita, cursiva, alineación, interlineado y espaciado.

| Estilo | Fuente y tamaño | Interlineado | Espacio antes / después |
| --- | --- | --- | --- |
| Normal | Calibri 11 | 1,15 | 0 / 8 pt |
| Título | Calibri Light 28, negrita | 1,0 | 0 / 12 pt |
| Subtítulo | Calibri 14, gris | 1,0 | 0 / 10 pt |
| Título 1 | Calibri Light 18, negrita | 1,0 | 12 / 6 pt |
| Título 2 | Calibri Light 14, negrita | 1,0 | 10 / 4 pt |
| Título 3 | Calibri Light 12, negrita | 1,0 | 8 / 4 pt |
| Cita | Calibri 11, cursiva | 1,15 | 6 / 6 pt |
| Lista con viñetas | Calibri 11 | 1,15 | 0 / 4 pt |
| Lista numerada | Calibri 11 | 1,15 | 0 / 4 pt |

**Lista numerada (confirmado):** tiene varios niveles y cada uno define por separado su sangría desde el margen, su interlineado y su espacio entre párrafos. Son 9 niveles, como Word; nivel 1 con el número a 0,63 cm y el texto a 1,25 cm (sangría francesa), y 1,25 cm más por cada nivel. Estos valores deben ser fáciles de localizar en el archivo.

Como Calibri no se puede distribuir con la app, se usará una fuente con las mismas medidas (ver DT-004).

## Compatibilidad con Word (.docx)

La referencia es el formato Office Open XML (ISO/IEC 29500, perfil Transitional) tal como lo escribe Microsoft Word 365 de escritorio. Cada elemento tiene un nivel de soporte:

- **Editar:** se muestra y se puede modificar.
- **Mostrar:** se ve correctamente, pero no se edita.
- **Conservar:** no se muestra, pero se guarda intacto al guardar.

Ningún elemento puede tener nivel inferior a Conservar.

| ID | Elemento .docx | Nivel MVP | Criterio de aceptación |
| --- | --- | --- | --- |
| DOCX-001 | Ida y vuelta de cualquier documento | Conservar | Sobre un corpus de prueba de 200 .docx reales, abrir y guardar sin editar no pierde ninguna parte del paquete ni ningún elemento XML; Word abre el 100 % sin avisos de reparación |
| DOCX-002 | Texto, formato de carácter y de párrafo | Editar | Ver RF-007 y RF-008 |
| DOCX-003 | Estilos (styles.xml), tema y fuentes del documento | Editar | Estilos heredados y vinculados se resuelven igual que en Word |
| DOCX-004 | Numeración y listas (numbering.xml) | Editar | Ver RF-010 |
| DOCX-005 | Tablas: celdas combinadas, anidadas, bordes, sombreado, ancho fijo y automático | Editar | Una tabla de 3 niveles de anidamiento se ve igual que en Word |
| DOCX-006 | Imágenes en línea y flotantes (PNG, JPEG, GIF, SVG, EMF/WMF) | Editar (EMF/WMF: Mostrar) | Posición, tamaño, recorte y ajuste al texto coinciden con Word a ±1 mm (RF-027) |
| DOCX-007 | Encabezados, pies, numeración de página y secciones (orientación, márgenes, columnas) | Editar | Primera página distinta y pares/impares se respetan; saltos de página, de columna y de sección continua con 2 columnas caen igual que en Word (RF-029, RF-030) |
| DOCX-008 | Hipervínculos y marcadores | Editar | Los enlaces funcionan al tocarlos y al abrir en Word |
| DOCX-009 | Comentarios | Conservar | Los comentarios no se muestran ni se crean en esta versión, pero se conservan intactos al guardar y Word los sigue viendo |
| DOCX-010 | Control de cambios (inserciones, eliminaciones, cambios de formato) | Conservar | Las revisiones de un archivo de Word se conservan intactas al guardar; la app avisa de que el documento las contiene |
| DOCX-011 | Notas al pie y al final | Editar | Las notas creadas en la app se numeran y colocan igual que en Word (RF-038) |
| DOCX-012 | Campos (TOC, fecha, página, referencias cruzadas) | Mostrar (TOC: Editar) | Se muestra el último resultado guardado; el índice (TOC) se crea y actualiza en la app (RF-018) |
| DOCX-013 | Cuadros de texto, formas y SmartArt | Editar formas existentes; SmartArt, mostrar | Las formas de dibujo (wps:wsp, también agrupadas) se ven en su posición, con su tamaño, giro y volteo, relleno y contorno (colores del tema y estilo por omisión de Word, trazo discontinuo, puntas de flecha) y su texto, que gira con la forma y se puede editar en su sitio. Rectángulo, rectángulo redondeado, elipse, líneas y conectores, flechas, triángulos, polígonos, estrellas, bocadillos, formas de diagrama de flujo y formas libres se dibujan como en Word; las demás, como su rectángulo con el mismo relleno y contorno. Cada forma se guarda en un modelo propio (tipo, posición, tamaño, giro, relleno, contorno, texto) para poder crearlas más adelante. Una forma se selecciona pulsándola fuera de sus letras y, como una imagen, se mueve arrastrándola, cambia de tamaño con sus tiradores (que giran con ella) y se copia y pega; con el clic derecho se cambian su ajuste al texto, su contorno y, si no es una línea, su relleno. La línea de una flecha termina donde empieza la punta. Los gráficos y SmartArt muestran un aviso; todo se conserva al guardar | Un documento de Word con un rectángulo azul con texto, una flecha y una línea con punta se ve igual en la app y en el PDF que en Word, y guardarlo sin tocar no cambia su XML |
| DOCX-014 | Ecuaciones (OMML) | Editar | Una ecuación creada en Word se edita en la app y viceversa, sin pérdidas (RF-019) |
| DOCX-015 | Gráficos y objetos incrustados (Excel, OLE) | Conservar | Se muestra la imagen de vista previa guardada en el archivo |
| DOCX-016 | Controles de contenido y formularios | Conservar | Se conservan al guardar |
| DOCX-017 | Macros (.docm), firmas digitales y documentos protegidos con contraseña | Conservar | Se avisa al usuario; un archivo con contraseña pide la clave antes de abrir [SUP-7] |
| DOCX-018 | Compatibilidad con versiones de Word | Conservar | Archivos guardados en Word 2007–365 abren correctamente; el modo de compatibilidad del archivo no se cambia |

Comentarios y control de cambios quedan fuera de esta versión: no se muestran ni se editan, pero se conservan intactos.

## Requisitos no funcionales

| ID | Requisito | Prioridad | Criterio de aceptación |
| --- | --- | --- | --- |
| RNF-001 | Fidelidad de paginación (WYSIWYG) | Debe | En el corpus de prueba, al menos el 95 % de los documentos tiene los mismos saltos de página que Word |
| RNF-002 | Rendimiento al abrir | Debe | Documento de 50 páginas con imágenes: menos de 3 s; de 500 páginas: menos de 10 s |
| RNF-003 | Fluidez al escribir | Debe | Latencia de pulsación a pantalla menor de 50 ms en un documento de 100 páginas |
| RNF-004 | Plataformas | Debe | Android 8.0 (API 26) o superior en tablet, como plataforma prioritaria [SUP-8]; Windows 10/11 compilable desde el mismo código como plataforma secundaria |
| RNF-005 | Dispositivo de referencia | Debe | Tablet Android en horizontal con ratón y teclado Bluetooth; también usable por tacto |
| RNF-006 | Funcionamiento sin conexión | Debe | Todas las funciones de edición operan sin internet |
| RNF-007 | Privacidad | Debe | Los documentos no salen del dispositivo salvo que el usuario los comparta; sin telemetría de contenido |
| RNF-008 | Fiabilidad | Debe | Ningún guardado deja un archivo corrupto: se escribe a un temporal y se reemplaza de forma atómica |
| RNF-009 | Idioma de la interfaz | Debe | Español; textos preparados para traducir a otros idiomas [SUP-9] |
| RNF-010 | Accesibilidad | Debería | Compatible con TalkBack y tamaño de letra del sistema |
| RNF-011 | Tamaño de la app | Debería | APK instalado menor de 60 MB |
| RNF-012 | Extensibilidad de herramientas | Debe | Añadir un botón nuevo a una pestaña existente requiere solo editar cinta.json y, si la función es nueva, un módulo; sin cambios en el núcleo |
| RNF-013 | Compatibilidad de salida con Word | Debe | Cada herramienta con equivalente en Word tiene una prueba: el .docx que genera abre en Word sin avisos, se ve igual y sigue siendo editable con la herramienta de Word |

## Decisiones técnicas

Todas las decisiones técnicas están cerradas.

| ID | Decisión | Elección | Estado |
| --- | --- | --- | --- |
| DT-001 | Lenguaje e interfaz | Kotlin + Compose Multiplatform: un único código para Android y Windows (escritorio sobre JVM); compartido el motor .docx, la maquetación, la cinta y la configuración; propio de cada plataforma solo archivos, impresión y PDF, fuentes y entrada. Android prioritario | Decidida |
| DT-002 | Motor de lectura y escritura .docx | Modelo propio en código común que guarde el XML desconocido sin tocar, para cumplir DOCX-001 | Decidida |
| DT-003 | Motor de maquetación y paginación | Propio sobre el lienzo de Compose (Skia): la única forma realista de igualar los saltos de página de Word y de que pantalla y PDF coincidan | Decidida |
| DT-004 | Fuentes | Incluir las libres métricamente compatibles (Carlito por Calibri, Caladea por Cambria, Liberation por Arial/Times) y STIX Two Math para ecuaciones; el usuario puede añadir fuentes propias, incluidas las de Microsoft, en la carpeta fuentes/ (RF-047); en Windows se usan las del sistema | Decidida |
| DT-005 | Modelo de negocio y licencia | Uso personal con código privado; solo librerías libres con licencia permisiva (Apache, MIT). Excepción aprobada por Ocram (2026-12-12): el diccionario de ortografía español RLA-ES de LibreOffice (MPL 1.1), incluido sin modificar y con su licencia. Se podrá abrir el código más adelante | Decidida |
| DT-006 | Formato de los archivos de configuración | JSON: legible, con validación y soporte nativo en Kotlin | Decidida |

**Restricciones conocidas:**

- Microsoft Word no está disponible en Android para pruebas automáticas; la verificación visual se hará comparando con renders de Word 365 en escritorio.
- Las fuentes de Microsoft (Calibri, Cambria, etc.) no se pueden distribuir con la app.

## Suposiciones (todas confirmadas por Ocram)

- **SUP-1:** "100 % compatible" significa fidelidad de ida y vuelta + fidelidad visual + edición de las funciones listadas en este documento.
- **SUP-2:** el MVP cubre texto, estilos, listas, tablas, imágenes, ecuaciones, índice, saltos, columnas, historial de versiones, encabezados, pies y secciones.
- **SUP-3:** quedan fuera la colaboración en tiempo real, la ejecución de macros, otros formatos de edición, iOS, macOS y Linux.
- **SUP-6:** comentarios y control de cambios quedan fuera por ahora; solo se conservan intactos en el archivo.
- **SUP-7:** los documentos protegidos con contraseña se pueden abrir si el usuario sabe la clave.
- **SUP-8:** versión mínima Android 8.0 (API 26).
- **SUP-9:** la interfaz es en español.

## Glosario

| Término | Significado |
| --- | --- |
| .docx | Formato de archivo de Word desde 2007: un ZIP con archivos XML (Office Open XML) |
| OOXML | Office Open XML, el estándar ISO/IEC 29500 que define .docx |
| OMML | Office Math Markup Language, el formato de las ecuaciones de Word |
| Ida y vuelta | Abrir un archivo y guardarlo de nuevo; la prueba mide si se pierde algo |
| Corpus de prueba | Colección fija de archivos .docx reales usada para medir la compatibilidad |
| MVP | Primera versión utilizable de la app |
| MoSCoW | Escala de prioridad: Debe, Debería, Podría, No ahora |
| Fuente métricamente compatible | Fuente libre con los mismos anchos de carácter que una de Microsoft, para que el texto ocupe lo mismo |
| Maquetación | Cálculo de dónde cae cada línea y cada salto de página |

## Registro de cambios

| Fecha | Versión | Cambio |
| --- | --- | --- |
| 2026-12-27 | 0.59 | Tras la 0.45.0 (Ocram): RF-013 al buscar, el panel de navegación se queda en su sitio y con su tamaño, también en una ventana estrecha |
| 2026-12-27 | 0.58 | Tras la 0.44.0 (Ocram): RF-063 el botón ☰ siempre a la vista, el pin también enseña la barra y botón de girar cada barra; RF-013 al cerrar la búsqueda vuelven los títulos al panel; RF-048 el modo táctil se pone y se quita solo según haya ratón o teclado; RF-011 y RF-027 Retroceso borra la tabla o figura seleccionada; RF-059 y RF-061 cada barra con su pestaña y su personalización, y orden de la barra inferior (RF-035) |
| 2026-12-27 | 0.57 | Tras la 0.43.0 (Ocram): RF-063 la barrita va justo donde sale la barra; RF-017 el panel de navegación, con las propiedades de las demás barras; RF-013 buscar y reemplazar en ese panel, con cada resultado en su frase; RF-059 pestaña Panel de navegación |
| 2026-12-27 | 0.56 | Tras la 0.42.0 (Ocram): RF-063 barrita que indica dónde pulsar para sacar una barra sin fijar; RF-065 triple toque para seleccionar la línea |
| 2026-12-27 | 0.55 | Peticiones de Ocram: RF-059 Opciones en grupos (Interfaz, Apariencia con los Temas, Controles, Revisión, Avisos y Archivos); RF-063 pin en cada barra; RF-065 Controles (táctil, ratón, teclado con sus atajos y lápiz); RF-066 exportar e importar la configuración en un .zip; RF-005 el espaciado de una imagen o una tabla pegada es el del estilo donde se pega |
| 2026-12-26 | 0.54 | RF-064 (Ocram) pasa a Debe: configurador de temas con los de PiExplorer de serie, y colores, fuente y efectos de cada parte de la app; archivo temas.json |
| 2026-12-25 | 0.53 | Icono nuevo (Ocram): hoja blanca con una π sobre fondo azul, a juego con PiExplorer |
| 2026-12-24 | 0.52 | Tras la 0.39.0 (Ocram): RF-059 la barra superior y la de herramientas se ajustan por separado, y número fijo de filas o de columnas con las herramientas repartidas por igual; RF-061 pestañas con solo iconos, sitio del texto respecto al icono y nombres de los grupos con fuente y tamaño propios |
| 2026-12-24 | 0.51 | Peticiones de Ocram tras la 0.38.0: RF-061 personalizar la cinta desde el clic derecho y desde Opciones > Cinta; RF-059 pestaña Barras de Opciones, con la posición de cada barra y el máximo de filas de la cinta o de herramientas por línea; RF-063 las barras ocultas salen por su lado y Opciones está en el menú ☰ |
| 2026-12-23 | 0.50 | Tras la 0.37.0 (Ocram): RF-061 con icono y texto, el texto debajo del icono; RF-044 cada vista de la vista doble con sus propias pestañas, que pasan de una a otra; RF-051 pasar un documento a otra ventana ya abierta |
| 2026-12-23 | 0.49 | Tras la revisión de la 0.36.1 (Ocram): RF-063 el botón ☰ sigue a la vista en el modo visualización; RF-061 iconos de serie nuevos para todas las herramientas, también en los menús, y solo icono sin más textos; RF-044 vista doble; RF-051 pestañas que pasan a una ventana nueva; RF-049 la carpeta del PDF se abre en el explorador; RF-056 cuadros que cambian de tamaño por las esquinas; RF-043 título en imágenes agrupadas y formas flotantes; RF-027 fuera del clic derecho Recortar con medidas y Tamaño de imagen; DOCX-013 el texto gira con su forma, las formas se mueven, cambian de tamaño, de contorno y de relleno, y la punta de las flechas; RF-059 Opciones por grupos y fuente en un desplegable; RF-064 temas de la interfaz, anotado como idea; la app pasa a llamarse PiWord y estrena icono |
| 2026-12-23 | 0.48 | RF-063 (Ocram): al entrar en el modo visualización se ocultan las barras y el menú ☰ |
| 2026-12-23 | 0.47 | RF-063 (Ocram): menú ☰ en la barra inferior para ver u ocultar las barras, modo visualización en HTML con vínculos e índice, y nombre del archivo separado en la barra superior |
| 2026-12-23 | 0.46 | RF-051 (Ocram): un documento abierto desde otra app se abre a pantalla completa, sin dividir la pantalla |
| 2026-12-18 | 0.45 | DOCX-013 formas de dibujo: se ven en su sitio (tipo, tamaño, giro, relleno, contorno, flechas y texto editable), con un modelo preparado para editarlas y crearlas más adelante |
| 2026-12-18 | 0.44 | RF-005 pegar HTML de otras apps (Chrome, Gmail, Word, OneNote): párrafos, títulos, listas, tablas, vínculos, imágenes y formato, con Mantener formato de origen, Combinar formato y Solo texto |
| 2026-12-18 | 0.43 | Tras la revisión de la 0.31.0 y la 0.32.0 (Ocram): RF-049 icono de carpeta junto al vínculo del PDF; RF-043 "Insertar título" en el clic derecho solo con imagen o tabla, espacio entre rótulo y texto, título de imagen flotante seleccionable y editable, estilo y alineación en Modificar título para todos los títulos del rótulo; RF-056 pin en los paneles; RF-048 dos dedos = clic derecho |
| 2026-12-17 | 0.42 | Guardado solo local (Ocram): se quita todo lo de OneDrive (Abrir desde OneDrive, Guardar en OneDrive, envío a la app de OneDrive, cuenta Microsoft y su Id. de aplicación en Opciones). RF-002, RF-003, RF-032, RF-040, pestaña Archivo e interfaz.json actualizados |
| 2026-12-15 | 0.41 | Tras la revisión de la 0.30.1 (Ocram): RF-043 referencia sin destino en rojo y negrita, rótulo y número al momento en los cuadros de título, título de imagen flotante agrupado con ella; RF-032 copias locales en el historial cuando no se puede guardar; RF-048 pulsación larga más corta; RF-053 barras de arriba, cinta y barra inferior se desplazan por separado; RF-060 botón fijo que amplía la ventana y vuelve al tamaño anterior |
| 2026-12-14 | 0.40 | Tras la revisión de la 0.29.0 (Ocram): RF-043 modificar títulos y referencias con el clic derecho, Administrar títulos y Administrar referencias, errores de Actualizar campos con vínculo, borrar el texto de un título borra su campo; RF-003 un solo Guardar que envía a la app de OneDrive (con carpeta recordada) y permiso para archivos del explorador; RF-032 límite de 500 MB, caducidad a los 90 días y Vaciar historial; RF-005 portapapeles con mucho texto; RF-053 la barra de arriba se desliza con la cinta |
| 2026-12-13 | 0.39 | Tras la revisión de la 0.28.0 (Ocram): RF-034 diccionario personal en las sugerencias y grupo Vista > Revisión con idiomas descargables; RF-061 cambio de atajo con botón Grabar, escritura a mano y Cancelar/Eliminar/Sustituir; RF-051 documentos abiertos desde otra app en ventana nueva; RF-049 vínculo al PDF en el aviso; Opciones como primer grupo de Archivo |
| 2026-12-12 | 0.38 | RF-034 implementado: ortografía con el diccionario RLA-ES (MPL 1.1, excepción a DT-005 aprobada por Ocram) y reglas de gramática, puntuación y espaciado; diccionario del usuario en diccionario.json; Opciones > Revisión |
| 2026-12-12 | 0.37 | RF-061 ampliado y pasado a Debe (Ocram): menú de clic derecho o pulsación larga en cada herramienta para cambiar o restaurar su icono y su atajo de teclado; carpeta iconos/ y sección "iconos" de cinta.json |
| 2026-12-12 | 0.36 | RF-044 (pestañas de documento) y RF-051 (varias ventanas, cada documento en una sola, Opciones en todas a la vez) implementados; RF-025 (editar cada archivo de configuración en una ventana nueva); RF-002 y RF-003 (abrir, guardar y exportar a PDF en OneDrive con cuenta Microsoft por Microsoft Graph, pedido por Ocram al no poder escribir por la app de OneDrive) |
| 2026-12-11 | 0.35 | Tras probar la 0.25.0: RF-043 (Ctrl+clic en una referencia lleva a su destino; Actualizar campos renumera títulos y referencias; rótulo nuevo y cambio de nombre del rótulo; título justo debajo de una imagen seguida de otra), RF-038 (notas al final), RF-059 (restaurar predeterminados pide confirmación), RF-025 (panel Archivos de configuración: recargar, restaurar con confirmación, abrir carpeta) |
| 2026-12-11 | 0.34 | Tras probar la 0.24.0 (hasta la comprobación 17): RF-019 (Retroceso conserva el nombre de la función como texto; raíz de una letra minúscula a la altura correcta), RF-062 (sobrescribir un estilo de otro tipo), RF-039 (Pegado especial en el menú del clic derecho, con una línea entre las opciones de siempre y las del objeto), RF-041 (Nuevo desde plantilla pregunta antes por los cambios), seleccionar una imagen o una tabla no mueve la vista |
| 2026-12-11 | 0.33 | Peticiones de Ocram tras la 0.23.0: RF-036 (zoom centrado; desplazamiento horizontal con el dedo y el ratón), RF-058 (avisos y errores del documento y de la configuración se pueden cerrar), RF-059 (ver u ocultar las barras de desplazamiento) |
| 2026-12-11 | 0.32 | Tras probar la 0.22.0: RF-019 (al escribir el nombre de una función el cursor entra en su argumento; paréntesis si lleva operador; espacio, Tab o flecha derecha salen), RF-009 (estilos de carácter en el menú Estilos, tras una línea), RF-062 (sobrescribir o cancelar con un nombre repetido; Duplicar estilo); los cuadros se cierran también con un clic fuera; en un elemento de lista vacío el cursor va donde empieza el texto |
| 2026-12-10 | 0.31 | Tras probar la 0.21.1: RF-019 (Tab también en funciones escritas a mano y al volver a editar una ecuación; Ctrl+Z deshace uno a uno los cambios de la ecuación también fuera de ella) |
| 2026-12-10 | 0.30 | Tras probar la 0.21.0: RF-019 (Tab sale de la estructura actual; Ctrl+Z dentro de la ecuación), RF-033 (Esc sale del encabezado; un único número de página, en todas las páginas, que se mueve o se quita) |
| 2026-12-10 | 0.29 | Detalle de RF-033 (edición del encabezado y pie en su sitio, como Word) al hacer los encabezados y la exportación a PDF |
| 2026-12-10 | 0.28 | Tras probar la 0.19.1: RF-019 (dentro de una estructura se sigue hasta Tab o flecha derecha), RF-021 (botón de símbolos a la derecha de la última pestaña), RF-060 (botón de pantalla completa a la derecha del todo), RF-046 (iconos planos con relleno de color; también pegar, imagen y modo táctil) |
| 2026-12-10 | 0.27 | Tras probar la 0.19.0: RF-019 (espacios visibles, retroceso o salir con la ecuación vacía la quita, clic a la derecha de una ecuación al final de la línea), RF-021 (botón de símbolos de ecuación a la derecha de la cinta dentro de una ecuación), RF-046 (iconos en diseño plano) |
| 2026-12-10 | 0.26 | Tras probar la 0.18.1: RF-019 (ecuación editada solo en el documento, con el cursor dentro de la ecuación construida; sin barra superior), RF-021 y RF-022 (botón del panel de símbolos en Insertar > Símbolos, atajos en el tooltip, sin cuadro aparte), RF-032 (10 copias por omisión), RF-040 (x y papelera), RF-058 (disco con el tiempo que falta), RF-059 (tamaño de la barra inferior) |
| 2026-12-10 | 0.25 | RF-024: Mayús+` escribe ^ directamente con el teclado español |
| 2026-12-10 | 0.24 | Tras probar la 0.17.1: submenús del clic derecho al pasar el ratón; RF-019 (ecuaciones escritas en el documento, la barra muestra el texto sin construir); RF-022 ("Todos los atajos" en un cuadro); detalle de RF-004 (autoguardado cada 30 s y recuperación), RF-040 (Archivo > Recientes) y RF-032 |
| 2026-12-10 | 0.23 | Tras probar la 0.17.0: RF-027 (arrastrar imágenes en línea; mover flotantes con las flechas; el ancla sigue a la imagen y la posición se conserva en Word; Estrecho sigue el contorno; recorte con tiradores; Borde de imagen; Ajustar texto y Borde en el clic derecho) |
| 2026-12-09 | 0.22 | Tras probar la 0.15.0: RF-027 (cuadro Tamaño de imagen con ▲▼, proporción bloqueable, Restablecer y vista previa; Recortar en el clic derecho; puntero sobre los tiradores; copiar y pegar conserva los cambios) |
| 2026-12-09 | 0.21 | Tras probar la 0.14.0: RF-031 (la etiqueta de un salto llega solo hasta el borde de su columna), RF-059 (tamaño de toda la cinta en Opciones), RF-060 (arranca en pantalla completa y botón en la cinta para cambiarla); Índice se queda solo en Referencias |
| 2026-12-09 | 0.20 | Añadidos RF-061 (iconos en los botones de la cinta y modo de visualización en Opciones, prioridad baja) y RF-062 (cuadro Estilos para crear, modificar y eliminar estilos) |
| 2026-12-09 | 0.19 | Tras probar la 0.13.0: RF-030 (borrar saltos de sección y quitar los que sobran), RF-056 (Intro = Aceptar), RF-018 (Actualizar índice con clic derecho), la pestaña Inicio ya no repite el grupo Insertar (Índice pasa a Insertar > Páginas); añadidos RF-058 (avisos que se van solos), RF-059 (Opciones en pestañas, cambios al momento) y RF-060 (barras del sistema y pantalla completa) |
| 2026-12-09 | 0.18 | RF-013: el foco va siempre a Buscar y Tab pasa a Reemplazar con; RF-056 se aplica a todo cuadro emergente; añadido RF-057 (Atrás y Esc cancelan lo que esté a medias y piden confirmación antes de salir de la app) |
| 2026-12-09 | 0.17 | Cambios tras probar la 0.9.1: clic en cualquier punto de una celda y párrafo encima de una tabla inicial (RF-011), etiqueta con la medida al arrastrar la regla (RF-054), foco en Buscar y Reemplazar todo sin mover la vista (RF-013), vista previa y botones ±5 % en el cuadro Párrafo (RF-008); añadidos RF-055 (Copiar estilo) y RF-056 (cuadros flotantes movibles y con rueda) |
| 2026-12-08 | 0.16 | RF-011 ampliado: selección y movimiento en tablas (icono para seleccionar la tabla, selectores de fila y columna, selección rectangular de celdas, flechas arriba y abajo entre celdas) |
| 2026-12-08 | 0.15 | RF-010 ampliado: varios estilos de lista numerada con nombre en la galería y numeración en cadena (1.1, 1.1.1) |
| 2026-12-08 | 0.14 | Añadidos RF-053 (desplazar la cinta con la rueda y el botón central del ratón) y RF-054 (regla horizontal con marcadores de sangría como en Word) |
| 2026-12-08 | 0.13 | Añadido RF-052 (zoom con pellizco en modo táctil, mismos límites que RF-036). RF-048 detallado: selección táctil como en Android (pulsación larga, arrastrar para ampliar, tiradores) |
| 2026-12-08 | 0.12 | Añadido RF-051 (varias instancias de la app en Android y Windows; cada documento abierto en una sola instancia) |
| 2026-12-08 | 0.11 | Añadido RF-050 (orientación horizontal predeterminada y preferida en el diseño; vertical admitida) |
| 2026-12-08 | 0.10 | RF-034 ampliado: ortografía en rojo y gramática, puntuación y espaciado en azul |
| 2026-12-08 | 0.9 | Añadido RF-049 (Imprimir a PDF eligiendo carpeta y Exportar a PDF junto al .docx) |
| 2026-12-08 | 0.8 | Añadido RF-048 (modo táctil conmutable, con prioridad del modo ratón y teclado) |
| 2026-12-08 | 0.7 | DT-002 a DT-005 decididas (uso privado); añadido RF-047 (fuentes externas del usuario) |
| 2026-12-08 | 0.6 | Comentarios fuera de esta versión: DOCX-009 pasa a Conservar |
| 2026-12-08 | 0.5 | Añadidos RF-033 a RF-045 y RF-046 (fuente y tamaño de la interfaz); pestañas Insertar, Referencias, Vista y Archivo; nuevos atajos; archivo interfaz.json; DOCX-011 pasa a Editar |
| 2026-12-08 | 0.4 | RF-028 (control de cambios) descartado por ahora; DOCX-010 vuelve a Conservar; añadido RF-032 (historial de versiones) |
| 2026-12-08 | 0.3 | Confirmadas todas las propuestas y suposiciones; añadidos RF-027 a RF-031; pestañas Disposición e Imagen; nuevos atajos; DT-006 decidida |
| 2026-12-08 | 0.2 | Incorporados los requisitos dictados por Ocram: principios WYSIWYG y Word de escritorio como referencia; tablet con ratón y teclado; Windows como plataforma secundaria; RF-015 a RF-026; interfaz, atajos, archivos de configuración y estilos iniciales |
| 2026-12-07 | 0.1 | Borrador inicial |
