// Criptografía de la sincronización PC ↔ celular: lo mismo, byte por byte, que comun-qt/sinc/cripto.cpp
// (Monocypher 4.0.2) en la PC. Si algo de acá cambia, la PC y el celular dejan de entenderse: las pruebas
// (CriptoTest) comparan contra valores sacados de Monocypher con herramientas/vectores.c.
//
//  - Emparejar: CPace sobre X25519. Del código de 6 números sale el punto de partida (Elligator2 de
//    BLAKE2b(código, contexto)); quien no lo sabe obtiene otra clave.
//  - Sincronizar: X25519 con claves nuevas cada vez, mezclado con el secreto del emparejamiento.
//  - Después del saludo todo va con XChaCha20-Poly1305 (crypto_aead_lock de Monocypher) y un contador
//    por dirección como nonce.

package com.sebastian.comun.sinc

import org.bouncycastle.crypto.digests.Blake2bDigest
import org.bouncycastle.crypto.macs.Poly1305
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.math.ec.rfc7748.X25519
import java.math.BigInteger
import java.security.SecureRandom
import java.util.Base64

object Cripto {
    const val TAM_CLAVE = 32
    private val azar = SecureRandom()

    fun aleatorio(bytes: Int): ByteArray = ByteArray(bytes).also { azar.nextBytes(it) }

    /** Punto de partida del emparejamiento (CPace): Elligator2 de BLAKE2b(código, contexto). */
    fun generadorEmparejar(codigo: String, contexto: ByteArray): ByteArray {
        val clave = "comun-qt/sinc/cpace/1".toByteArray()
        val mensaje = codigo.toByteArray() + '|'.code.toByte() + contexto
        val oculto = hash(clave, mensaje, 32)
        val punto = Elligator.mapear(oculto)
        borrar(oculto)
        return punto
    }

    /** Clave pública X25519 de [secreta] desde el punto [base] (null = el punto estándar). */
    fun publica(secreta: ByteArray, base: ByteArray? = null): ByteArray {
        val p = ByteArray(32)
        if (base == null) X25519.scalarMultBase(secreta, 0, p, 0)
        else X25519.scalarMult(secreta, 0, base, 0, p, 0)
        return p
    }

    /** Secreto compartido X25519; null si la clave del otro es inválida (punto de orden chico). */
    fun compartido(secreta: ByteArray, publicaOtro: ByteArray): ByteArray? {
        if (secreta.size != 32 || publicaOtro.size != 32) return null
        val s = ByteArray(32)
        X25519.scalarMult(secreta, 0, publicaOtro, 0, s, 0)
        return if (s.all { it.toInt() == 0 }) null else s
    }

    /** BLAKE2b con clave (como crypto_blake2b_keyed: la clave se corta a 64 bytes). */
    fun hash(clave: ByteArray, mensaje: ByteArray, bytes: Int = TAM_CLAVE): ByteArray {
        val k = if (clave.isEmpty()) null else clave.copyOf(minOf(clave.size, 64))
        val d = Blake2bDigest(k, bytes, null, null)
        d.update(mensaje, 0, mensaje.size)
        return ByteArray(bytes).also { d.doFinal(it, 0) }
    }

    fun hash(clave: ByteArray, mensaje: String, bytes: Int = TAM_CLAVE) = hash(clave, mensaje.toByteArray(), bytes)

    /** Comparación en tiempo constante. */
    fun iguales(a: ByteArray?, b: ByteArray?): Boolean {
        if (a == null || b == null || a.size != b.size) return false
        var dif = 0
        for (i in a.indices) dif = dif or (a[i].toInt() xor b[i].toInt())
        return dif == 0
    }

    fun borrar(datos: ByteArray?) {
        datos?.fill(0)
    }

    // ------------------------------------------------------------------ ChaCha20 y XChaCha20-Poly1305

    private const val C0 = 0x61707865; private const val C1 = 0x3320646e
    private const val C2 = 0x79622d32; private const val C3 = 0x6b206574

    private fun leer32(b: ByteArray, o: Int) =
        (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) or
            ((b[o + 2].toInt() and 0xff) shl 16) or ((b[o + 3].toInt() and 0xff) shl 24)

    private fun escribir32(b: ByteArray, o: Int, v: Int) {
        b[o] = v.toByte(); b[o + 1] = (v ushr 8).toByte(); b[o + 2] = (v ushr 16).toByte(); b[o + 3] = (v ushr 24).toByte()
    }

    private fun cuarto(x: IntArray, a: Int, b: Int, c: Int, d: Int) {
        x[a] += x[b]; x[d] = Integer.rotateLeft(x[d] xor x[a], 16)
        x[c] += x[d]; x[b] = Integer.rotateLeft(x[b] xor x[c], 12)
        x[a] += x[b]; x[d] = Integer.rotateLeft(x[d] xor x[a], 8)
        x[c] += x[d]; x[b] = Integer.rotateLeft(x[b] xor x[c], 7)
    }

