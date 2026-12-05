// Informe de fallas (comun-qt/soporte/Fallas): si la app se cierra por una falla (o le pasa algo que no
// debería), manda un informe anónimo al servidor (POST /fallas/api/informe). Lleva la app, la versión, el
// sistema y los últimos renglones del registro de la app (no los datos: ni montos ni productos).
//
// Qué cuenta como falla:
//   - una excepción de Kotlin/Java que nadie atrapó (se guarda en el momento, antes de que cierre)
//   - al abrir, lo que diga el sistema de los cierres anteriores (ApplicationExitInfo): ANR, falla nativa,
//     no pudo arrancar, demasiados recursos. Si la cerró la persona, faltó memoria o se actualizó, no.
//   - lo que la app avise con informar()
// Los informes que no se pudieron mandar quedan en files/fallas/pendientes (la misma carpeta que la versión
// Qt) y se mandan la próxima vez. Como mucho 8 por día y el mismo error una sola vez por versión.
package com.sebastian.comun.soporte

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import com.sebastian.comun.red.ConfigServidor
import com.sebastian.comun.red.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

object Fallas {
    private const val MAX_RENGLONES = 300
    private const val MAX_LARGO_RENGLON = 500
    private const val MAX_POR_DIA = 8
    private const val MAX_PENDIENTES = 20

    private var carpeta: File? = null
    private var app = ""
    private var version = ""
    private var desarrollador: () -> Boolean = { false }
    private val renglones = ArrayDeque<String>()
    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val envio = Mutex()
    @Volatile var enviando = false; private set

    /**
     * En Application.onCreate (o al principio de la actividad). [app] es el nombre que tenía la versión Qt
     * («gestor-stock-movil»), así el servidor junta los informes de antes y de ahora.
     */
    fun iniciar(contexto: Context, app: String, version: String) {
        if (carpeta != null) return
        val c = File(contexto.filesDir, "fallas")
        File(c, "pendientes").mkdirs()
        carpeta = c
        this.app = app
        this.version = version
        val prefs = contexto.getSharedPreferences("soporte", Context.MODE_PRIVATE)
        desarrollador = { prefs.getBoolean("desarrollador", false) }
        ConfigServidor.iniciar(contexto)

        val anterior = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { hilo, e ->
            runCatching {
                guardarInforme("cierre", "excepcion", limpiar(e.stackTraceToString()), registro())
                // para no informarlo de nuevo cuando el sistema diga que hubo un cierre por excepción
                prefsCierres(contexto).edit().putLong("ultima_excepcion", System.currentTimeMillis()).commit()
            }
            anterior?.uncaughtException(hilo, e)
        }
        revisarCierresAnteriores(contexto)
        alcance.launch {
            ConfigServidor.actualizar()
            enviarPendientes()
        }
    }

    private fun prefsCierres(contexto: Context) = contexto.getSharedPreferences("fallas", Context.MODE_PRIVATE)

    /** Si un cierre cuenta como falla, según el motivo y la importancia que da el sistema (como evaluarCierreAndroid). */
    fun esFalla(motivo: Int, importancia: Int): Boolean? = when (motivo) {
        ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE, ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> true
        ApplicationExitInfo.REASON_EXIT_SELF, ApplicationExitInfo.REASON_LOW_MEMORY, ApplicationExitInfo.REASON_PERMISSION_CHANGE,
        ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED, ApplicationExitInfo.REASON_DEPENDENCY_DIED,
        ApplicationExitInfo.REASON_FREEZER, ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE, ApplicationExitInfo.REASON_PACKAGE_UPDATED -> false
        ApplicationExitInfo.REASON_SIGNALED, ApplicationExitInfo.REASON_OTHER ->
            if (importancia >= ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED) false else null
        else -> null
    }

    private fun textoMotivo(motivo: Int) = when (motivo) {
        ApplicationExitInfo.REASON_CRASH -> "excepción de Java"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "falla nativa"
        ApplicationExitInfo.REASON_ANR -> "la app no respondía (ANR)"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "no pudo arrancar"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "usaba demasiados recursos"
        ApplicationExitInfo.REASON_SIGNALED -> "señal"
        else -> "motivo $motivo"
    }

