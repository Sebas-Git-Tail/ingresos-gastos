// Lado celular de la sincronización con la PC: el mismo protocolo (versión 2) que
// comun-qt/sinc/sincronizacion_comun.cpp, que sigue siendo el servidor en la PC.
//
//   C→S {"msg":"hola","v":2,"modo":"emparejar"|"auth","disp":..,"nombre":..,"nonce":..,"pub":..}   (JSON)
//   S→C {"msg":"hola","v":2,"disp":..,"nombre":..,"nonce":..,"pub":..}                              (JSON)
//   desde acá, cada línea es base64(MAC + JSON cifrado):
//   C→S {"msg":"prueba","prueba":..}                 S→C {"msg":"ok","prueba":..}
//   C→S {"msg":"cambios","desde":N,"hasta":M,"filas":[..]}   S→C {"msg":"cambios","hasta":K,"filas":[..]}
//   (se repite si quedó algo por mandar)             C→S {"msg":"listo"}
//   Búsqueda: UDP «XX-BUSCAR 2» a todos; la PC contesta {"xx":2,"nombre":..,"disp":..,"puerto":..}.
//
// Todo es bloqueante: llamarlo desde un hilo de fondo (Dispatchers.IO).

package com.sebastian.comun.sinc

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

object Sinc {
    const val VERSION = 2
    const val PREFIJO_SECRETO = "v2:"
    const val ESPERA_CONEXION_MS = 8000
    const val ESPERA_MENSAJE_MS = 90000          // la primera sincronización puede traer miles de filas
    const val MAX_LINEA = 128 * 1024 * 1024

    fun secretoVigente(secreto: String) =
        secreto.startsWith(PREFIJO_SECRETO) && deHex(secreto.substring(PREFIJO_SECRETO.length), 32) != null

    internal fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    internal fun deHex(s: String, bytes: Int): ByteArray? {
        if (s.length != bytes * 2) return null
        return try {
            ByteArray(bytes) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
        } catch (_: NumberFormatException) { null }
    }

    /** Lo que se firma y de donde salen las claves: todo lo que mandaron los dos en el saludo. */
    internal fun transcripcion(modo: String, dispCliente: String, dispServidor: String, nonceCliente: String,
                               nonceServidor: String, pubCliente: ByteArray, pubServidor: ByteArray) =
        "comun-qt/sinc/$VERSION|$modo|$dispCliente|$dispServidor|$nonceCliente|$nonceServidor|${hex(pubCliente)}|${hex(pubServidor)}"
            .toByteArray()

    internal class Claves(val clienteAServidor: ByteArray, val servidorACliente: ByteArray,
                          val confirmacion: ByteArray, val secretoNuevo: ByteArray)

    internal fun derivar(base: ByteArray, t: ByteArray) = Claves(
        Cripto.hash(base, "c2s|".toByteArray() + t), Cripto.hash(base, "s2c|".toByteArray() + t),
        Cripto.hash(base, "conf|".toByteArray() + t), Cripto.hash(base, "secreto|".toByteArray() + t))

    internal fun contextoEmparejar(dispCliente: String, nonceCliente: String) =
        "emparejar|$dispCliente|$nonceCliente".toByteArray()

    /** Fecha y hora local como la guarda Qt (Qt::ISODate, sin milisegundos). */
    fun ahora(): String = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
}

class ClienteSinc(private val base: BaseSinc, private val perfil: PerfilSinc) {

    data class Resultado(val ok: Boolean, val mensaje: String, val recibidas: Int = 0, val enviadas: Int = 0)
    data class Encontrado(val nombre: String, val host: String, val puerto: Int, val dispositivo: String)

    @Volatile var ocupado = false
        private set

    private class Fallo(val texto: String) : Exception(texto)

    private fun textoNoContesta() =
        "¿Está abierto ${perfil.programa} en la PC, con la sincronización activada? ¿Están en el mismo Wi-Fi (o los dos con Tailscale)?"

    fun emparejar(host: String, puerto: Int, codigo: String, estado: (String) -> Unit = {}): Resultado {
        val digitos = codigo.filter { it.isDigit() }
        if (digitos.length != 6) return Resultado(false, "El código tiene 6 números.")
        if (host.isBlank()) return Resultado(false, "Falta la dirección de la PC.")
        return correr {
            // al emparejar, la dirección la eligió la persona: no se busca otra
            Sesion(emparejar = true, codigo = digitos, dispositivoPar = "", secreto = "", estado = estado)
                .correr(host.trim(), if (puerto != 0) puerto else perfil.puerto, reintentar = false)
        }
    }