    private fun rondas(x: IntArray) {
        repeat(10) {
            cuarto(x, 0, 4, 8, 12); cuarto(x, 1, 5, 9, 13); cuarto(x, 2, 6, 10, 14); cuarto(x, 3, 7, 11, 15)
            cuarto(x, 0, 5, 10, 15); cuarto(x, 1, 6, 11, 12); cuarto(x, 2, 7, 8, 13); cuarto(x, 3, 4, 9, 14)
        }
    }

    /** HChaCha20 (crypto_chacha20_h): subclave de 32 bytes a partir de la clave y 16 bytes de nonce. */
    internal fun hchacha20(clave: ByteArray, entrada: ByteArray): ByteArray {
        val x = IntArray(16)
        x[0] = C0; x[1] = C1; x[2] = C2; x[3] = C3
        for (i in 0 until 8) x[4 + i] = leer32(clave, 4 * i)
        for (i in 0 until 4) x[12 + i] = leer32(entrada, 4 * i)
        rondas(x)
        val salida = ByteArray(32)
        for (i in 0 until 4) escribir32(salida, 4 * i, x[i])
        for (i in 0 until 4) escribir32(salida, 16 + 4 * i, x[12 + i])
        x.fill(0)
        return salida
    }

    /** ChaCha20 original (crypto_chacha20_djb): nonce de 8 bytes y contador de 64 bits. */
    internal fun chacha20Djb(datos: ByteArray, clave: ByteArray, nonce: ByteArray, contador: Long): ByteArray {
        val salida = ByteArray(datos.size)
        val entrada = IntArray(16)
        entrada[0] = C0; entrada[1] = C1; entrada[2] = C2; entrada[3] = C3
        for (i in 0 until 8) entrada[4 + i] = leer32(clave, 4 * i)
        entrada[14] = leer32(nonce, 0); entrada[15] = leer32(nonce, 4)
        val bloque = ByteArray(64)
        val x = IntArray(16)
        var ctr = contador
        var pos = 0
        while (pos < datos.size) {
            entrada[12] = ctr.toInt(); entrada[13] = (ctr ushr 32).toInt()
            entrada.copyInto(x)
            rondas(x)
            for (i in 0 until 16) escribir32(bloque, 4 * i, x[i] + entrada[i])
            val n = minOf(64, datos.size - pos)
            for (i in 0 until n) salida[pos + i] = (datos[pos + i].toInt() xor bloque[i].toInt()).toByte()
            pos += n
            ctr++
        }
        bloque.fill(0); x.fill(0); entrada.fill(0)
        return salida
    }

    private fun mac(claveAuth: ByteArray, cifrado: ByteArray): ByteArray {
        val p = Poly1305()
        p.init(KeyParameter(claveAuth, 0, 32))
        // sin datos adicionales (ad vacío): cifrado, relleno a 16, y los dos tamaños en 64 bits
        p.update(cifrado, 0, cifrado.size)
        val relleno = (16 - cifrado.size % 16) % 16
        if (relleno > 0) p.update(ByteArray(relleno), 0, relleno)
        val tamanos = ByteArray(16)
        val n = cifrado.size.toLong()
        for (i in 0 until 8) tamanos[8 + i] = (n ushr (8 * i)).toByte()
        p.update(tamanos, 0, 16)
        return ByteArray(16).also { p.doFinal(it, 0) }
    }

    /** crypto_aead_lock (XChaCha20-Poly1305) sin datos adicionales: devuelve MAC (16) + cifrado. */
    fun cerrar(clave: ByteArray, nonce: ByteArray, plano: ByteArray): ByteArray {
        val sub = hchacha20(clave, nonce.copyOfRange(0, 16))
        val n8 = nonce.copyOfRange(16, 24)
        val auth = chacha20Djb(ByteArray(64), sub, n8, 0)
        val cifrado = chacha20Djb(plano, sub, n8, 1)
        val m = mac(auth, cifrado)
        borrar(sub); borrar(auth)
        return m + cifrado
    }

    /** crypto_aead_unlock: null si el MAC no coincide. [datos] = MAC (16) + cifrado. */
    fun abrir(clave: ByteArray, nonce: ByteArray, datos: ByteArray): ByteArray? {
        if (datos.size < 16) return null
        val sub = hchacha20(clave, nonce.copyOfRange(0, 16))
        val n8 = nonce.copyOfRange(16, 24)
        val auth = chacha20Djb(ByteArray(64), sub, n8, 0)
        val cifrado = datos.copyOfRange(16, datos.size)
        val ok = iguales(mac(auth, cifrado), datos.copyOfRange(0, 16))
        val plano = if (ok) chacha20Djb(cifrado, sub, n8, 1) else null
        borrar(sub); borrar(auth)
        return plano
    }

