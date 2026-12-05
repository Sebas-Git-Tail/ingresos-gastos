// Pedidos HTTP simples (bloqueantes: llamarlos desde Dispatchers.IO). Reemplaza a comun-qt/red/ClienteHttp.
package com.sebastian.comun.red

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object Http {
    /** Nombre con el que se presentan los pedidos (el de la app, como QCoreApplication::applicationName). */
    @Volatile var agente = "comun-android"

    class Respuesta(val codigo: Int, val cuerpo: ByteArray) {
        val texto get() = String(cuerpo, Charsets.UTF_8)
    }

    private fun abrir(url: String, segundos: Int): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = segundos * 1000
        c.readTimeout = segundos * 1000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", agente)
        return c
    }

    private fun leer(c: HttpURLConnection): Respuesta {
        val codigo = c.responseCode
        val flujo = if (codigo >= 400) c.errorStream else c.inputStream
        val cuerpo = flujo?.use { it.readBytes() } ?: ByteArray(0)
        return Respuesta(codigo, cuerpo)
    }

    /** GET. Código 0 si no hubo conexión. */
    fun pedir(url: String, segundos: Int = 20, encabezados: Map<String, String> = emptyMap()): Respuesta = try {
        val c = abrir(url, segundos)
        encabezados.forEach { (k, v) -> c.setRequestProperty(k, v) }
        try { leer(c) } finally { c.disconnect() }
    } catch (_: IOException) { Respuesta(0, ByteArray(0)) } catch (_: IllegalArgumentException) { Respuesta(0, ByteArray(0)) }

    /** POST de JSON. Código 0 si no hubo conexión. */
    fun enviar(url: String, cuerpo: ByteArray, segundos: Int = 20): Respuesta = try {
        val c = abrir(url, segundos)
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setFixedLengthStreamingMode(cuerpo.size)
        try {
            c.outputStream.use { it.write(cuerpo) }
            leer(c)
        } finally { c.disconnect() }
    } catch (_: IOException) { Respuesta(0, ByteArray(0)) } catch (_: IllegalArgumentException) { Respuesta(0, ByteArray(0)) }

    /** Baja un archivo a [destino] (se escribe aparte y se renombra al final). [progreso]: recibido, total (-1 = no se sabe). */
    fun descargar(url: String, destino: File, progreso: (Long, Long) -> Unit = { _, _ -> }): Int = try {
        val c = abrir(url, 60)
        try {
            val codigo = c.responseCode
            if (codigo != 200) codigo else {
                val total = c.contentLengthLong
                val parcial = File(destino.path + ".parcial")
                c.inputStream.use { entrada ->
                    parcial.outputStream().use { salida ->
                        val buf = ByteArray(64 * 1024)
                        var recibido = 0L
                        while (true) {
                            val n = entrada.read(buf)
                            if (n < 0) break
                            salida.write(buf, 0, n)
                            recibido += n
                            progreso(recibido, total)
                        }
                    }
                }
                if (!parcial.renameTo(destino)) 0 else 200
            }
        } finally { c.disconnect() }
    } catch (_: IOException) { 0 } catch (_: IllegalArgumentException) { 0 }
}