    private fun revisarCierresAnteriores(contexto: Context) {
        val prefs = prefsCierres(contexto)
        val desde = prefs.getLong("revisado_hasta", 0L)
        val am = contexto.getSystemService(ActivityManager::class.java) ?: return
        val salidas = runCatching { am.getHistoricalProcessExitReasons(null, 0, 10) }.getOrDefault(emptyList())
        if (salidas.isEmpty()) return
        prefs.edit().putLong("revisado_hasta", salidas.maxOf { it.timestamp }).apply()
        if (desde == 0L) return      // primera vez (recién pasada a Kotlin): lo de antes ya lo vio la versión Qt
        val ultimaExcepcion = prefs.getLong("ultima_excepcion", 0L)
        for (s in salidas.filter { it.timestamp > desde }.sortedBy { it.timestamp }) {
            if (esFalla(s.reason, s.importance) != true) continue
            // Las excepciones de Kotlin ya se guardaron con su traza en el momento
            if (s.reason == ApplicationExitInfo.REASON_CRASH && kotlin.math.abs(s.timestamp - ultimaExcepcion) < 60_000) continue
            var detalle = "Se cerró: ${textoMotivo(s.reason)}"
            if (!s.description.isNullOrBlank()) detalle += " (${s.description})"
            if (s.reason == ApplicationExitInfo.REASON_SIGNALED) detalle += ", señal ${s.status}"
            guardarInforme("cierre", "cierre", limpiar(detalle), registro())
        }
    }