    /**
     * Canal cifrado: una clave para mandar y otra para recibir, y un contador por dirección (el nonce).
     * Un mensaje fuera de orden, repetido o cambiado no se descifra.
     */
    class Canal {
        private var envio = ByteArray(0)
        private var recepcion = ByteArray(0)
        private var enviados = 0L
        private var recibidos = 0L
        var activo = false
            private set

        fun iniciar(claveEnvio: ByteArray, claveRecepcion: ByteArray) {
            envio = claveEnvio.copyOf(); recepcion = claveRecepcion.copyOf()
            enviados = 0; recibidos = 0; activo = true
        }

        private fun nonce(contador: Long) = ByteArray(24).also { for (i in 0 until 8) it[i] = (contador ushr (8 * i)).toByte() }

        /** Devuelve base64 (una línea). */
        fun cifrar(plano: ByteArray): String = Base64.getEncoder().encodeToString(cerrar(envio, nonce(enviados++), plano))

        fun descifrar(base64: String): ByteArray? {
            val datos = try { Base64.getDecoder().decode(base64) } catch (_: IllegalArgumentException) { return null }
            val plano = abrir(recepcion, nonce(recibidos), datos) ?: return null
            recibidos++
            return plano
        }

        fun borrar() {
            borrar(envio); borrar(recepcion); activo = false
        }
    }
}

/** Elligator2 directo (crypto_elligator_map de Monocypher), con BigInteger: se usa una vez por emparejamiento. */
internal object Elligator {
    private val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val A = BigInteger.valueOf(486662)
    private val A2 = A.multiply(A).mod(P)

    // Constantes de Monocypher en su representación de 10 «limbs» (radix 2^25.5)
    private val DESPLAZAMIENTOS = intArrayOf(0, 26, 51, 77, 102, 128, 153, 179, 204, 230)
    private fun deLimbs(vararg l: Long): BigInteger {
        var v = BigInteger.ZERO
        for (i in l.indices) v = v.add(BigInteger.valueOf(l[i]).shiftLeft(DESPLAZAMIENTOS[i]))
        return v.mod(P)
    }
    private val SQRTM1 = deLimbs(-32595792, -7943725, 9377950, 3500415, 12389472, -272473, -25146209, -2005654, 326686, 11406482)
    private val UFACTOR = deLimbs(-1917299, 15887451, -18755900, -7000830, -24778944, 544946, -16816446, 4011309, -653372, 10741468)
    private val EXP_P58 = P.subtract(BigInteger.valueOf(5)).shiftRight(3)

    private fun leer(b: ByteArray, mascaraBitsAltos: Int): BigInteger {
        val be = ByteArray(32) { b[31 - it] }
        be[0] = (be[0].toInt() and (0xff ushr mascaraBitsAltos)).toByte()
        return BigInteger(1, be)
    }

    private fun escribir(v: BigInteger): ByteArray {
        val be = v.mod(P).toByteArray()
        val salida = ByteArray(32)
        for (i in be.indices) {
            val j = be.size - 1 - i       // byte i desde el menos significativo
            if (i < 32) salida[i] = be[j]
        }
        return salida
    }

    /** invsqrt de Monocypher: (isr, es_cuadrado). */
    private fun invsqrt(x: BigInteger): Pair<BigInteger, Boolean> {
        val t0 = x.modPow(EXP_P58, P)
        val cuartica = t0.multiply(t0).multiply(x).mod(P)
        val z0 = x.signum() == 0
        val p1 = cuartica == BigInteger.ONE
        val m1 = cuartica == P.subtract(BigInteger.ONE)
        val ms = cuartica == P.subtract(SQRTM1).mod(P)
        val isr = if (m1 || ms) t0.multiply(SQRTM1).mod(P) else t0
        return isr to (p1 || m1 || z0)
    }

    fun mapear(oculto: ByteArray): ByteArray {
        fun m(a: BigInteger, b: BigInteger) = a.multiply(b).mod(P)
        var r = leer(oculto, 2)          // representante en 254 bits: se ignoran los 2 bits más altos
        r = m(r, r)
        var t1 = r.add(r).mod(P)
        var u = t1.add(BigInteger.ONE).mod(P)
        val t2 = m(u, u)
        var t3 = m(A2, t1).subtract(t2).mod(P)
        t3 = m(t3, A)
        t1 = m(t2, u)
        t1 = m(t3, t1)
        val (isr, esCuadrado) = invsqrt(t1)
        t1 = isr
        u = if (esCuadrado) BigInteger.ONE else m(r, UFACTOR)
        t1 = m(t1, t1)
        u = m(u, A); u = m(u, t3); u = m(u, t2); u = m(u, t1)
        u = P.subtract(u).mod(P)
        return escribir(u)
    }
}
