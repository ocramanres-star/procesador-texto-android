package com.procesadortexto.shared.cloud

import com.procesadortexto.shared.config.Json
import com.procesadortexto.shared.storage.AppDataStore

/** Un archivo o carpeta de OneDrive. */
data class DriveItem(val id: String, val name: String, val folder: Boolean, val size: Long, val parentId: String?)

/** Inicio de sesión con código: el usuario abre [url] y escribe [userCode]. */
class DeviceLogin(val userCode: String, val url: String, val deviceCode: String, val interval: Int, val expiresAt: Long, val message: String)

class OneDriveException(message: String) : Exception(message)

/**
 * OneDrive con Microsoft Graph (RF-003, abrir y guardar en OneDrive): inicio de sesión con código
 * (OAuth 2.0 device code, sin contraseña en la app), listar carpetas, descargar, subir y
 * sobrescribir. El token de renovación se guarda en el almacenamiento privado de la app. Todas
 * las funciones son bloqueantes: llamarlas fuera del hilo de la interfaz.
 *
 * Ocram (2026-12-11): el proveedor de OneDrive de Android no deja escribir .docx a otras apps,
 * así que se habla directamente con OneDrive.
 */
class OneDriveClient(
    private val clientId: String,
    private val store: AppDataStore,
    private val http: (String, String, Map<String, String>, ByteArray?) -> HttpResponse = ::httpCall,
    private val now: () -> Long = { com.procesadortexto.shared.nowMillis() },
) {
    private var accessToken: String? = null
    private var accessExpires = 0L

    fun clientIdIs(id: String) = id == clientId

    /** Hay una sesión guardada (token de renovación). */
    val signedIn: Boolean get() = refreshToken() != null

    /** Nombre de la cuenta con la que se entró, si se conoce. */
    val account: String? get() = tokens()?.get("cuenta") as? String

    // ------------------------------------------------------------ Inicio de sesión

    fun startLogin(): DeviceLogin {
        val r = post("$AUTH/devicecode", mapOf("client_id" to clientId, "scope" to SCOPES))
        val o = json(r)
        if (!r.ok) throw OneDriveException(authError(o))
        return DeviceLogin(
            o["user_code"] as String, (o["verification_uri"] as? String) ?: "https://microsoft.com/devicelogin",
            o["device_code"] as String, ((o["interval"] as? Double) ?: 5.0).toInt(),
            now() + (((o["expires_in"] as? Double) ?: 900.0) * 1000).toLong(), (o["message"] as? String) ?: "",
        )
    }

    /** Una consulta: true si ya ha entrado, false si aún espera; error si ha caducado o se ha rechazado. */
    fun pollLogin(login: DeviceLogin): Boolean {
        val r = post("$AUTH/token", mapOf("grant_type" to "urn:ietf:params:oauth:grant-type:device_code", "client_id" to clientId, "device_code" to login.deviceCode))
        val o = json(r)
        if (r.ok) {
            keepTokens(o)
            runCatching { me() }.getOrNull()?.let { name -> saveTokens(tokens().orEmpty() + ("cuenta" to name)) }
            return true
        }
        return when (o["error"]) {
            "authorization_pending", "slow_down" -> false
            "expired_token" -> throw OneDriveException("El código ha caducado. Vuelve a intentarlo.")
            "authorization_declined" -> throw OneDriveException("Se ha cancelado el inicio de sesión.")
            else -> throw OneDriveException(authError(o))
        }
    }

    fun signOut() {
        accessToken = null
        store.delete(TOKENS)
    }

    private fun me(): String? {
        val o = json(graph("GET", "/me?\$select=displayName,userPrincipalName"))
        return (o["userPrincipalName"] as? String) ?: (o["displayName"] as? String)
    }

    // ------------------------------------------------------------ Archivos

    /** Contenido de una carpeta (null = la raíz de OneDrive): carpetas primero y luego archivos, por nombre. */
    fun list(folderId: String?): List<DriveItem> {
        val out = ArrayList<DriveItem>()
        var path: String? = (if (folderId == null) "/me/drive/root/children" else "/me/drive/items/$folderId/children") +
            "?\$top=200&\$select=id,name,folder,file,size,parentReference"
        while (path != null) {
            val o = json(check(graph("GET", path)))
            @Suppress("UNCHECKED_CAST")
            for (v in (o["value"] as? List<Map<String, Any?>>).orEmpty()) out += item(v)
            path = (o["@odata.nextLink"] as? String)?.removePrefix(GRAPH)
        }
        return out.sortedWith(compareBy<DriveItem>({ !it.folder }, { it.name.lowercase() }))
    }

    fun item(id: String): DriveItem = item(json(check(graph("GET", "/me/drive/items/$id?\$select=id,name,folder,file,size,parentReference"))))

    fun download(id: String): ByteArray = check(graph("GET", "/me/drive/items/$id/content")).body

    /** Sobrescribe el archivo [id] con [bytes]. */
    fun overwrite(id: String, bytes: ByteArray): DriveItem =
        if (bytes.size <= SIMPLE_UPLOAD) item(json(check(graph("PUT", "/me/drive/items/$id/content", bytes, OCTET))))
        else uploadSession("/me/drive/items/$id/createUploadSession", bytes)

    /** Crea (o sustituye) el archivo [name] en la carpeta [parentId] (null = raíz). */
    fun upload(parentId: String?, name: String, bytes: ByteArray): DriveItem {
        val base = if (parentId == null) "/me/drive/root:/${encodePath(name)}:" else "/me/drive/items/$parentId:/${encodePath(name)}:"
        return if (bytes.size <= SIMPLE_UPLOAD) item(json(check(graph("PUT", "$base/content", bytes, OCTET))))
        else uploadSession("$base/createUploadSession", bytes)
    }

    /** Archivo [name] de la carpeta [parentId], si existe. */
    fun find(parentId: String?, name: String): DriveItem? = list(parentId).firstOrNull { !it.folder && it.name.equals(name, ignoreCase = true) }

    /** Subida por trozos para archivos de más de 4 MB (límite de la subida simple de Graph). */
    private fun uploadSession(path: String, bytes: ByteArray): DriveItem {
        val o = json(check(graph("POST", path, """{"item":{"@microsoft.graph.conflictBehavior":"replace"}}""".encodeToByteArray(), "application/json")))
        val url = o["uploadUrl"] as? String ?: throw OneDriveException("OneDrive no ha dado dirección de subida.")
        var start = 0
        var last: HttpResponse? = null
        while (start < bytes.size) {
            val end = minOf(start + CHUNK, bytes.size)
            val r = http("PUT", url, mapOf("Content-Range" to "bytes $start-${end - 1}/${bytes.size}"), bytes.copyOfRange(start, end))
            if (!r.ok) throw OneDriveException("No se ha podido subir a OneDrive (${r.code}).")
            last = r
            start = end
        }
        return item(json(last!!))
    }

    // ------------------------------------------------------------ HTTP y tokens

    private fun graph(method: String, path: String, body: ByteArray? = null, type: String? = null): HttpResponse {
        val headers = HashMap<String, String>()
        headers["Authorization"] = "Bearer ${token()}"
        if (type != null) headers["Content-Type"] = type
        val r = http(method, GRAPH + path, headers, body)
        if (r.code == 401) {
            // Token caducado antes de tiempo: se renueva una vez.
            accessToken = null
            headers["Authorization"] = "Bearer ${token()}"
            return http(method, GRAPH + path, headers, body)
        }
        return r
    }

    private fun token(): String {
        accessToken?.takeIf { now() < accessExpires - 60_000 }?.let { return it }
        val refresh = refreshToken() ?: throw OneDriveException("Hay que entrar en OneDrive.")
        val r = post("$AUTH/token", mapOf("grant_type" to "refresh_token", "client_id" to clientId, "refresh_token" to refresh, "scope" to SCOPES))
        val o = json(r)
        if (!r.ok) {
            if (o["error"] == "invalid_grant") signOut()
            throw OneDriveException("Hay que volver a entrar en OneDrive (${authError(o)}).")
        }
        keepTokens(o)
        return accessToken!!
    }

    private fun keepTokens(o: Map<String, Any?>) {
        accessToken = o["access_token"] as? String
        accessExpires = now() + (((o["expires_in"] as? Double) ?: 3600.0) * 1000).toLong()
        val refresh = o["refresh_token"] as? String ?: refreshToken()
        saveTokens(tokens().orEmpty() + ("refresh" to refresh) + ("cliente" to clientId))
    }

    private fun tokens(): Map<String, Any?>? = store.read(TOKENS)?.decodeToString()?.let { t ->
        @Suppress("UNCHECKED_CAST")
        runCatching { Json.parse(t) as? Map<String, Any?> }.getOrNull()
    }

    private fun refreshToken(): String? = tokens()?.takeIf { it["cliente"] == clientId }?.get("refresh") as? String

    private fun saveTokens(map: Map<String, Any?>) = store.write(TOKENS, Json.write(LinkedHashMap(map)).encodeToByteArray())

    private fun post(url: String, form: Map<String, String>): HttpResponse =
        http("POST", url, mapOf("Content-Type" to "application/x-www-form-urlencoded"), form.entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }.encodeToByteArray())

    private fun check(r: HttpResponse): HttpResponse {
        if (r.ok) return r
        val msg = runCatching { (json(r)["error"] as? Map<*, *>)?.get("message") as? String }.getOrNull()
        throw OneDriveException(when (r.code) {
            404 -> "No se encuentra en OneDrive (quizá se ha movido o borrado)."
            403 -> "OneDrive no da permiso para esto${msg?.let { ": $it" } ?: ""}."
            507 -> "No queda espacio en OneDrive."
            else -> "Error de OneDrive (${r.code})${msg?.let { ": $it" } ?: ""}."
        })
    }

    @Suppress("UNCHECKED_CAST")
    private fun json(r: HttpResponse): Map<String, Any?> = runCatching { Json.parse(r.text) as? Map<String, Any?> }.getOrNull() ?: emptyMap()

    private fun authError(o: Map<String, Any?>): String =
        (o["error_description"] as? String)?.substringBefore("\r")?.substringBefore("\n") ?: (o["error"] as? String) ?: "error desconocido"

    private fun item(v: Map<String, Any?>): DriveItem = DriveItem(
        v["id"] as String, v["name"] as? String ?: "", v["folder"] != null, ((v["size"] as? Double) ?: 0.0).toLong(),
        (v["parentReference"] as? Map<*, *>)?.get("id") as? String,
    )

    companion object {
        const val AUTH = "https://login.microsoftonline.com/common/oauth2/v2.0"
        const val GRAPH = "https://graph.microsoft.com/v1.0"
        const val SCOPES = "Files.ReadWrite User.Read offline_access"
        const val TOKENS = "onedrive/sesion.json"
        const val OCTET = "application/octet-stream"
        const val SIMPLE_UPLOAD = 4 * 1024 * 1024 - 1
        const val CHUNK = 320 * 1024 * 10

        /** Ubicación de un archivo de OneDrive en recientes e historial: "onedrive:<id>". */
        const val SCHEME = "onedrive:"

        fun encode(s: String): String {
            val sb = StringBuilder()
            for (b in s.encodeToByteArray()) {
                val c = b.toInt() and 0xFF
                if ((c in 'A'.code..'Z'.code) || (c in 'a'.code..'z'.code) || (c in '0'.code..'9'.code) || c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code) sb.append(c.toChar())
                else sb.append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 15])
            }
            return sb.toString()
        }

        private fun encodePath(name: String) = encode(name)
    }
}
