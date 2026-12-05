// Lo que la sincronización necesita de la base de datos de cada app (igual que comun-qt/sinc/base.h).
package com.sebastian.comun.sinc

import org.json.JSONArray

/** Otro dispositivo con el que se sincroniza (en el celular: la PC). */
data class Par(
    val dispositivo: String,
    val nombre: String = "",
    val secreto: String = "",          // «v2:» + 64 hex, acordado al emparejar
    val host: String = "",
    val puerto: Int = 0,
    val enviado: Long = 0,             // hasta qué cambio local ya le mandé
    val recibido: Long = 0,            // hasta qué cambio de la PC ya recibí
    val ultimaSinc: String = "",       // "AAAA-MM-DDTHH:MM:SS" (hora local), vacío = nunca
)

class ResultadoAplicar(
    var ok: Boolean = true,
    var error: String = "",
    var aplicadas: Int = 0,                                    // filas del otro que cambiaron algo acá
    var ignoradas: Int = 0,                                    // filas que no se pudieron usar
    val aceptadas: MutableList<String> = mutableListOf(),      // uuids que se tomaron del otro
    val ganadorasLocales: MutableList<String> = mutableListOf(), // acá es más nueva o se tuvo que cambiar: hay que mandarlas
)

interface BaseSinc {
    val dispositivo: String
    val nombreDispositivo: String
    fun secuencia(): Long                                      // último número de cambio local
    fun cambiosDesde(desde: Long): JSONArray
    fun filasPorUuid(uuids: List<String>): JSONArray
    fun aplicarCambios(filas: JSONArray): ResultadoAplicar
    fun par(dispositivo: String): Par?
    fun guardarPar(p: Par)
}

/** Lo que cambia entre una app y otra. */
data class PerfilSinc(
    val programa: String,              // "Gestor de Stock": para los mensajes
    val prefijoBusqueda: String,       // "GS": la búsqueda por UDP manda «GS-BUSCAR 2»
    val claveBusqueda: String,         // "gs": la PC contesta {"gs": 2, ...}
    val puerto: Int,
    val puertoBusqueda: Int,
)
