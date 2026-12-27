// Búsqueda, etiquetas y períodos de los reportes: lo mismo que nucleo/reportes.cpp de la PC.
package ar.ingresosgastos.app.nucleo

import java.time.LocalDate
import java.time.temporal.ChronoUnit

// ====================================================================== búsqueda

class FiltroMonto(val minimo: Long, val maximo: Long) {     // los dos incluidos
    fun coincide(c: Long) = c in minimo..maximo
}

private val COMPARACION = Regex("""^(<=|>=|<|>)(.+)$""")
private val RANGO = Regex("""^([^-]+)-([^-]+)$""")

/**
 * «2000-5000» · «<3000» · «<=3.000,50» · «>2000» · «>=2000» -> filtro por monto; si no es una de esas, null.
 * Un número suelto no es un filtro: se sigue buscando como texto.
 */
fun interpretarFiltroMonto(palabra: String): FiltroMonto? {
    COMPARACION.matchEntire(palabra)?.let { m ->
        val a = parsearPesos(m.groupValues[2]) ?: return null
        return when (m.groupValues[1]) {
            "<" -> FiltroMonto(0, a - 1)          // en centavos: «menos de 3000» es hasta 2999,99
            "<=" -> FiltroMonto(0, a)
            ">" -> FiltroMonto(a + 1, Long.MAX_VALUE)
            else -> FiltroMonto(a, Long.MAX_VALUE)
        }
    }
    RANGO.matchEntire(palabra)?.let { m ->
        val a = parsearPesos(m.groupValues[1])
        val b = parsearPesos(m.groupValues[2])
        if (a != null && b != null) return FiltroMonto(minOf(a, b), maxOf(a, b))
    }
    return null
}

/** Cada palabra tiene que aparecer (sin mayúsculas ni tildes) y los filtros por monto, cumplirse. */
class Busqueda(consulta: String = "") {
    private val palabras = mutableListOf<String>()
    private val montos = mutableListOf<FiltroMonto>()

    init {
        for (p in consulta.split(' ').filter { it.isNotEmpty() }) {
            val f = interpretarFiltroMonto(p)
            if (f != null) montos += f else palabras += normalizar(p)
        }
    }

    val vacia: Boolean get() = palabras.isEmpty() && montos.isEmpty()

    /** textoNormalizado: el de textoBusqueda(); monto: siempre positivo. */
    fun coincide(textoNormalizado: String, monto: Long): Boolean =
        montos.all { it.coincide(monto) } && palabras.all { textoNormalizado.contains(it) }
}

/** La categoría como se muestra: la suya o «Transferencia a Banco» / «Transferencia desde Efectivo». */
fun textoCategoria(m: Movimiento): String = when {
    !m.transferencia -> m.categoria
    m.cuentaContraria.isEmpty() -> "Transferencia"
    m.tipo == Tipo.Gasto -> "Transferencia a ${m.cuentaContraria}"
    else -> "Transferencia desde ${m.cuentaContraria}"
}

/** Todo lo que se puede buscar de un movimiento, ya normalizado. */
fun textoBusqueda(m: Movimiento): String = normalizar(listOf(
    textoCategoria(m), m.descripcion, if (m.transferencia) "Transferencia" else m.tipo.texto,
    formatearPesos(m.monto), formatearNumero(m.monto), m.fecha?.let(::fechaDdMmAaaa) ?: "", m.cuenta,
).joinToString(" "))

// ====================================================================== etiquetas

// # seguido de letras, números, _ o - («#vacaciones», «#auto-nuevo», «#2026»)
// Como QRegularExpression con UseUnicodePropertiesOption (PCRE2 UCP): \s = \p{Z} o \h/\v; \w = letras, números, Mn y Pc.
// Escrito con clases explícitas porque el motor de Android (ICU) no acepta (?U) y el de la JVM sin (?U) es solo ASCII.
private val ETIQUETA = Regex("""(?:^|[\p{Z}\t\n\u000B\f\r\u0085])#([\p{L}\p{N}\p{Mn}\p{Pc}\-]+)""")

