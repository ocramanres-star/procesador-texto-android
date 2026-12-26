package com.procesadortexto.shared.ui

import com.procesadortexto.shared.config.ConfigStorage
import com.procesadortexto.shared.config.UiConfig

/**
 * Las ventanas (instancias) de la app abiertas en este proceso (RF-051). Cada una tiene su
 * AppState con sus pestañas (RF-044). Sirve para que un documento solo esté abierto en una
 * ventana (si se intenta abrir en otra, se trae al frente la que lo tiene) y para que los cambios
 * de Opciones lleguen al momento a todas.
 */
object InstanceRegistry {
    /** Hora de arranque del proceso: distingue las copias de recuperación de cada ejecución (RF-004). */
    val startStamp: Long = com.procesadortexto.shared.nowMillis()

    private class Instance(val state: AppState, val bringToFront: () -> Unit, val close: (() -> Unit)?, val takesDocuments: Boolean)

    private val instances = ArrayList<Instance>()

    /**
     * Abre una ventana nueva (Vista > Nueva ventana) o, con el nombre de un archivo de
     * configuración, una ventana para editarlo (RF-025), o con el resguardo [hand] de un documento,
     * una ventana que lo recoge ([AppState.adopt]); null si la plataforma no puede.
     */
    var openWindow: ((configFile: String?, ticket: Int?) -> Unit)? = null

    /** Documentos que van de una ventana a otra que aún se está abriendo, por su resguardo. */
    private val moving = HashMap<Int, OpenDocument>()

    /** Deja [d] para que lo recoja la ventana nueva; devuelve su resguardo. */
    internal fun hand(d: OpenDocument): Int {
        moving[d.id] = d
        return d.id
    }

    /** Recoge el documento del resguardo [ticket], una sola vez. */
    internal fun take(ticket: Int): OpenDocument? = moving.remove(ticket)

    /** [close] cierra la ventana (null si no se puede); [takesDocuments], si no es la de editar un archivo de configuración. */
    fun register(state: AppState, close: (() -> Unit)? = null, takesDocuments: Boolean = true, bringToFront: () -> Unit) {
        instances.removeAll { it.state === state }
        instances += Instance(state, bringToFront, close, takesDocuments)
    }

    /** Las demás ventanas a las que se puede pasar un documento. */
    fun others(state: AppState): List<AppState> = instances.filter { it.state !== state && it.takesDocuments }.map { it.state }

    /** Un documento ha pasado de [from] a [to]: se ve la ventana que lo tiene y, si la otra se ha quedado vacía, se cierra. */
    internal fun moved(from: AppState, to: AppState) {
        instances.firstOrNull { it.state === to }?.bringToFront?.invoke()
        if (from.docs.isEmpty()) instances.firstOrNull { it.state === from }?.close?.invoke()
    }

    fun unregister(state: AppState) {
        instances.removeAll { it.state === state }
    }

    /** Número de ventanas abiertas. */
    /**
     * Copia de recuperación de todo lo que tenga cambios, ya (la app pasa a segundo plano: si el
     * usuario la cierra desde Recientes o con la ✕ de la ventana, Android no deja preguntar).
     */
    fun autosaveAll() = instances.toList().forEach { it.state.autosave() }

    val count: Int get() = instances.size

    /** Documentos abiertos en todas las ventanas. */
    fun allDocuments(): List<OpenDocument> = instances.flatMap { it.state.docs.toList() } + moving.values

    /**
     * Si otra ventana tiene abierto el documento de [location], lo activa en ella y la trae al
     * frente (RF-051). false si ninguna lo tiene.
     */
    fun bringToFront(location: String, except: AppState? = null): Boolean {
        val owner = instances.firstOrNull { it.state !== except && it.state.docs.any { d -> d.location == location } } ?: return false
        owner.state.showOpen(location)
        owner.bringToFront()
        return true
    }

    /** Las pestañas de alguna ventana han cambiado (para el futuro; hoy no hace falta avisar). */
    fun changed() {}

    /** Una ventana ha escrito la configuración: las demás la vuelven a leer (RF-051). */
    fun configChanged(from: AppState) {
        for (i in instances.toList()) if (i.state !== from) i.state.loadConfig()
    }

    /** Vista previa de Opciones en todas las ventanas. */
    fun preview(from: AppState, ui: UiConfig?) {
        for (i in instances.toList()) if (i.state !== from) i.state.uiPreview = ui
    }

    /** Vista previa de los temas (RF-064) en todas las ventanas. */
    fun previewThemes(from: AppState, themes: com.procesadortexto.shared.config.ThemesConfig?) {
        for (i in instances.toList()) if (i.state !== from) i.state.themesPreview = themes
    }

    /** Otra carpeta de configuración: la usan todas las ventanas. */
    fun storageChanged(from: AppState, storage: ConfigStorage) {
        for (i in instances.toList()) if (i.state !== from) i.state.adoptStorage(storage)
    }
}
