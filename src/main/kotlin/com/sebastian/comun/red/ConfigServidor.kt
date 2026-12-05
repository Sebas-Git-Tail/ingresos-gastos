// Direcciones del servidor de la casa (comun-qt/red/ConfigServidor): lo que viene en el programa, pisado por
// https://bodrio.seb-dev.fyi/recursos/servidor.json (se guarda una copia en files/servidor.json, el mismo lugar
// que usaba la versión Qt, y se vuelve a pedir una vez por día).
package com.sebastian.comun.red

import android.content.Context
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.net.URI

object ConfigServidor {
    const val URL_CONFIG = "https://bodrio.seb-dev.fyi/recursos/servidor.json"
    private val IP = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")
    private val URL_VALIDA = Regex("""^https?://[A-Za-z0-9.\-]+(:\d+)?(/[A-Za-z0-9._~%/\-]*)?$""")

    @Volatile var webPublica = "https://bodrio.seb-dev.fyi"; private set
    @Volatile var ipLocal = "192.168.100.14"; private set
    @Volatile var ipTailscale = "100.101.213.44"; private set
    @Volatile var bodrio = listOf("https://bodrio.seb-dev.fyi/Web/Videos/Bodrio/", "https://archlinux.tail0dedb3.ts.net/Web/Videos/Bodrio/"); private set
    private var copia: File? = null

    fun iniciar(contexto: Context) {
        val f = File(contexto.filesDir, "servidor.json")
        copia = f
        if (f.exists()) runCatching { aplicar(f.readText()) }
    }

    fun aplicar(json: String): Boolean {
        val d = try { JSONObject(json) } catch (_: JSONException) { return false }
        if (d.optInt("version") != 1) return false
        d.optString("web_publica").takeIf { URL_VALIDA.matches(it) }?.let { webPublica = it }
        d.optString("ip_local").takeIf { IP.matches(it) }?.let { ipLocal = it }
        d.optString("ip_tailscale").takeIf { IP.matches(it) }?.let { ipTailscale = it }
        val lista = d.optJSONArray("bodrio")
        if (lista != null) {
            val b = (0 until lista.length()).map { lista.optString(it) }.filter { URL_VALIDA.matches(it) }
                .map { if (it.endsWith("/")) it else "$it/" }
            if (b.isNotEmpty()) bodrio = b
        }
        return true
    }

    /** Bloqueante. Si la copia tiene menos de un día (y no se fuerza), no hace nada. */
    fun actualizar(forzar: Boolean = false) {
        val f = copia ?: return
        if (!forzar && f.exists() && System.currentTimeMillis() - f.lastModified() < 24 * 3600 * 1000L) return
        val r = Http.pedir(URL_CONFIG)
        if (r.codigo != 200 || !aplicar(r.texto)) return
        runCatching {
            val tmp = File(f.path + ".tmp")
            tmp.writeBytes(r.cuerpo)
            tmp.renameTo(f)
        }
    }

    /** La dirección pública primero y después las de los videos de Bodrio (Tailscale), sin repetir. Terminan en «/». */
    fun raices(): List<String> {
        val raices = mutableListOf<String>()
        for (u in listOf(webPublica) + bodrio) {
            val r = runCatching { URI(u).resolve("/").toString() }.getOrNull() ?: continue
            if (r !in raices) raices += r
        }
        return raices
    }
}