/** Las #etiquetas de la descripción, sin repetir (sin importar mayúsculas), como se escribieron. */
fun etiquetasDe(descripcion: String): List<String> {
    val lista = mutableListOf<String>()
    val vistas = HashSet<String>()
    for (m in ETIQUETA.findAll(descripcion)) {
        val e = m.groupValues[1]
        if (vistas.add(normalizar(e))) lista += "#$e"
    }
    return lista
}

// ====================================================================== períodos

private fun finDeMes(d: LocalDate) = d.withDayOfMonth(d.lengthOfMonth())
private fun esMesEntero(desde: LocalDate, hasta: LocalDate) = desde.dayOfMonth == 1 && hasta == desde.plusMonths(1).minusDays(1)
private fun esAnioEntero(desde: LocalDate, hasta: LocalDate) =
    desde.monthValue == 1 && desde.dayOfMonth == 1 && hasta == LocalDate.of(desde.year, 12, 31)

/** Un mes entero -> el mes anterior; un año entero -> el anterior; otro rango -> los mismos días justo antes. */
fun periodoAnterior(desde: LocalDate?, hasta: LocalDate?): Pair<LocalDate, LocalDate>? {
    if (desde == null || hasta == null || hasta < desde) return null
    if (esMesEntero(desde, hasta)) {
        val d = desde.minusMonths(1)
        return d to d.plusMonths(1).minusDays(1)
    }
    if (esAnioEntero(desde, hasta)) return LocalDate.of(desde.year - 1, 1, 1) to LocalDate.of(desde.year - 1, 12, 31)
    val dias = ChronoUnit.DAYS.between(desde, hasta) + 1
    return desde.minusDays(dias) to desde.minusDays(1)
}

/** El rango corrido «pasos» veces (‹ ›): meses enteros -> los mismos meses antes o después; si no, los mismos días. */
fun rangoMovido(desde: LocalDate?, hasta: LocalDate?, pasos: Int): Pair<LocalDate, LocalDate>? {
    if (desde == null || hasta == null || hasta < desde) return null
    if (desde.dayOfMonth == 1 && hasta == finDeMes(hasta)) {
        val meses = (hasta.year - desde.year) * 12 + hasta.monthValue - desde.monthValue + 1
        val d = desde.plusMonths((pasos * meses).toLong())
        return d to d.plusMonths(meses.toLong()).minusDays(1)
    }
    val dias = ChronoUnit.DAYS.between(desde, hasta) + 1
    return desde.plusDays(pasos * dias) to hasta.plusDays(pasos * dias)
}

/** "octubre 2026" · "2025" · "1/3/2026 al 15/4/2026" · "todo" */
fun nombrePeriodo(desde: LocalDate?, hasta: LocalDate?): String {
    if (desde == null || hasta == null) return "todo"
    if (esMesEntero(desde, hasta)) return "${nombreMes(desde.monthValue).lowercase()} ${desde.year}"
    if (esAnioEntero(desde, hasta)) return desde.year.toString()
    if (desde == hasta) return fechaCorta(desde)
    return "${fechaCorta(desde)} al ${fechaCorta(hasta)}"
}

/** "en octubre 2026" · "en 2025" · "en los 10 días anteriores" · "el día anterior" */
fun textoPeriodoAnterior(desde: LocalDate?, hasta: LocalDate?): String {
    val (d, h) = periodoAnterior(desde, hasta) ?: return ""
    if (esMesEntero(desde!!, hasta!!) || esAnioEntero(desde, hasta)) return "en " + nombrePeriodo(d, h)
    val dias = ChronoUnit.DAYS.between(d, h) + 1
    return if (dias == 1L) "el día anterior" else "en los $dias días anteriores"
}

/** "+12 %" · "−5 %" · "igual"; vacío si antes no hubo nada. */
fun textoVariacion(actual: Long, anterior: Long): String {
    if (anterior <= 0) return ""
    if (actual == anterior) return "igual"
    val pct = 100.0 * (actual - anterior).toDouble() / anterior.toDouble()
    val redondeado = redondearMitadArriba(Math.abs(pct)).toLong()
    if (redondeado == 0L) return "igual"
    return (if (pct > 0) "+" else "−") + "$redondeado %"
}