    fun sincronizar(dispositivo: String, estado: (String) -> Unit = {}): Resultado {
        val p = base.par(dispositivo) ?: return Resultado(false, "Primero hay que emparejar el celular con la PC.")
        if (!Sinc.secretoVigente(p.secreto))
            return Resultado(false, "La sincronización ahora va cifrada y hay que emparejar de nuevo con la PC " +
                "(una sola vez): Olvidar esta PC y emparejar con un código nuevo.")
        return correr {
            Sesion(emparejar = false, codigo = "", dispositivoPar = p.dispositivo, secreto = p.secreto, estado = estado)
                .correr(p.host, if (p.puerto != 0) p.puerto else perfil.puerto, reintentar = true)
        }
    }

    private fun correr(trabajo: () -> Resultado): Resultado {
        synchronized(this) {
            if (ocupado) return Resultado(false, "Ya se está sincronizando.")
            ocupado = true
        }
        try {
            return trabajo()
        } finally {
            ocupado = false
        }
    }

    /** Busca PCs en la red local (UDP). [alEncontrar] se llama con cada una apenas contesta. */
    fun buscar(milisegundos: Int = 2500, buscado: String? = null, alEncontrar: (Encontrado) -> Unit = {}): List<Encontrado> {
        val lista = mutableListOf<Encontrado>()
        val vistos = HashSet<String>()
        val pedido = "${perfil.prefijoBusqueda}-BUSCAR ${Sinc.VERSION}".toByteArray()
        try {
            DatagramSocket(0).use { udp ->
                udp.broadcast = true
                val destinos = linkedSetOf<InetAddress>(InetAddress.getByName("255.255.255.255"), InetAddress.getByName("127.0.0.1"))
                try {
                    for (i in NetworkInterface.getNetworkInterfaces()) {
                        if (!i.isUp) continue
                        for (d in i.interfaceAddresses) d.broadcast?.let { destinos += it }
                    }
                } catch (_: SocketException) {}
                for (d in destinos) {
                    try { udp.send(DatagramPacket(pedido, pedido.size, d, perfil.puertoBusqueda)) } catch (_: Exception) {}
                }
                val fin = System.currentTimeMillis() + milisegundos
                val buf = ByteArray(2048)
                while (true) {
                    val falta = fin - System.currentTimeMillis()
                    if (falta <= 0) break
                    udp.soTimeout = falta.toInt()
                    val paquete = DatagramPacket(buf, buf.size)
                    try { udp.receive(paquete) } catch (_: SocketTimeoutException) { break }
                    val o = try { JSONObject(String(paquete.data, 0, paquete.length)) } catch (_: JSONException) { continue }
                    if (o.optInt(perfil.claveBusqueda, -1) != Sinc.VERSION) continue
                    val direccion = paquete.address
                    val host = (if (direccion is Inet4Address) direccion else direccion).hostAddress ?: continue
                    val disp = o.optString("disp")
                    if (!vistos.add(disp + host)) continue
                    val e = Encontrado(o.optString("nombre"), host, o.optInt("puerto"), disp)
                    lista += e
                    alEncontrar(e)
                    if (buscado != null && disp == buscado) break
                }
            }
        } catch (_: SocketException) {}
        return lista
    }

    // ------------------------------------------------------------------ una conexión