    /** Un renglón para el registro (va con los informes). */
    fun anotar(texto: String) {
        val r = limpiar(texto).take(MAX_LARGO_RENGLON)
        val marca = SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date())
        synchronized(renglones) {
            renglones.addLast("$marca $r")
            while (renglones.size > MAX_RENGLONES) renglones.removeFirst()
        }
    }

    fun registro(): List<String> = synchronized(renglones) { renglones.toList() }

    /** Una falla que la app detectó (no se cerró, pero no debería haber pasado). */
    fun informar(contexto: String, detalle: String) {
        anotar("$contexto: $detalle")
        guardarInforme("error", contexto, limpiar(detalle), registro())
        alcance.launch { enviarPendientes() }
    }

    /** Saca de un texto lo que no tiene que viajar: direcciones web (queda el sitio), archivos, correos. */
    fun limpiar(texto: String): String = texto
        .replace(Regex("""\b(https?|ftp|wss?)://([^/\s:?#"'<>]+)[^\s"'<>]*"""), "$1://$2/…")
        .replace(Regex("""\bfile://[^\s"'<>]*"""), "file://…")
        .replace(Regex("""[\w.+-]+@[\w-]+\.[\w.-]+"""), "<correo>")
        .replace("/storage/emulated/0", "<almacenamiento>")

    private fun normalizar(detalle: String) = detalle.replace(Regex("""\d+"""), "#")

    private fun leer(f: File) = runCatching { f.readText() }.getOrDefault("")

    private fun escribir(f: File, texto: String) {
        val tmp = File(f.path + ".tmp")
        tmp.writeText(texto)
        tmp.renameTo(f)
    }

    private fun datosEquipo(c: File) = JSONObject().apply {
        put("app", app)
        put("version", version)
        put("sistema", "Android ${Build.VERSION.RELEASE}")
        put("nucleo", System.getProperty("os.version") ?: "")
        put("arquitectura", Build.SUPPORTED_ABIS.firstOrNull() ?: "")
        put("qt", "Kotlin ${KotlinVersion.CURRENT}")    // el servidor solo guarda los campos que conoce
        put("desarrollador", desarrollador())
        put("modelo", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
        // Un número al azar por instalación: para saber si varios informes son del mismo equipo
        val archivoId = File(c, "equipo")
        var id = leer(archivoId).trim()
        if (id.length != 12) {
            id = UUID.randomUUID().toString().replace("-", "").take(12)
            runCatching { archivoId.writeText(id) }
        }
        put("equipo", id)
    }

    @Synchronized
    fun guardarInforme(tipo: String, contexto: String, detalle: String, registro: List<String>, siempre: Boolean = false) {
        val c = carpeta ?: return
        val hoy = LocalDate.now().toString()
        if (!siempre) {
            // El mismo error, una vez por versión
            val huella = MessageDigest.getInstance("SHA-1").digest("$tipo|$contexto|${normalizar(detalle)}".toByteArray())
                .joinToString("") { "%02x".format(it) }.take(16)
            val rutaVistos = File(c, "vistos.txt")
            val vistos = leer(rutaVistos).split('\n').filter { it.isNotBlank() }.toMutableList()
            val clave = "$version $huella"
            if (clave in vistos) return
            val rutaCuenta = File(c, "hoy.txt")
            val cuenta = leer(rutaCuenta).split(' ').filter { it.isNotBlank() }
            val hechos = if (cuenta.size == 2 && cuenta[0] == hoy) cuenta[1].toIntOrNull() ?: 0 else 0
            if (hechos >= MAX_POR_DIA) return
            vistos += clave
            escribir(rutaVistos, vistos.takeLast(200).joinToString("\n") + "\n")
            escribir(rutaCuenta, "$hoy ${hechos + 1}")
        }
        val utc = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val informe = datosEquipo(c).apply {
            put("tipo", tipo)
            put("contexto", contexto)
            put("detalle", detalle.take(4000))
            put("fecha", utc.format(Date()))
            put("registro", JSONArray(registro.takeLast(MAX_RENGLONES)))
        }
        val pendientes = File(c, "pendientes").apply { mkdirs() }
        val nombre = SimpleDateFormat("yyyyMMdd-HHmmss-SSS-", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date()) + UUID.randomUUID().toString().take(6) + ".json"
        escribir(File(pendientes, nombre), informe.toString())
        val todos = pendientes.listFiles { f -> f.name.endsWith(".json") }?.sortedBy { it.name } ?: emptyList()
        todos.dropLast(MAX_PENDIENTES).forEach { it.delete() }
    }

    /** Manda lo pendiente (bloqueante, de a uno, probando cada dirección del servidor). */
    suspend fun enviarPendientes() {
        val c = carpeta ?: return
        envio.withLock {
            val archivos = File(c, "pendientes").listFiles { f -> f.name.endsWith(".json") }?.sortedBy { it.name } ?: return
            if (archivos.isEmpty()) return
            enviando = true
            try {
                var raiz = 0
                val raices = ConfigServidor.raices()
                var i = 0
                while (i < archivos.size) {
                    if (raiz >= raices.size) return      // no hay forma de llegar al servidor: queda para la próxima
                    val cuerpo = runCatching { archivos[i].readBytes() }.getOrNull()
                    if (cuerpo == null) { i++; continue }
                    val r = Http.enviar(raices[raiz].trimEnd('/') + "/fallas/api/informe", cuerpo)
                    when {
                        r.codigo in 200..299 || r.codigo == 400 || r.codigo == 413 -> { archivos[i].delete(); i++ }
                        r.codigo == 429 -> return        // el servidor pide esperar: el resto, la próxima vez
                        else -> raiz++                   // probar por otro camino (Tailscale)
                    }
                }
            } finally {
                enviando = false
            }
        }
    }

    /** «Enviar informe de fallas» del menú: manda el registro con un comentario. true si llegó. */
    suspend fun enviarManual(comentario: String): Boolean {
        val c = carpeta ?: return false
        val detalle = comentario.trim().ifEmpty { "Informe enviado a mano desde el menú" }
        guardarInforme("manual", "manual", limpiar(detalle), registro(), siempre = true)
        enviarPendientes()
        val quedan = File(c, "pendientes").listFiles { f -> f.name.endsWith(".json") } ?: return true
        return quedan.none { leer(it).contains("\"tipo\":\"manual\"") }
    }
}
