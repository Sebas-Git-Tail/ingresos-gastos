package com.sebastian.comun.sinc

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Compara contra Monocypher 4.0.2 (herramientas/vectores.c): si falla, el celular no sincroniza con la PC. */
class CriptoTest {
    private val vectores = JSONObject(javaClass.getResource("/vectores-monocypher.json")!!.readText())

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    private fun aHex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    @Test fun elligator() {
        val lista = vectores.getJSONArray("elligator")
        for (i in 0 until lista.length()) {
            val v = lista.getJSONObject(i)
            assertEquals("vector $i", v.getString("punto"), aHex(Elligator.mapear(hex(v.getString("oculto")))))
        }
    }

    @Test fun x25519() {
        val lista = vectores.getJSONArray("x25519")
        for (i in 0 until lista.length()) {
            val v = lista.getJSONObject(i)
            val secreta = hex(v.getString("secreta"))
            assertEquals(v.getString("pub"), aHex(Cripto.publica(secreta, hex(v.getString("base")))))
            assertEquals(v.getString("pubEstandar"), aHex(Cripto.publica(secreta)))
        }
    }

    @Test fun blake2b() {
        val lista = vectores.getJSONArray("blake2b")
        for (i in 0 until lista.length()) {
            val v = lista.getJSONObject(i)
            val esperado = v.getString("hash")
            assertEquals("vector $i", esperado,
                aHex(Cripto.hash(hex(v.getString("clave")), hex(v.getString("mensaje")), esperado.length / 2)))
        }
    }

    @Test fun aead() {
        val lista = vectores.getJSONArray("aead")
        for (i in 0 until lista.length()) {
            val v = lista.getJSONObject(i)
            val contador = v.getLong("contador")
            val nonce = ByteArray(24).also { for (j in 0 until 8) it[j] = (contador ushr (8 * j)).toByte() }
            val clave = hex(v.getString("clave"))
            val plano = hex(v.getString("plano"))
            assertEquals("vector $i", v.getString("salida"), aHex(Cripto.cerrar(clave, nonce, plano)))
            assertArrayEquals(plano, Cripto.abrir(clave, nonce, hex(v.getString("salida"))))
            val roto = hex(v.getString("salida")).also { it[0] = (it[0].toInt() xor 1).toByte() }
            assertNull(Cripto.abrir(clave, nonce, roto))
        }
    }

    @Test fun canalEnOrden() {
        val a = Cripto.aleatorio(32); val b = Cripto.aleatorio(32)
        val uno = Cripto.Canal().apply { iniciar(a, b) }
        val otro = Cripto.Canal().apply { iniciar(b, a) }
        val m1 = uno.cifrar("hola".toByteArray()); val m2 = uno.cifrar("chau".toByteArray())
        assertNull(otro.descifrar(m2))                       // fuera de orden
        assertEquals("hola", String(otro.descifrar(m1)!!))
        assertNull(otro.descifrar(m1))                       // repetido
        assertEquals("chau", String(otro.descifrar(m2)!!))
        assertNull(otro.descifrar("no es base64!"))
    }

    @Test fun compartidoYOrdenChico() {
        val a = Cripto.aleatorio(32); val b = Cripto.aleatorio(32)
        val s1 = Cripto.compartido(a, Cripto.publica(b)); val s2 = Cripto.compartido(b, Cripto.publica(a))
        assertNotNull(s1); assertTrue(Cripto.iguales(s1, s2))
        assertNull(Cripto.compartido(a, ByteArray(32)))      // punto de orden chico
        assertFalse(Cripto.iguales(byteArrayOf(1), byteArrayOf(1, 2)))
    }
}
