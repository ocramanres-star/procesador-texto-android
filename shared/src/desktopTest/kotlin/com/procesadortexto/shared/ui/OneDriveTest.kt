package com.procesadortexto.shared.ui

import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.cloud.HttpResponse
import com.procesadortexto.shared.cloud.OneDriveClient
import com.procesadortexto.shared.cloud.OneDriveException
import com.procesadortexto.shared.config.Json
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.storage.MemoryDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * OneDrive por Microsoft Graph (RF-002 abrir y RF-003 guardar en la nube): inicio de sesión con
 * código, carpetas, subir, sobrescribir, renovar el token y Exportar a PDF junto al documento.
 * Microsoft Graph se sustituye por un servidor falso en memoria.
 */
class OneDriveTest {
    /** Graph falso: una raíz con carpetas y archivos, tokens y el flujo de código. */
    private class FakeGraph {
        class Item(val id: String, var name: String, val folder: Boolean, val parent: String?, var bytes: ByteArray = ByteArray(0))

        val items = LinkedHashMap<String, Item>()
        var approved = false
        var tokenCount = 0
        var validToken = "t1"
        var nextId = 100
        val calls = ArrayList<String>()
        var pageSize = 1000

        init {
            items["root"] = Item("root", "root", true, null)
            add("Trabajo", true, "root")
            add("notas.docx", false, "root", BlankDocument.create())
        }

        fun add(name: String, folder: Boolean, parent: String, bytes: ByteArray = ByteArray(0)): Item =
            Item("i${nextId++}", name, folder, parent, bytes).also { items[it.id] = it }

        fun json(code: Int, v: Any?) = HttpResponse(code, Json.write(v).encodeToByteArray())

        fun itemJson(i: Item): Map<String, Any?> = linkedMapOf(
            "id" to i.id, "name" to i.name, "size" to i.bytes.size.toDouble(),
            "parentReference" to linkedMapOf("id" to (i.parent ?: "")),
        ).apply { if (i.folder) put("folder", linkedMapOf<String, Any?>()) else put("file", linkedMapOf<String, Any?>()) }

        fun form(body: ByteArray?): Map<String, String> = body!!.decodeToString().split("&").associate {
            val (k, v) = it.split("=", limit = 2)
            k to java.net.URLDecoder.decode(v, "UTF-8")
        }

        fun call(method: String, url: String, headers: Map<String, String>, body: ByteArray?): HttpResponse {
            calls += "$method $url"
            if (url.endsWith("/devicecode")) return json(200, linkedMapOf("user_code" to "ABCD-1234", "device_code" to "dev", "verification_uri" to "https://microsoft.com/devicelogin", "interval" to 0.0, "expires_in" to 900.0))
            if (url.endsWith("/token")) {
                val f = form(body)
                if (f["grant_type"]!!.endsWith("device_code") && !approved) return json(400, linkedMapOf("error" to "authorization_pending"))
                if (f["grant_type"] == "refresh_token" && f["refresh_token"] != "r") return json(400, linkedMapOf("error" to "invalid_grant"))
                tokenCount++
                validToken = "t$tokenCount"
                return json(200, linkedMapOf("access_token" to validToken, "refresh_token" to "r", "expires_in" to 3600.0))
            }
            if (headers["Authorization"] != "Bearer $validToken") return json(401, linkedMapOf("error" to linkedMapOf("message" to "token")))
            val path = url.removePrefix(OneDriveClient.GRAPH).substringBefore("?")
            val query = url.substringAfter("?", "")
            if (path == "/me") return json(200, linkedMapOf("userPrincipalName" to "ocram@example.com"))
            Regex("/me/drive/(?:root|items/([^/:]+))/children").matchEntire(path)?.let { m ->
                val parent = m.groupValues[1].ifEmpty { "root" }
                val all = items.values.filter { it.parent == parent }
                val skip = Regex("skip=(\\d+)").find(query)?.groupValues?.get(1)?.toInt() ?: 0
                val page = all.drop(skip).take(pageSize)
                val o = linkedMapOf<String, Any?>("value" to page.map(::itemJson))
                if (skip + pageSize < all.size) o["@odata.nextLink"] = "${OneDriveClient.GRAPH}$path?skip=${skip + pageSize}"
                return json(200, o)
            }
            Regex("/me/drive/items/([^/:]+)/content").matchEntire(path)?.let { m ->
                val i = items[m.groupValues[1]] ?: return json(404, null)
                if (method == "GET") return HttpResponse(200, i.bytes)
                i.bytes = body!!
                return json(200, itemJson(i))
            }
            Regex("/me/drive/(?:root|items/([^/:]+)):/([^:]+):/content").matchEntire(path)?.let { m ->
                val parent = m.groupValues[1].ifEmpty { "root" }
                val name = java.net.URLDecoder.decode(m.groupValues[2], "UTF-8")
                val i = items.values.firstOrNull { it.parent == parent && it.name == name } ?: add(name, false, parent)
                i.bytes = body!!
                return json(201, itemJson(i))
            }
            Regex("/me/drive/items/([^/:]+)").matchEntire(path)?.let { m ->
                return items[m.groupValues[1]]?.let { json(200, itemJson(it)) } ?: json(404, null)
            }
            return json(404, null)
        }
    }

