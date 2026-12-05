// Buscar la última versión de una app (GitHub o el servidor de la casa), bajarla e instalarla
// (comun-qt/apps/Actualizador). Bloqueante: llamar desde Dispatchers.IO.
package com.sebastian.comun.apps

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import com.sebastian.comun.red.ConfigServidor
import com.sebastian.comun.red.Http
import java.io.File
import java.net.URI

class ProveedorArchivos : FileProvider()

object Actualizador {
    /** versionName de un paquete instalado, o "" si no está. */
    fun versionInstalada(contexto: Context, paquete: String): String = try {
        contexto.packageManager.getPackageInfo(paquete, 0).versionName ?: ""
    } catch (_: PackageManager.NameNotFoundException) { "" }

    /** La última versión publicada, o null si no se pudo saber (sin conexión). */
    fun buscar(app: InfoApp): Candidato? {
        for (f in app.fuentes) {
            when (f) {
                is Fuente.GitHub -> {
                    val r = Http.pedir("https://api.github.com/repos/${f.repo}/releases/latest")
                    if (r.codigo == 200) Catalogo.elegir(Catalogo.archivosDeGitHub(r.texto), app.archivoAndroid)?.let { return it }
                }
                is Fuente.Servidor -> {
                    for (raiz in ConfigServidor.raices()) {
                        val carpeta = URI(raiz).resolve(f.carpeta).toString()
                        val r = Http.pedir("$carpeta?formato=json")
                        if (r.codigo != 200) continue          // otra dirección del mismo servidor
                        Catalogo.elegir(Catalogo.archivosDeServidor(r.texto, carpeta), app.archivoAndroid)?.let { return it }
                        break
                    }
                }
            }
        }
        return null
    }

    /** Baja el APK a la caché (lo que comparte el FileProvider) y abre el instalador de Android. Devuelve el error o null. */
    fun descargarEInstalar(contexto: Context, c: Candidato, progreso: (Long, Long) -> Unit): String? {
        val carpeta = File(contexto.cacheDir, "actualizacion").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val archivo = File(carpeta, c.nombre)
        val codigo = Http.descargar(c.url, archivo, progreso)
        if (codigo != 200) return "No se pudo descargar (código $codigo)."
        val uri = FileProvider.getUriForFile(contexto, contexto.packageName + ".archivos", archivo)
        val intento = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try { contexto.startActivity(intento); null } catch (e: Exception) { "No se pudo abrir el instalador: ${e.message}" }
    }
}