    private inner class Sesion(
        val emparejar: Boolean,
        val codigo: String,
        var dispositivoPar: String,
        var secreto: String,
        val estado: (String) -> Unit,
    ) {
        private val canal = Cripto.Canal()
        private var host = ""
        private var puerto = 0
        private var recibidas = 0
        private var enviadas = 0
        private var rondas = 0
        private var hastaPrimerEnvio = 0L
        private var marcaSecuencia = 0L
        private var huboCambiosLocales = false
        private lateinit var salida: OutputStream

        fun correr(hostInicial: String, puertoInicial: Int, reintentar: Boolean): Resultado {
            var h = hostInicial
            var pu = puertoInicial
            var puedeReintentar = reintentar
            while (true) {
                estado("Conectando con $h…")
                val socket = Socket()
                try {
                    socket.connect(InetSocketAddress(h, pu), Sinc.ESPERA_CONEXION_MS)
                } catch (e: Exception) {
                    try { socket.close() } catch (_: Exception) {}
                    if (puedeReintentar) {
                        // La PC cambió de dirección (el router le dio otra): se la busca y se reintenta una vez
                        puedeReintentar = false
                        estado("Buscando la PC en la red…")
                        val encontrada = buscar(2000, buscado = dispositivoPar).firstOrNull { it.dispositivo == dispositivoPar }
                            ?: return Resultado(false, "No se encontró la PC. " + textoNoContesta())
                        base.par(dispositivoPar)?.let { base.guardarPar(it.copy(host = encontrada.host, puerto = encontrada.puerto)) }
                        h = encontrada.host; pu = encontrada.puerto
                        continue
                    }
                    val texto = if (e is SocketTimeoutException)
                        "La PC no contesta. ¿Está abierto ${perfil.programa} en la PC, con la sincronización activada?"
                    else "No se pudo conectar con la PC (${e.message ?: e.javaClass.simpleName}). " + textoNoContesta()
                    return Resultado(false, texto)
                }
                host = h; puerto = pu
                return try {
                    socket.use { conversar(it) }
                } catch (f: Fallo) {
                    Resultado(false, f.texto, recibidas, enviadas)
                } catch (_: SocketTimeoutException) {
                    Resultado(false, "La PC dejó de contestar.", recibidas, enviadas)
                } catch (e: java.io.IOException) {
                    Resultado(false, "Se cortó la conexión con la PC: ${e.message ?: e.javaClass.simpleName}", recibidas, enviadas)
                } finally {
                    canal.borrar()
                }
            }
        }

        private fun enviar(m: JSONObject) {
            val texto = m.toString()
            val linea = if (canal.activo) canal.cifrar(texto.toByteArray()) else texto
            salida.write((linea + "\n").toByteArray())
            salida.flush()
        }

        /** Una línea: cifrada si ya hay canal (o un error en JSON común, si el otro no tiene la clave). */
        private fun decodificar(linea: String): JSONObject? {
            var plano = linea
            if (canal.activo) {
                val d = canal.descifrar(linea)
                if (d == null) {
                    val o = try { JSONObject(linea) } catch (_: JSONException) { return null }
                    return if (o.optString("msg") == "error") o else null
                }
                plano = String(d)
            }
            return try { JSONObject(plano) } catch (_: JSONException) { null }
        }

        private fun conversar(socket: Socket): Resultado {
            socket.soTimeout = Sinc.ESPERA_MENSAJE_MS
            socket.tcpNoDelay = true
            salida = socket.getOutputStream()
            val entrada = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8), 1 shl 16)

            val nonceCliente = Sinc.hex(Cripto.aleatorio(16))
            val secretaEfimera = Cripto.aleatorio(32)
            val publicaPropia = if (emparejar)
                Cripto.publica(secretaEfimera, Cripto.generadorEmparejar(codigo, Sinc.contextoEmparejar(base.dispositivo, nonceCliente)))
            else Cripto.publica(secretaEfimera)
            val modo = if (emparejar) "emparejar" else "auth"
            enviar(JSONObject().put("msg", "hola").put("v", Sinc.VERSION).put("modo", modo)
                .put("disp", base.dispositivo).put("nombre", base.nombreDispositivo)
                .put("nonce", nonceCliente).put("pub", Sinc.hex(publicaPropia)))

            fun leer(): JSONObject {
                while (true) {
                    val linea = entrada.readLine() ?: throw java.io.IOException("la PC cerró la conexión")
                    if (linea.length > Sinc.MAX_LINEA) throw Fallo("La PC mandó algo que no se entiende (o no es la PC emparejada).")
                    val l = linea.trim()
                    if (l.isEmpty()) continue
                    val m = decodificar(l) ?: throw Fallo("La PC mandó algo que no se entiende (o no es la PC emparejada).")
                    if (m.optString("msg") == "error") throw Fallo(m.optString("texto"))
                    return m
                }
            }
            val inesperado = "La PC contestó algo inesperado."

            // ---- hola
            var m = leer()
            if (m.optString("msg") != "hola") throw Fallo(inesperado)
            if (m.optInt("v") != Sinc.VERSION)
                throw Fallo("La versión del programa en el celular y en la PC no es la misma: actualizá las dos.")
            val dispositivoServidor = m.optString("disp")
            val nombreServidor = m.optString("nombre")
            val nonceServidor = m.optString("nonce")
            val pubServidor = Sinc.deHex(m.optString("pub"), 32)
            if (!emparejar && dispositivoServidor != dispositivoPar)
                throw Fallo("En $host hay otra PC («$nombreServidor»), no la emparejada.")
            if (nonceServidor.length < 32 || pubServidor == null) throw Fallo(inesperado)