    private class Archivos : FileAccess {
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
    }

    private val created = ArrayList<AppState>()

    @AfterTest
    fun limpiar() = created.forEach { InstanceRegistry.unregister(it) }

    private fun esperar(cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!cond() && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue(cond(), "No ha terminado a tiempo")
    }

    private fun cliente(g: FakeGraph, data: MemoryDataStore = MemoryDataStore(), now: () -> Long = { 0L }) =
        OneDriveClient("app-id", data, g::call, now)

    private fun conectado(g: FakeGraph, data: MemoryDataStore = MemoryDataStore()): OneDriveClient {
        val c = cliente(g, data)
        val login = c.startLogin()
        g.approved = true
        assertTrue(c.pollLogin(login))
        return c
    }

    @Test
    fun entrarConCodigoGuardaLaSesionYLaCuenta() {
        val g = FakeGraph()
        val data = MemoryDataStore()
        val c = cliente(g, data)
        assertFalse(c.signedIn)
        val login = c.startLogin()
        assertEquals("ABCD-1234", login.userCode)
        assertFalse(c.pollLogin(login), "Aún no se ha escrito el código")
        g.approved = true
        assertTrue(c.pollLogin(login))
        assertTrue(c.signedIn)
        assertEquals("ocram@example.com", c.account)
        // Otra instancia con el mismo almacén (otra ventana o al reabrir la app) sigue dentro.
        val otra = cliente(g, data)
        assertTrue(otra.signedIn)
        assertEquals(2, otra.list(null).size)
        // Con otro id de aplicación no vale la sesión guardada.
        assertFalse(OneDriveClient("otra-app", data, g::call) { 0L }.signedIn)
        c.signOut()
        assertFalse(cliente(g, data).signedIn)
    }

    @Test
    fun listarCarpetasPrimeroYSiguePaginas() {
        val g = FakeGraph()
        g.add("b.docx", false, "root")
        g.add("Archivo", true, "root")
        g.pageSize = 2
        val c = conectado(g)
        assertEquals(listOf("Archivo", "Trabajo", "b.docx", "notas.docx"), c.list(null).map { it.name })
        assertTrue(g.calls.any { "skip=2" in it }, "Pide la página siguiente")
    }

