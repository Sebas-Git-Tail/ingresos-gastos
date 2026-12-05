// Las apps de Sebastián que se pueden instalar o actualizar desde cualquiera de ellas (comun-qt/apps/CatalogoApps).
// Carina y Bodrio están ocultas: solo se actualizan solas, nunca se listan.
package com.sebastian.comun.apps

import com.sebastian.comun.soporte.compararVersiones
import com.sebastian.comun.soporte.versionDe
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder

sealed class Fuente {
    data class GitHub(val repo: String) : Fuente()              // «Sebas-Git-Tail/Android-Manager»
    data class Servidor(val carpeta: String) : Fuente()         // «/Bodrio-Supremo/»
}

data class InfoApp(
    val id: String,
    val nombre: String,
    val descripcion: String = "",
    val oculta: Boolean = false,
    val fuentes: List<Fuente>,
    val archivoAndroid: String,       // expresión regular; el grupo 1 es la versión
    val paquete: String,
)

data class Candidato(val nombre: String, val url: String, val version: List<Int>, val textoVersion: String)

object Catalogo {
    private const val USUARIO = "Sebas-Git-Tail/"

    val lista = listOf(
        InfoApp("gestor-stock", "Gestor de stock",
            "Productos, precios y ventas del negocio, con la app del celular sincronizada.",
            fuentes = listOf(Fuente.GitHub(USUARIO + "gestor-stock-cpp")),
            archivoAndroid = """^gestor-stock-movil-(\d+\.\d+\.\d+)\.apk$""", paquete = "ar.gestorstock.app"),
        InfoApp("ingresos-gastos", "Ingresos y gastos",
            "Ingresos, gastos, cuentas y presupuestos, sincronizado entre la PC y el celular.",
            fuentes = listOf(Fuente.GitHub(USUARIO + "ingresos-gastos")),
            archivoAndroid = """^ingresos-gastos-movil-(\d+\.\d+\.\d+)\.apk$""", paquete = "ar.ingresosgastos.app"),
        InfoApp("Android-Manager", "Android Manager", "Descargas de videos y música y respaldo del celular.",
            fuentes = listOf(Fuente.GitHub(USUARIO + "Android-Manager")),
            archivoAndroid = """^Android-Manager-(\d+\.\d+\.\d+)\.apk$""", paquete = "com.sebastian.androidmanager"),
        InfoApp("Bodrio-Supremo", "Bodrio Supremo", oculta = true,
            fuentes = listOf(Fuente.Servidor("/Bodrio-Supremo/")),
            archivoAndroid = """^Bodrio-Supremo-(\d+\.\d+\.\d+)\.apk$""", paquete = "com.sebastian.bodriosupremo"),
    )

    fun buscar(id: String) = lista.firstOrNull { it.id == id }
    fun paraInstalar(estaApp: String) = lista.filter { !it.oculta && it.id != estaApp }

    fun elegir(archivos: List<Pair<String, String>>, patron: String): Candidato? {
        val re = Regex(patron)
        var mejor: Candidato? = null
        for ((nombre, url) in archivos) {
            val m = re.find(nombre) ?: continue
            val v = versionDe(m.groupValues[1])
            if (v.isEmpty()) continue
            if (mejor == null || compararVersiones(v, mejor.version) > 0) mejor = Candidato(nombre, url, v, m.groupValues[1])
        }
        return mejor
    }

    fun archivosDeGitHub(json: String): List<Pair<String, String>> {
        val release = try { JSONObject(json) } catch (_: JSONException) { return emptyList() }
        if (release.optBoolean("draft") || release.optBoolean("prerelease")) return emptyList()
        val assets = release.optJSONArray("assets") ?: return emptyList()
        return (0 until assets.length()).mapNotNull { i ->
            val o = assets.optJSONObject(i) ?: return@mapNotNull null
            val url = o.optString("browser_download_url")
            val u = runCatching { URI(url) }.getOrNull()
            if (u?.scheme == "https" && u.host == "github.com") o.optString("name") to url else null    // solo de GitHub por HTTPS
        }
    }

    fun archivosDeServidor(json: String, carpeta: String): List<Pair<String, String>> {
        val lista = try { JSONArray(json) } catch (_: JSONException) { return emptyList() }
        return (0 until lista.length()).mapNotNull { i ->
            val o = lista.optJSONObject(i) ?: return@mapNotNull null
            val nombre = o.optString("nombre")
            if (o.optBoolean("carpeta") || nombre.isEmpty() || '/' in nombre || '\\' in nombre) null
            else nombre to URI(carpeta).resolve(URLEncoder.encode(nombre, "UTF-8").replace("+", "%20")).toString()
        }
    }
}
