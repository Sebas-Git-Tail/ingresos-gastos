// Pesos, fechas y textos: lo mismo que nucleo/dinero.cpp de la PC (las pruebas comparan casos de las dos).
package ar.ingresosgastos.app.nucleo

import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import java.text.Normalizer
import java.time.DateTimeException
import java.time.LocalDate
import java.util.Locale

// ====================================================================== textos como Qt

/** QChar::isSpace: espacio, \t..\r, U+0085, U+00A0 y los separadores de Unicode. */
fun esEspacio(c: Char): Boolean = c == ' ' || c in '\t'..'\r' || c == '\u0085' || c == ' ' ||
    when (Character.getType(c).toByte()) {
        Character.SPACE_SEPARATOR, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> true
        else -> false
    }

/** QString::trimmed */
fun String.recortado(): String = trim(::esEspacio)

/** QString::simplified: sin espacios en las puntas y los del medio juntados en uno solo. */
fun String.simplificado(): String {
    val sb = StringBuilder(length)
    var espacio = false
    for (c in this) {
        if (esEspacio(c)) { espacio = sb.isNotEmpty(); continue }
        if (espacio) { sb.append(' '); espacio = false }
        sb.append(c)
    }
    return sb.toString()
}

/** Sin mayúsculas ni tildes: "Teléfono" -> "telefono". */
fun normalizar(texto: String): String {
    val d = Normalizer.normalize(texto, Normalizer.Form.NFD)
    val sb = StringBuilder(d.length)
    for (c in d) if (Character.getType(c).toByte() != Character.NON_SPACING_MARK) sb.append(c)
    return sb.toString().lowercase(Locale.ROOT)
}

/** Los primeros 32 caracteres del SHA-1 en hexadecimal (uuids que salen del contenido). */
fun hash32(s: String): String {
    val h = MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8))
    return h.joinToString("") { "%02x".format(it) }.take(32)
}

/** Redondeo «la mitad para arriba» sobre el valor exacto del double (std::lround, double-conversion de Qt). */
internal fun redondearMitadArriba(x: Double, decimales: Int = 0): BigDecimal =
    BigDecimal(x).setScale(decimales, RoundingMode.HALF_UP)

// ====================================================================== pesos

private fun agruparMiles(digitos: String): String {
    val sb = StringBuilder()
    for (i in digitos.indices) {
        if (i > 0 && (digitos.length - i) % 3 == 0) sb.append('.')
        sb.append(digitos[i])
    }
    return sb.toString()
}

/** |c| sin desbordar en el mínimo: (enteros, centavos). */
private fun partes(c: Long): Pair<String, String> {
    val a = if (c < 0) (-(c + 1)).toULong() + 1u else c.toULong()
    return (a / 100u).toString() to (a % 100u).toString().padStart(2, '0')
}

private fun sinSigno(c: Long): String {
    val (e, d) = partes(c)
    return agruparMiles(e) + "," + d
}

/** 123456 -> "$ 1.234,56" | -5000 -> "-$ 50,00" */
fun formatearPesos(c: Long): String = (if (c < 0) "-$ " else "$ ") + sinSigno(c)

/** 123456 -> "+$ 1.234,56" (0 -> "$ 0,00") */
fun formatearPesosConSigno(c: Long): String =
    if (c == 0L) formatearPesos(0) else (if (c < 0) "-$ " else "+$ ") + sinSigno(c)

/** Para ejes: "$ 0" · "$ 800" · "$ 15 mil" · "$ 1,5 M" */
fun formatearPesosCorto(c: Long): String {
    val signo = if (c < 0) "-" else ""
    val pesos = Math.abs(c.toDouble()) / 100.0
    fun conDecimal(v: Double): String {
        var s = redondearMitadArriba(v, 1).toPlainString()
        if (s.endsWith(".0")) s = s.dropLast(2)
        return s.replace('.', ',')
    }
    return when {
        pesos >= 1e9 -> signo + "$ " + conDecimal(pesos / 1e9) + " mil M"
        pesos >= 1e6 -> signo + "$ " + conDecimal(pesos / 1e6) + " M"
        pesos >= 1e4 -> signo + "$ " + conDecimal(pesos / 1e3) + " mil"
        else -> signo + "$ " + agruparMiles((pesos + 0.5).toLong().toString())
    }
}

/** Para CSV: "1234,56" (sin $ ni separador de miles) */
fun formatearNumero(c: Long): String {
    val (e, d) = partes(c)
    return (if (c < 0) "-" else "") + e + "," + d
}

private val SOLO_MILES = Regex("""^[0-9]{1,3}(\.[0-9]{3})+$""")
private val DIGITOS = Regex("""^[0-9]*$""")

/**
 * "1234" · "1.234" · "1.234,56" · "1234,5" · "$ 1.234,56" · "1234.56" -> centavos; null si no se entiende.
 * conSigno: acepta un "-" adelante (para importar); si no, un negativo es inválido.
 */