    @Test
    fun tokenCaducadoSeRenuevaUnaVez() {
        val g = FakeGraph()
        val c = conectado(g)
        g.validToken = "otro" // Graph ya no acepta el token: 401 → renovar con el token de renovación.
        g.tokenCount = 10
        assertEquals(2, c.list(null).size)
        assertEquals("t11", g.validToken)
        // Si la renovación se rechaza, la sesión se cierra y pide volver a entrar.
        val data = MemoryDataStore()
        data.write(OneDriveClient.TOKENS, """{"refresh":"malo","cliente":"app-id"}""".encodeToByteArray())
        val c2 = cliente(g, data)
        assertTrue(c2.signedIn)
        assertFailsWith<OneDriveException> { c2.list(null) }
        assertFalse(c2.signedIn)
    }

    @Test
    fun subirYSobrescribir() {
        val g = FakeGraph()
        val c = conectado(g)
        val trabajo = c.list(null).first { it.folder }
        val subido = c.upload(trabajo.id, "informe ñ.docx", byteArrayOf(1, 2, 3))
        assertEquals("informe ñ.docx", subido.name)
        assertEquals(trabajo.id, subido.parentId)
        c.overwrite(subido.id, byteArrayOf(9))
        assertEquals(listOf<Byte>(9), g.items[subido.id]!!.bytes.toList())
        assertNotNull(c.find(trabajo.id, "INFORME ñ.docx"))
    }

    private fun ventana(client: OneDriveClient): AppState {
        val s = AppState(Archivos(), MemoryConfigStorage(), CoroutineScope(Dispatchers.Unconfined), MemoryDataStore(), oneDriveOverride = client)
        s.loadConfig()
        InstanceRegistry.register(s) {}
        created += s
        return s
    }

    @Test
    fun abrirModificarGuardarYExportarPdfEnOneDrive() {
        val g = FakeGraph()
        val c = conectado(g)
        val w = ventana(c)
        val notas = g.items.values.first { it.name == "notas.docx" }
        w.openFromOneDrive(notas.id, notas.name)
        esperar { w.doc?.name == "notas.docx" && !w.busy }
        assertEquals(OneDriveClient.SCHEME + notas.id, w.doc!!.location)
        w.doc!!.editor.type("Hola desde la tablet")
        val antes = notas.bytes
        w.save()
        esperar { !w.doc!!.editor.modified && !w.busy }
        assertFalse(antes.contentEquals(notas.bytes), "Guardar sobrescribe el archivo de OneDrive")
        // Abrir otra vez el mismo archivo no lo duplica.
        w.openFromOneDrive(notas.id, notas.name)
        assertEquals(1, w.docs.size)
        // Exportar a PDF lo deja en la misma carpeta.
        w.exportPdf()
        esperar { g.items.values.any { it.name == "notas.pdf" } && !w.busy }
        val pdf = g.items.values.first { it.name == "notas.pdf" }
        assertEquals("root", pdf.parent)
        esperar { pdf.bytes.size > 4 }
        assertEquals("%PDF", pdf.bytes.copyOfRange(0, 4).decodeToString())
        // La segunda vez pregunta antes de sustituirlo.
        w.exportPdf()
        esperar { w.confirmReplacePdf != null }
    }

    @Test
    fun guardarComoEnUnaCarpetaDeOneDrive() {
        val g = FakeGraph()
        val c = conectado(g)
        val w = ventana(c)
        w.newDocument()
        esperar { w.doc != null }
        w.doc!!.editor.type("Nuevo")
        val trabajo = g.items.values.first { it.name == "Trabajo" }
        w.saveToOneDrive(trabajo.id, "acta")
        esperar { g.items.values.any { it.name == "acta.docx" } && !w.busy }
        val acta = g.items.values.first { it.name == "acta.docx" }
        assertEquals(trabajo.id, acta.parent)
        esperar { w.doc!!.location == OneDriveClient.SCHEME + acta.id }
        assertEquals("acta.docx", w.doc!!.name)
        // Guardar después sobrescribe ese mismo archivo, sin crear otro.
        w.doc!!.editor.type(" más")
        w.save()
        esperar { !w.doc!!.editor.modified && !w.busy }
        assertEquals(1, g.items.values.count { it.name == "acta.docx" })
    }
}
