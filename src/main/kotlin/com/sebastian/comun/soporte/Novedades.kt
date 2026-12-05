// «Novedades»: qué cambió en cada versión (comun-qt/soporte/Novedades). Cada app trae su NOVEDADES.md en
// assets/NOVEDADES.md; se muestra solo al abrir una versión nueva y siempre desde el menú. Lo marcado
// «[Sebastián]» solo se ve en sus equipos (se prende dejando apretado «Novedades» en el menú).
package com.sebastian.comun.soporte

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

data class VersionNovedades(
    val version: List<Int>,
    val textoVersion: String,
    val fecha: String,
    val cambios: List<String>,
    val soloDesarrollador: List<Boolean>,
)

/** Versiones como QVersionNumber normalizado: sin ceros al final, y se comparan número por número. */
fun versionDe(texto: String): List<Int> {
    var t = texto.trim().removePrefix("v").removePrefix("V").replace('-', '.')
    if (!Regex("""^\d+(\.\d+)*$""").matches(t)) return emptyList()
    val n = t.split('.').map { it.toIntOrNull() ?: 0 }.toMutableList()
    while (n.isNotEmpty() && n.last() == 0) n.removeAt(n.lastIndex)
    return n
}

fun compararVersiones(a: List<Int>, b: List<Int>): Int {
    for (i in 0 until maxOf(a.size, b.size)) {
        val d = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
        if (d != 0) return d
    }
    return 0
}

object TextoNovedades {
    private val titulo = Regex("""^##\s+v?(\d+(?:\.\d+)*)\s*(?:\((.*)\))?\s*$""")
    private val item = Regex("""^\s{0,3}[-*]\s+(.*)$""")
    private val marca = Regex("""^\[sebasti[aá]n\]\s*""", RegexOption.IGNORE_CASE)

    fun leer(texto: String, desarrollador: Boolean): List<VersionNovedades> {
        class V(val texto: String, val fecha: String) { val cambios = mutableListOf<String>(); val solo = mutableListOf<Boolean>() }
        val versiones = mutableListOf<V>()
        var actual: V? = null
        var enCambio = false
        for (linea in texto.split('\n')) {
            val limpia = linea.trim()
            if (limpia.startsWith("#")) {
                enCambio = false
                val m = titulo.matchEntire(limpia)
                actual = if (m != null) V(m.groupValues[1], m.groupValues[2].trim()).also { versiones += it } else null
                continue
            }
            val a = actual ?: continue
            val m = item.matchEntire(linea)
            if (m != null) {
                var cambio = m.groupValues[1].trim()
                val mm = marca.find(cambio)
                if (mm != null) cambio = cambio.substring(mm.range.last + 1)
                a.cambios += cambio; a.solo += mm != null
                enCambio = true
            } else if (limpia.isEmpty()) {
                enCambio = false
            } else if (enCambio && a.cambios.isNotEmpty()) {
                a.cambios[a.cambios.lastIndex] = a.cambios.last() + " " + limpia
            }
        }
        return versiones.mapNotNull { v ->
            val indices = v.cambios.indices.filter { desarrollador || !v.solo[it] }
            val numero = versionDe(v.texto)
            if (indices.isEmpty() || v.texto.isEmpty()) null
            else VersionNovedades(numero, v.texto, v.fecha, indices.map { v.cambios[it] }, indices.map { v.solo[it] })
        }.sortedWith { a, b -> compararVersiones(b.version, a.version) }
    }

    /** Entre «vista» (excluida) y «actual» (incluida); si nunca se vio ninguna, solo la actual. */
    fun nuevasDesde(todas: List<VersionNovedades>, vista: List<Int>?, actual: List<Int>) = todas.filter { v ->
        compararVersiones(v.version, actual) <= 0 &&
            (if (vista == null) compararVersiones(v.version, actual) == 0 else compararVersiones(v.version, vista) > 0)
    }

    fun aMarkdown(versiones: List<VersionNovedades>, marcarDesarrollador: Boolean) = versiones.joinToString("\n") { v ->
        buildString {
            append("**Versión ${v.textoVersion}**")
            if (v.fecha.isNotEmpty()) append(" · ${v.fecha}")
            append("\n\n")
            v.cambios.forEachIndexed { i, c ->
                append("- ")
                if (v.soloDesarrollador[i] && marcarDesarrollador) append("*(solo vos)* ")
                append(c).append('\n')
            }
        }
    }
}

class Novedades(private val contexto: Context, private val versionActual: String, archivo: String = "NOVEDADES.md") {
    private val prefs = contexto.getSharedPreferences("soporte", Context.MODE_PRIVATE)
    private val texto = runCatching { contexto.assets.open(archivo).use { String(it.readBytes()) } }.getOrDefault("")

    var desarrollador by mutableStateOf(false); private set
    var textoNuevas by mutableStateOf(""); private set
    var textoTodas by mutableStateOf(""); private set
    var hayNuevas by mutableStateOf(false); private set
    val version get() = versionActual

    init {
        AjustesQt.migrar(contexto)
        cargar()
    }

    private fun cargar() {
        desarrollador = prefs.getBoolean("desarrollador", false)
        val todas = TextoNovedades.leer(texto, desarrollador)
        val actual = versionDe(versionActual)
        val vistaTexto = prefs.getString("novedades_vista", null)
        val vista = vistaTexto?.let { versionDe(it) }?.takeIf { it.isNotEmpty() }
        val nuevas = if (vista != null && compararVersiones(vista, actual) >= 0) emptyList()
            else TextoNovedades.nuevasDesde(todas, vista, actual)
        if (nuevas.isEmpty() && vistaTexto != versionActual) prefs.edit().putString("novedades_vista", versionActual).apply()
        hayNuevas = nuevas.isNotEmpty()
        textoNuevas = TextoNovedades.aMarkdown(nuevas, desarrollador)
        textoTodas = TextoNovedades.aMarkdown(todas.filter { compararVersiones(it.version, actual) <= 0 }, desarrollador)
    }

    fun marcarVistas() {
        prefs.edit().putString("novedades_vista", versionActual).apply()
        hayNuevas = false
        textoNuevas = ""
    }

    /** Escondido: prende/apaga las novedades «[Sebastián]» (dejando apretado «Novedades» en el menú). */
    fun alternarDesarrollador() {
        prefs.edit().putBoolean("desarrollador", !desarrollador).apply()
        val habia = hayNuevas
        cargar()
        if (!habia) { hayNuevas = false; textoNuevas = "" }
    }
}
