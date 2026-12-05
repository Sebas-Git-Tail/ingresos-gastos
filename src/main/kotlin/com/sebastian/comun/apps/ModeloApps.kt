// «Apps y actualizaciones» (comun-qt/apps/ModeloApps): la versión nueva de esta app y las otras para instalar.
package com.sebastian.comun.apps

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sebastian.comun.soporte.compararVersiones
import com.sebastian.comun.soporte.versionDe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ModeloApps(private val contexto: Context, private val estaApp: String, val versionPropia: String) {
    class Fila(val app: InfoApp) {
        var instalada by mutableStateOf("")
        var disponible by mutableStateOf<Candidato?>(null)
        var buscando by mutableStateOf(false)
        var buscado by mutableStateOf(false)
        var sinConexion by mutableStateOf(false)
        var instalando by mutableStateOf(false)
        var progreso by mutableStateOf(-1.0)

        private val nueva get() = disponible?.let { d -> instalada.isEmpty() || compararVersiones(d.version, versionDe(instalada)) > 0 } == true
        val ocupado get() = buscando || instalando
        val accion get() = if (ocupado || !nueva) "" else if (instalada.isEmpty()) "Instalar" else "Actualizar"
        val estado: String get() {
            val d = disponible?.textoVersion ?: ""
            return when {
                instalando -> "Instalando…"
                buscando || !buscado -> if (instalada.isEmpty()) "Buscando…" else "Instalada $instalada · buscando…"
                sinConexion -> if (instalada.isEmpty()) "No instalada · sin conexión" else "Instalada $instalada · sin conexión"
                instalada.isEmpty() -> "No instalada · última versión $d"
                nueva -> "Instalada $instalada · hay una versión nueva: $d"
                else -> "Instalada $instalada · al día"
            }
        }
    }

    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val filas = mutableStateListOf<Fila>().apply { addAll(Catalogo.paraInstalar(estaApp).map { Fila(it) }) }
    var versionNueva by mutableStateOf(""); private set          // de esta app ("" = al día)
    var actualizando by mutableStateOf(false); private set
    var progresoPropio by mutableStateOf(-1.0); private set
    var mensaje by mutableStateOf("")
    private var disponiblePropia: Candidato? = null
    private val prefs = contexto.getSharedPreferences("apps", Context.MODE_PRIVATE)

    fun refrescar() {
        mensaje = ""
        for (f in filas) {
            if (f.instalando) continue
            f.buscando = true
            f.instalada = Actualizador.versionInstalada(contexto, f.app.paquete)
            alcance.launch {
                val c = withContext(Dispatchers.IO) { Actualizador.buscar(f.app) }
                f.disponible = c ?: f.disponible
                f.sinConexion = c == null
                f.buscando = false
                f.buscado = true
            }
        }
    }

    /** Busca la versión nueva de esta app. Sin [forzar], una vez por día. [alAvisar] se llama si hay una para avisar. */
    fun buscarActualizacion(forzar: Boolean = false, alAvisar: (String) -> Unit = {}) {
        val app = Catalogo.buscar(estaApp) ?: return
        val clave = "ultima_$estaApp"
        val tocaAvisar = !forzar && System.currentTimeMillis() - prefs.getLong(clave, 0L) >= 24 * 3600 * 1000L
        if (!forzar && !tocaAvisar && versionNueva.isEmpty()) return
        alcance.launch {
            val c = withContext(Dispatchers.IO) { Actualizador.buscar(app) } ?: return@launch
            disponiblePropia = c
            if (tocaAvisar) prefs.edit().putLong(clave, System.currentTimeMillis()).apply()
            versionNueva = if (compararVersiones(c.version, versionDe(versionPropia)) > 0) c.textoVersion else ""
            if (versionNueva.isNotEmpty() && tocaAvisar) alAvisar(versionNueva)
        }
    }

    fun actualizarEstaApp() {
        val c = disponiblePropia ?: return
        if (actualizando) return
        actualizando = true
        progresoPropio = -1.0
        mensaje = "Descargando ${Catalogo.buscar(estaApp)?.nombre ?: ""} ${c.textoVersion}…"
        alcance.launch {
            val error = withContext(Dispatchers.IO) {
                Actualizador.descargarEInstalar(contexto, c) { r, t -> alcance.launch { progresoPropio = if (t > 0) r.toDouble() / t else -1.0 } }
            }
            actualizando = false
            mensaje = error ?: "Abriendo el instalador de Android…"
        }
    }

    fun instalar(f: Fila) {
        val c = f.disponible ?: return
        if (f.instalando) return
        f.instalando = true
        f.progreso = -1.0
        mensaje = "Descargando ${f.app.nombre} ${c.textoVersion}…"
        alcance.launch {
            val error = withContext(Dispatchers.IO) {
                Actualizador.descargarEInstalar(contexto, c) { r, t -> alcance.launch { f.progreso = if (t > 0) r.toDouble() / t else -1.0 } }
            }
            f.instalando = false
            f.progreso = -1.0
            mensaje = error ?: "Abriendo el instalador de Android…"
        }
    }
}