/** 1 si subió, -1 si bajó, 0 igual o sin comparación. */
fun signoVariacion(actual: Long, anterior: Long): Int {
    val t = textoVariacion(actual, anterior)
    if (t.isEmpty() || t == "igual") return 0
    return if (actual > anterior) 1 else -1
}

// ====================================================================== cuánto se puede gastar hoy

/** «Hoy podés gastar»: lo que se muestra de [Cuentas.gastoDiario]. */
data class TextosGastoDiario(
    val monto: String = "",         // "$ 8.500,00" (nunca negativo)
    val detalle: String = "",       // "Quedan $ 42.500,00 para 5 días" · "Desde mañana, $ 8.000,00 por día"
    val ayuda: String = "",         // de dónde sale la cuenta, un renglón por dato
    val signo: Int = 0,             // 1 se puede, -1 hoy o en el mes se gastó de más, 0 ni una ni otra
)

fun textosGastoDiario(g: GastoDiario): TextosGastoDiario {
    if (!g.hay) return TextosGastoDiario()
    val libre = g.libre
    val paraHoy = g.paraHoy
    val detalle: String
    val signo: Int
    if (libre + g.gastadoHoy <= 0) {                    // ya no quedaba nada antes de hoy
        detalle = when {
            !g.porPresupuesto -> "Ya gastaste lo que entró este mes"
            libre < 0 -> "Te pasaste del presupuesto por ${formatearPesos(-libre)}"
            else -> "Ya usaste todo el presupuesto"
        }
        signo = if (g.porPresupuesto && libre < 0) -1 else 0
    } else if (paraHoy > 0) {
        detalle = if (g.dias == 1) "Es el último día del mes" else "Quedan ${formatearPesos(libre)} para ${g.dias} días"
        signo = 1
    } else {                                            // lo de hoy ya se gastó
        val manana = if (libre > 0 && g.dias > 1) libre / (g.dias - 1) / 100 * 100 else 0L
        detalle = when {
            g.dias == 1 -> "Es el último día del mes"
            manana > 0 -> "Desde mañana, ${formatearPesos(manana)} por día"
            else -> "Ya no queda para el resto del mes"
        }
        signo = if (paraHoy < 0) -1 else 0
    }
    val a = mutableListOf<String>()
    a += (if (g.porPresupuesto) "Presupuestos del mes: " else "Entró este mes: ") + formatearPesos(g.total)
    a += (if (g.porPresupuesto) "Gastado en esas categorías: " else "Gastado este mes: ") + formatearPesos(g.gastado)
    if (g.fijosPendientes > 0) a += "Gastos fijos que faltan: ${formatearPesos(g.fijosPendientes)}"
    a += "Para cada día, contando hoy (${if (g.dias == 1) "queda 1" else "quedan ${g.dias}"}): ${formatearPesos(g.porDia)}"
    if (g.gastadoHoy > 0) a += "Hoy ya gastaste: ${formatearPesos(g.gastadoHoy)}"
    if (!g.porPresupuesto) a += "Si ponés presupuestos en Categorías, la cuenta sale de ellos."
    return TextosGastoDiario(formatearPesos(maxOf(0L, paraHoy)), detalle, a.joinToString("\n"), signo)
}

// ====================================================================== tu mes en cinco tarjetas

data class TarjetaMes(
    val titulo: String,             // "Lo que más subió"
    val valor: String,              // en grande: "Transporte" · "$ 120.000,00" · "Domingo 8"
    val signoValor: Int = 0,        // para pintarlo: 1 verde, -1 rojo, 0 color normal
    val color: Int = -1,            // color de la categoría (0 a 7), o -1 si la tarjeta no es de una
    val renglon: String = "",       // "$ 30.000,00 más que en octubre" (puede ir vacío)
    val signoRenglon: Int = 0,
    val detalle: String = "",       // "De $ 65.000,00 a $ 95.000,00 (+46 %)"
)