fun parsearPesos(texto: String, conSigno: Boolean = false): Long? {
    var t = texto.replace("$", "").replace(" ", "").replace(" ", "").recortado()
    var negativo = false
    if (t.startsWith('-') || t.startsWith('−')) {
        if (!conSigno) return null
        negativo = true
        t = t.substring(1).replace("$", "")
    } else if (t.startsWith('+')) {
        t = t.substring(1)
    }
    if (t.isEmpty()) return null

    var entera = t
    var decimal = ""
    if (t.contains(',') && t.contains('.')) {
        if (t.lastIndexOf(',') < t.lastIndexOf('.')) return null      // "1,234.56": no es formato argentino
        t = t.replace(".", "")
        entera = t.substringBefore(',')
        decimal = t.substringAfter(',')
    } else if (t.contains(',')) {
        entera = t.substringBefore(',')
        decimal = t.substringAfter(',')
    } else if (SOLO_MILES.matches(t)) {
        entera = t.replace(".", "")
    } else if (t.count { it == '.' } == 1) {
        entera = t.substringBefore('.')
        decimal = t.substringAfter('.')
    }
    if (!DIGITOS.matches(entera) || !DIGITOS.matches(decimal)) return null
    if (entera.isEmpty() && decimal.isEmpty()) return null
    if (decimal.length > 2) return null
    if (entera.length > 15) return null
    val valor = (entera.toLongOrNull() ?: 0L) * 100 + (if (decimal.isEmpty()) 0L else decimal.padEnd(2, '0').toLong())
    return if (negativo) -valor else valor
}

// ====================================================================== fechas

val NOMBRES_MESES = listOf("Enero", "Febrero", "Marzo", "Abril", "Mayo", "Junio", "Julio",
    "Agosto", "Septiembre", "Octubre", "Noviembre", "Diciembre")

fun nombreMes(mes: Int): String = if (mes in 1..12) NOMBRES_MESES[mes - 1] else ""
fun nombreMesCorto(mes: Int): String = nombreMes(mes).take(3)

private val NOMBRES_DIAS = listOf("Lunes", "Martes", "Miércoles", "Jueves", "Viernes", "Sábado", "Domingo")

fun nombreDia(fecha: LocalDate): String = NOMBRES_DIAS[fecha.dayOfWeek.value - 1]

private fun fechaValida(a: Int, m: Int, d: Int): LocalDate? =
    try { LocalDate.of(a, m, d) } catch (_: DateTimeException) { null }

private val FECHA_BARRA = Regex("""^([0-9]{1,2})/([0-9]{1,2})/([0-9]{1,4})$""")
private val FECHA_ISO = Regex("""^([0-9]{1,4})-([0-9]{2})-([0-9]{2})$""")
private val FECHA_GUION = Regex("""^([0-9]{1,2})-([0-9]{1,2})-([0-9]{1,4})$""")
private val FECHA_CORTA = Regex("""^([0-9]{1,2})/([0-9]{1,2})/([0-9]{2})$""")

/**
 * dd/MM/yyyy · d/M/yyyy · yyyy-MM-dd · dd-MM-yyyy · d-M-yyyy · dd/MM/yy · d/M/yy (en ese orden, como la PC).
 * Con 4 cifras de año, uno menor que 1000 no vale; con 2 cifras es del 2000 en adelante.
 */
fun parsearFecha(texto: String): LocalDate? {
    val t = texto.recortado()
    FECHA_BARRA.matchEntire(t)?.let { m ->
        val (d, me, a) = m.destructured
        if (a.toInt() >= 1000) fechaValida(a.toInt(), me.toInt(), d.toInt())?.let { return it }
    }
    FECHA_ISO.matchEntire(t)?.let { m ->
        val (a, me, d) = m.destructured
        if (a.toInt() >= 1000) fechaValida(a.toInt(), me.toInt(), d.toInt())?.let { return it }
    }
    FECHA_GUION.matchEntire(t)?.let { m ->
        val (d, me, a) = m.destructured
        if (a.toInt() >= 1000) fechaValida(a.toInt(), me.toInt(), d.toInt())?.let { return it }
    }
    FECHA_CORTA.matchEntire(t)?.let { m ->
        val (d, me, a) = m.destructured
        // Qt la lee como 19xx (y la valida en ese año) y después le suma 100 años
        fechaValida(1900 + a.toInt(), me.toInt(), d.toInt())?.let { return it.plusYears(100) }
    }
    return null
}

/** "AAAA-MM-DD" -> fecha (null si no es válida). */
fun fechaIso(s: String): LocalDate? = try { if (s.isEmpty()) null else LocalDate.parse(s) } catch (_: Exception) { null }

/** 1/3/2026 (sin ceros adelante). */
fun fechaCorta(d: LocalDate) = "${d.dayOfMonth}/${d.monthValue}/${d.year}"

/** 01/03/2026 */
fun fechaDdMmAaaa(d: LocalDate) = "%02d/%02d/%04d".format(d.dayOfMonth, d.monthValue, d.year)