            val dh = Cripto.compartido(secretaEfimera, pubServidor)
            Cripto.borrar(secretaEfimera)
            val clave = when {
                dh == null -> null
                emparejar -> dh
                else -> Sinc.deHex(secreto.substring(Sinc.PREFIJO_SECRETO.length), 32)
                    ?.let { Cripto.hash(it, "sesion|".toByteArray() + dh) }
            } ?: throw Fallo(inesperado)
            val t = Sinc.transcripcion(modo, base.dispositivo, dispositivoServidor, nonceCliente, nonceServidor, publicaPropia, pubServidor)
            val claves = Sinc.derivar(clave, t)
            Cripto.borrar(clave)
            if (emparejar) secreto = Sinc.PREFIJO_SECRETO + Sinc.hex(claves.secretoNuevo)
            Cripto.borrar(claves.secretoNuevo)
            canal.iniciar(claves.clienteAServidor, claves.servidorACliente)
            Cripto.borrar(claves.clienteAServidor); Cripto.borrar(claves.servidorACliente)
            enviar(JSONObject().put("msg", "prueba").put("prueba", Sinc.hex(Cripto.hash(claves.confirmacion, "cliente"))))

            // ---- ok
            m = leer()
            if (m.optString("msg") != "ok") throw Fallo(inesperado)
            val prueba = Sinc.deHex(m.optString("prueba"), 32)
            val ok = Cripto.iguales(prueba, Cripto.hash(claves.confirmacion, "servidor"))
            Cripto.borrar(claves.confirmacion)
            if (!ok) throw Fallo("La PC no pudo probar que es la emparejada. Emparejá de nuevo.")
            var p = if (emparejar) {                       // par nuevo: empieza de cero
                dispositivoPar = dispositivoServidor
                Par(dispositivo = dispositivoServidor, secreto = secreto)
            } else base.par(dispositivoServidor) ?: Par(dispositivo = dispositivoServidor, secreto = secreto)
            p = p.copy(nombre = nombreServidor, host = host, puerto = puerto)
            base.guardarPar(p)
            estado("Sincronizando con $nombreServidor…")
            enviarCambios(base.cambiosDesde(p.enviado))

            // ---- cambios (una o más vueltas)
            while (true) {
                m = leer()
                if (m.optString("msg") != "cambios") throw Fallo(inesperado)
                // ¿Se cargó algo acá mientras se esperaba la respuesta? Entonces eso todavía no viajó
                if (base.secuencia() != marcaSecuencia) huboCambiosLocales = true
                val r = base.aplicarCambios(m.optJSONArray("filas") ?: JSONArray())
                if (!r.ok) throw Fallo("No se pudieron guardar los cambios: ${r.error}")
                marcaSecuencia = base.secuencia()
                recibidas += r.aplicadas
                var actual = (base.par(dispositivoPar) ?: Par(dispositivo = dispositivoPar)).copy(recibido = m.optLong("hasta"))
                if (r.ganadorasLocales.isNotEmpty() && rondas < 4) {
                    // Algo que acá quedó distinto (más nuevo, o con nombre ajustado): otra vuelta para mandarlo
                    base.guardarPar(actual)
                    enviarCambios(base.filasPorUuid(r.ganadorasLocales))
                    continue
                }
                // Lo recién recibido la PC ya lo tiene; lo cargado acá durante la sincronización va la próxima vez
                actual = actual.copy(enviado = if (huboCambiosLocales) hastaPrimerEnvio else base.secuencia(), ultimaSinc = Sinc.ahora())
                base.guardarPar(actual)
                enviar(JSONObject().put("msg", "listo"))
                try { socket.shutdownOutput() } catch (_: Exception) {}
                var texto = "Sincronizado con $nombreServidor."
                texto += if (recibidas != 0 || enviadas != 0) " Recibidos: $recibidas · Enviados: $enviadas" else " No había nada nuevo."
                return Resultado(true, texto, recibidas, enviadas)
            }
        }

        private fun enviarCambios(filas: JSONArray) {
            if (rondas == 0) {
                hastaPrimerEnvio = base.secuencia()
                huboCambiosLocales = false
            }
            marcaSecuencia = base.secuencia()
            rondas++
            enviadas += filas.length()
            val p = base.par(dispositivoPar)
            enviar(JSONObject().put("msg", "cambios").put("desde", p?.recibido ?: 0L).put("hasta", base.secuencia()).put("filas", filas))
        }
    }
}
