// Lo que la versión Qt de cada app guardaba con QSettings (archivos .conf/.ini dentro de files/): se lee una
// sola vez al pasar a Kotlin, para no perder la última novedad vista, el modo Sebastián o el tema.
package com.sebastian.comun.soporte

import android.content.Context
import java.io.File

object AjustesQt {
    /** «sección/clave» → valor, de todos los .conf/.ini que haya en files/ (hasta 4 carpetas de hondo). */
    fun leer(carpeta: File): Map<String, String> {
        val valores = LinkedHashMap<String, String>()
        carpeta.walkTopDown().maxDepth(4)
            .filter { it.isFile && (it.name.endsWith(".conf") || it.name.endsWith(".ini")) && it.length() < 256 * 1024 }
            .forEach { archivo ->
                var seccion = ""
                runCatching { archivo.readLines() }.getOrDefault(emptyList()).forEach { crudo ->
                    val l = crudo.trim()
                    when {
                        l.startsWith("[") && l.endsWith("]") -> seccion = l.substring(1, l.length - 1).let { if (it == "General") "" else it }
                        '=' in l && !l.startsWith(";") && !l.startsWith("#") -> {
                            val clave = l.substringBefore('=').trim()
                            var valor = l.substringAfter('=').trim()
                            if (valor.length >= 2 && valor.startsWith("\"") && valor.endsWith("\"")) valor = valor.substring(1, valor.length - 1)
                            valores[if (seccion.isEmpty()) clave else "$seccion/$clave"] = valor
                        }
                    }
                }
            }
        return valores
    }

    /** Copia lo de la versión Qt a las preferencias «soporte» (una sola vez). */
    fun migrar(contexto: Context) {
        val prefs = contexto.getSharedPreferences("soporte", Context.MODE_PRIVATE)
        if (prefs.getBoolean("migrado_qt", false)) return
        val viejos = leer(contexto.filesDir)
        prefs.edit().apply {
            viejos["novedades/vista"]?.let { putString("novedades_vista", it) }
            viejos["soporte/desarrollador"]?.let { putBoolean("desarrollador", it == "true") }
            viejos["tema/modo"]?.let { contexto.getSharedPreferences("tema", Context.MODE_PRIVATE).edit().putString("modo", it).apply() }
            putBoolean("migrado_qt", true)
        }.apply()
    }
}
