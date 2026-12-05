package com.sebastian.comun.sinc

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * El cliente Kotlin contra el servidor C++ de la PC de verdad (comun-qt, herramientas/servidor_sinc).
 * Si no está compilado, la prueba se saltea: compilarlo con
 *   cmake -S herramientas/servidor_sinc -B build/servidor_sinc -G Ninja && cmake --build build/servidor_sinc
 */
class CruzadaTest {
    private lateinit var proceso: Process
    private val lineas = LinkedBlockingQueue<String>()
    private var puerto = 0

    /** La misma base de juguete que el servidor, del lado del celular. */
    class BaseJuguete : BaseSinc {
        override val dispositivo = "celu-de-prueba"
        override val nombreDispositivo = "Celular de prueba"
        val filas = LinkedHashMap<String, JSONObject>()
        val seqFila = HashMap<String, Long>()
        var seq = 0L
        val pares = HashMap<String, Par>()
        override fun secuencia() = seq
        override fun cambiosDesde(desde: Long) = JSONArray().also { a -> filas.forEach { (u, o) -> if (seqFila[u]!! > desde) a.put(o) } }
        override fun filasPorUuid(uuids: List<String>) = JSONArray().also { a -> uuids.forEach { u -> filas[u]?.let { a.put(it) } } }
        override fun aplicarCambios(filas: JSONArray): ResultadoAplicar {
            val r = ResultadoAplicar()
            for (i in 0 until filas.length()) {
                val o = filas.getJSONObject(i)
                val u = o.optString("u")
                if (u.isEmpty()) { r.ignoradas++; continue }
                val actual = this.filas[u]
                if (actual != null && actual.getLong("t") >= o.getLong("t")) {
                    if (actual.toString() != o.toString()) r.ganadorasLocales += u
                    continue
                }
                this.filas[u] = o; seqFila[u] = ++seq
                r.aceptadas += u; r.aplicadas++
            }
            return r
        }
        override fun par(dispositivo: String) = pares[dispositivo]
        override fun guardarPar(p: Par) { pares[p.dispositivo] = p }
        fun escribir(u: String, v: String, t: Long) { filas[u] = JSONObject().put("u", u).put("v", v).put("t", t); seqFila[u] = ++seq }
        fun valor(u: String) = filas[u]?.optString("v")
    }

    private val perfil = PerfilSinc("Programa de prueba", "PP", "pp", 0, 0)

    @Before fun iniciar() {
        val binario = File(System.getenv("SERVIDOR_SINC") ?: "build/servidor_sinc/servidor_sinc")
        assumeTrue("falta compilar ${binario.path}", binario.canExecute())
        proceso = ProcessBuilder(binario.absolutePath).redirectErrorStream(true).start()
        Thread {
            BufferedReader(InputStreamReader(proceso.inputStream)).forEachLine { lineas.put(it) }
        }.apply { isDaemon = true }.start()
        puerto = esperar("PUERTO").toInt()
    }

    @After fun terminar() {
        if (::proceso.isInitialized) proceso.destroy()
    }

    private fun mandar(c: String) { proceso.outputStream.write("$c\n".toByteArray()); proceso.outputStream.flush() }

    private fun esperar(prefijo: String): String {
        while (true) {
            val l = lineas.poll(10, TimeUnit.SECONDS) ?: throw AssertionError("el servidor no dijo $prefijo")
            if (l.startsWith("$prefijo ")) return l.removePrefix("$prefijo ")
            if (l == prefijo) return ""
        }
    }

    private fun pedir(c: String, respuesta: String): String { mandar(c); return esperar(respuesta) }

