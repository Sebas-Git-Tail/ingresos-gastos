// Lo propio de Ingresos y Gastos en la sincronización con la PC (el protocolo está en comun-android, igual que comun-qt).
package ar.ingresosgastos.app.nucleo

import com.sebastian.comun.sinc.PerfilSinc

const val PUERTO_SINC = 45454
const val PUERTO_BUSQUEDA = 45455

/** Igual que sinc::perfil() de nucleo/sincronizacion.h. */
val PERFIL_IG = PerfilSinc("Ingresos y Gastos", "IG", "ig", PUERTO_SINC, PUERTO_BUSQUEDA)