/** «Tu mes en cinco tarjetas»: lo que se muestra de [Cuentas.resumenMes]. */
data class TextosResumenMes(
    val titulo: String = "",        // "Tu noviembre en cinco tarjetas"; vacío si no hay resumen
    val mes: String = "",           // "Noviembre 2026"
    val tarjetas: List<TarjetaMes> = emptyList(),   // siempre cinco
)

/** Parte del total, en por ciento entero para abajo: «El 28 % de…» · «Menos del 1 % de…» */
private fun parteDe(parte: Long, total: Long): String {
    val pct = if (total > 0) parte * 100 / total else 0
    return if (pct > 0) "El $pct % de" else "Menos del 1 % de"
}

private fun tarjetaCambio(r: ResumenMes, c: CambioCategoria, subio: Boolean, mes: String, antes: String): TarjetaMes {
    val titulo = if (subio) "Lo que más subió" else "Lo que más bajó"
    if (!r.hayAntes) return TarjetaMes(titulo, "Sin comparación", detalle = "En $antes no hay gastos anotados")
    if (c.nombre.isEmpty())
        return TarjetaMes(titulo, "Nada", detalle = "No gastaste ${if (subio) "más" else "menos"} que en $antes en ninguna categoría")
    val detalle = when {
        c.antes <= 0 -> "En $antes no habías gastado en esto"
        c.ahora <= 0 -> "En $mes no gastaste en esto"
        else -> "De ${formatearPesos(c.antes)} a ${formatearPesos(c.ahora)}" +
            (if (signoVariacion(c.ahora, c.antes) != 0) " (${textoVariacion(c.ahora, c.antes)})" else "")
    }
    return TarjetaMes(titulo, c.nombre, color = c.color, detalle = detalle,
        renglon = "${formatearPesos(Math.abs(c.diferencia))} ${if (subio) "más" else "menos"} que en $antes",
        signoRenglon = if (subio) -1 else 1)                    // gastar más es malo (rojo)
}

fun textosResumenMes(r: ResumenMes): TextosResumenMes {
    val primero = r.mes
    val mayorFecha = r.mayorFecha
    val diaCaro = r.diaCaro
    if (!r.hay || primero == null || mayorFecha == null || diaCaro == null) return TextosResumenMes()
    val mes = nombreMes(primero.monthValue).lowercase()
    val antes = nombreMes(primero.minusMonths(1).monthValue).lowercase()
    val saldo = r.total.saldo
    return TextosResumenMes("Tu $mes en cinco tarjetas", "${nombreMes(primero.monthValue)} ${primero.year}", listOf(
        tarjetaCambio(r, r.subio, true, mes, antes),
        tarjetaCambio(r, r.bajo, false, mes, antes),
        TarjetaMes("El gasto más grande", formatearPesos(r.mayorMonto), -1, r.mayorColor,
            if (r.mayorDescripcion.isEmpty()) r.mayorCategoria else "${r.mayorCategoria}: ${r.mayorDescripcion}",
            detalle = "${nombreDia(mayorFecha)} ${mayorFecha.dayOfMonth} de $mes"),
        TarjetaMes("El día más caro", "${nombreDia(diaCaro)} ${diaCaro.dayOfMonth}",
            renglon = "${formatearPesos(r.diaTotal)} en ${r.diaGastos} ${if (r.diaGastos == 1) "gasto" else "gastos"}", signoRenglon = -1,
            detalle = "${parteDe(r.diaTotal, r.total.gastos)} lo que gastaste en el mes"),
        TarjetaMes("Lo que quedó", formatearPesosConSigno(saldo), if (saldo > 0) 1 else if (saldo < 0) -1 else 0,
            renglon = when {
                r.total.ingresos <= 0 -> "En $mes no hay ingresos anotados"
                saldo > 0 -> "${parteDe(saldo, r.total.ingresos)} lo que entró"
                saldo < 0 -> "Gastaste más de lo que entró"
                else -> "Gastaste justo lo que entró"
            },
            detalle = if (r.total.ingresos > 0) "Entraron ${formatearPesos(r.total.ingresos)} y gastaste ${formatearPesos(r.total.gastos)}"
                      else "Gastaste ${formatearPesos(r.total.gastos)}"),
    ))
}