    @Test fun emparejarYSincronizar() {
        val celu = BaseJuguete()
        val cliente = ClienteSinc(celu, perfil)

        // Código equivocado: la PC lo rechaza y el celular no guarda nada
        val codigo = pedir("codigo", "CODIGO")
        val otro = ((codigo.toInt() + 1) % 1000000).toString().padStart(6, '0')
        var r = cliente.emparejar("127.0.0.1", puerto, otro)
        assertFalse(r.ok)
        assertEquals("El código no es correcto.", r.mensaje)
        assertTrue(celu.pares.isEmpty())

        // Código bueno
        r = cliente.emparejar("127.0.0.1", puerto, codigo.substring(0, 3) + " " + codigo.substring(3))
        assertTrue(r.mensaje, r.ok)
        assertEquals("Celular de prueba", esperar("EMPAREJADO"))
        val pc = celu.pares["pc-de-prueba"]!!
        assertTrue(Sinc.secretoVigente(pc.secreto))
        assertEquals("PC de prueba", pc.nombre)
        assertEquals(puerto, pc.puerto)

        // Datos de los dos lados, y un mismo dato cambiado en los dos: gana el más nuevo
        celu.escribir("a", "del-celu", 10)
        celu.escribir("c", "celu-nuevo", 30)
        pedir("escribir b de-la-pc 20", "OK")
        pedir("escribir c pc-viejo 25", "OK")
        pedir("escribir d pc-nuevo 50", "OK")
        celu.escribir("d", "celu-viejo", 40)
        r = cliente.sincronizar("pc-de-prueba")
        assertTrue(r.mensaje, r.ok)
        esperar("SINCRONIZADO")
        assertEquals("de-la-pc", celu.valor("b"))
        assertEquals("celu-nuevo", celu.valor("c"))
        assertEquals("pc-nuevo", celu.valor("d"))
        assertEquals("del-celu", pedir("valor a", "VALOR"))
        assertEquals("celu-nuevo", pedir("valor c", "VALOR"))
        assertEquals("pc-nuevo", pedir("valor d", "VALOR"))
        assertTrue(celu.pares["pc-de-prueba"]!!.ultimaSinc.isNotEmpty())

        // Otra vez sin cambios: no hay nada nuevo
        r = cliente.sincronizar("pc-de-prueba")
        assertTrue(r.mensaje, r.ok)
        assertEquals("Sincronizado con PC de prueba. No había nada nuevo.", r.mensaje)

        // Un cambio de cada lado viaja solo
        celu.escribir("e", "otro", 60)
        pedir("escribir f otra 61", "OK")
        r = cliente.sincronizar("pc-de-prueba")
        assertEquals(1, r.recibidas)
        assertEquals(1, r.enviadas)
        assertEquals("otro", pedir("valor e", "VALOR"))
        assertEquals("otra", celu.valor("f"))

        // Muchas filas (la primera sincronización de una base grande)
        for (i in 0 until 3000) celu.escribir("m$i", "valor número $i con acentos: ñandú", 100L + i)
        r = cliente.sincronizar("pc-de-prueba")
        assertTrue(r.mensaje, r.ok)
        assertEquals(3000, r.enviadas)
        assertEquals("valor número 2999 con acentos: ñandú", pedir("valor m2999", "VALOR"))

        // La PC olvidó el celular: hay que emparejar de nuevo
        pedir("olvidar", "OK")
        r = cliente.sincronizar("pc-de-prueba")
        assertFalse(r.ok)
        assertTrue(r.mensaje, r.mensaje.contains("no está emparejado"))
    }

    @Test fun secretoEquivocado() {
        val celu = BaseJuguete()
        val cliente = ClienteSinc(celu, perfil)
        assertTrue(cliente.emparejar("127.0.0.1", puerto, pedir("codigo", "CODIGO")).ok)
        val p = celu.pares["pc-de-prueba"]!!
        celu.guardarPar(p.copy(secreto = Sinc.PREFIJO_SECRETO + "00".repeat(32)))
        val r = cliente.sincronizar("pc-de-prueba")
        assertFalse(r.ok)
        assertEquals("La clave no coincide. Emparejá el celular de nuevo.", r.mensaje)
    }

    @Test fun sinPc() {
        val celu = BaseJuguete()
        val r = ClienteSinc(celu, perfil).emparejar("127.0.0.1", 1, "123456")
        assertFalse(r.ok)
        assertTrue(r.mensaje, r.mensaje.startsWith("No se pudo conectar con la PC"))
    }
}
