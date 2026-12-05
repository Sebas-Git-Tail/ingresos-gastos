// Exportar e importar movimientos en CSV: lo mismo que nucleo/csv.cpp de la PC.
//
// Se exporta con «;», montos con coma decimal y fechas dd/mm/aaaa (como Excel y LibreOffice en español):
//   Fecha;Tipo;Categoría;Monto;Descripción;Cuenta
// Al importar se aceptan también «,» o tabulación, columnas en otro orden y con otros nombres. Si no hay
// columna Tipo, un monto negativo es un gasto. También se lee el reporte de ExpenLess (Android).
package ar.ingresosgastos.app.nucleo

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

private enum class Col { Fecha, Tipo, Categoria, Monto, Descripcion, Cuenta, Ninguna }

private fun columnaDeTitulo(titulo: String): Col {
    val t = normalizar(titulo).simplificado()
    return when {
        t.startsWith("fecha") || t == "dia" || t == "date" -> Col.Fecha
        t.startsWith("tipo") || t == "movimiento" || t == "type" -> Col.Tipo
        t.startsWith("categ") || t.startsWith("rubro") -> Col.Categoria
        t.startsWith("monto") || t.startsWith("importe") || t.startsWith("valor") || t.startsWith("cantidad") || t == "amount" -> Col.Monto
        t.startsWith("descrip") || t.startsWith("detalle") || t.startsWith("concepto") || t.startsWith("nota") ||
            t.startsWith("comentario") || t == "note" -> Col.Descripcion
        t == "cuenta" || t == "account" || t.startsWith("billetera") -> Col.Cuenta
        else -> Col.Ninguna
    }
}

private fun tipoDesdeTexto(texto: String): Tipo? {
    val t = normalizar(texto).recortado()
    if (t.startsWith("ingreso") || t == "i" || t == "entrada" || t == "+" || t == "income") return Tipo.Ingreso
    if (t.startsWith("gasto") || t.startsWith("egreso") || t == "g" || t == "e" || t == "salida" || t == "-" || t == "expense")
        return Tipo.Gasto
    return null
}

private fun campo(s: String): String {
    if (!s.contains(';') && !s.contains('"') && !s.contains('\n') && !s.contains('\r')) return s
    return "\"" + s.replace("\"", "\"\"") + "\""
}

/** El separador es el que más aparece en la primera línea (fuera de comillas). */
private fun detectarSeparador(texto: String): Char {
    val primera = texto.substringBefore('\n')
    var puntoYComa = 0
    var coma = 0
    var tab = 0
    var comillas = false
    for (c in primera) {
        when {
            c == '"' -> comillas = !comillas
            !comillas && c == ';' -> puntoYComa++
            !comillas && c == ',' -> coma++
            !comillas && c == '\t' -> tab++
        }
    }
    if (tab > puntoYComa && tab > coma) return '\t'
    if (coma > puntoYComa) return ','
    return ';'
}

// ---------------------------------------------------------------- ExpenLess!
// Títulos en inglés y SIN comillas: una descripción con comas deja columnas de más y una con Enter sigue en
// las líneas siguientes. Las columnas de antes del nombre y las de después de la descripción son fijas.

private fun esReporteExpenless(primeraLinea: String): Boolean {
    val t = normalizar(primeraLinea)
    return t.contains("transaction date") && t.contains("expense or income") && t.contains("transaction name") &&
        t.contains("transaction description")
}

private val NUMERO_C = Regex("""^[+-]?([0-9]+\.?[0-9]*|\.[0-9]+)([eE][+-]?[0-9]+)?$""")

/** QLocale::c().toDouble */
private fun numeroC(texto: String): Double? = if (NUMERO_C.matches(texto)) texto.toDoubleOrNull() else null

private fun leerExpenless(texto: String): LecturaCsv {
    val res = LecturaCsv()
    val lineas = texto.split('\n')
    val titulos = lineas.first().split(',').map { normalizar(it).simplificado() }
    val iNombre = titulos.indexOf("transaction name")
    val iDesc = titulos.indexOf("transaction description")
    val iFecha = titulos.indexOf("transaction date")
    val iTipo = titulos.indexOf("expense or income")
    val iMonto = titulos.indexOf("amount")
    val iCat = titulos.indexOf("category name")
    val iSub = titulos.indexOf("subcategory name")
    val iMoneda = titulos.indexOf("currency symbol")
    if (iDesc != iNombre + 1 || iFecha < 0 || iFecha >= iNombre || iTipo <= iDesc || iMonto <= iDesc || iCat <= iDesc) {
        res.error = "Parece un reporte de ExpenLess, pero sus columnas no son las esperadas."
        return res
    }
    val antes = iNombre
    val despues = titulos.size - iDesc - 1
    fun deAtras(p: List<String>, indice: Int): String =
        if (indice < 0) "" else p.getOrElse(p.size - (titulos.size - indice)) { "" }.recortado()

    // 1) Juntar las líneas de cada movimiento: uno nuevo empieza con «número,cuenta,fecha,...»
    class Registro(val linea: Int, var texto: String)
    val registros = mutableListOf<Registro>()
    for (i in 1 until lineas.size) {
        var l = lineas[i]
        if (l.endsWith('\r')) l = l.dropLast(1)
        val p = l.split(',')
        val numero = p.first().recortado().toLongOrNull() != null
        if (numero && p.size > iFecha && parsearFecha(p[iFecha]) != null) {
            registros += Registro(i + 1, l)
        } else if (registros.isNotEmpty()) {
            registros.last().texto += "\n" + l
        } else if (l.recortado().isNotEmpty()) {
            res.avisos += "Línea ${i + 1}: no se entiende, no se importó."
        }
    }

    // 2) Leer cada movimiento
    for (r in registros) {
        val p = r.texto.split(',')
        if (p.size < antes + despues) {
            res.avisos += "Línea ${r.linea}: faltan columnas, no se importó."
            continue
        }
        val fila = FilaImportada(linea = r.linea, fecha = parsearFecha(p[iFecha]))

        val moneda = deAtras(p, iMoneda)
        if (iMoneda >= 0 && moneda.isNotEmpty() && moneda != "$") {
            res.avisos += "Línea ${r.linea}: está en $moneda, no en pesos; no se importó."
            continue
        }
        val tipo = deAtras(p, iTipo)
        fila.tipo = when (tipo) {
            "1" -> Tipo.Ingreso
            "-1" -> Tipo.Gasto
            else -> {
                res.avisos += "Línea ${r.linea}: tipo «$tipo» no es ingreso (1) ni gasto (-1), no se importó."
                continue
            }
        }
        val textoMonto = deAtras(p, iMonto)
        val valor = numeroC(textoMonto)
        val centavos = valor?.takeIf { it.isFinite() && Math.abs(it) < 1e13 }?.let { redondearMitadArriba(Math.abs(it) * 100).toLong() }
        if (centavos == null || centavos == 0L) {
            res.avisos += "Línea ${r.linea}: monto no válido «$textoMonto», no se importó."
            continue
        }
        fila.monto = centavos

        fila.categoria = deAtras(p, iCat).simplificado()
        if (normalizar(fila.categoria) == "sin categoria") fila.categoria = ""

        val medio = (antes until p.size - despues).map { p[it].simplificado() }
        val n = medio.size
        var nota = if (n % 2 == 0 && medio.subList(0, n / 2) == medio.subList(n / 2, n)) medio.subList(0, n / 2).joinToString(", ")
        else medio.joinToString(", ")
        nota = nota.recortado()
        if (nota == ",") nota = ""

        val sub = deAtras(p, iSub).simplificado()
        val subNorm = normalizar(sub)
        val catNorm = normalizar(fila.categoria)
        val subInutil = sub.isEmpty() || subNorm == catNorm || subNorm == "$catNorm general" || subNorm == "sin categoria" ||
            subNorm == "general"
        fila.descripcion = if (!subInutil) (if (nota.isEmpty()) sub else "$sub — $nota") else nota

        res.filas += fila
    }
    if (registros.isEmpty()) {
        res.error = "El reporte de ExpenLess no tiene movimientos."
        return res
    }
    res.ok = true
    return res
}

// ---------------------------------------------------------------- exportar / importar

fun movimientosACsv(movimientos: List<Movimiento>): String {
    val sb = StringBuilder("Fecha;Tipo;Categoría;Monto;Descripción;Cuenta\r\n")
    for (m in movimientos) {
        sb.append(listOf(m.fecha?.let(::fechaDdMmAaaa) ?: "", m.tipo.texto, campo(m.categoria), formatearNumero(m.monto),
            campo(m.descripcion), campo(m.cuenta)).joinToString(";")).append("\r\n")
    }
    return sb.toString()
}

/** UTF-8 con BOM (para que Excel respete las tildes). */
fun csvParaGuardar(csv: String): ByteArray = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + csv.toByteArray(Charsets.UTF_8)

/** UTF-8 o, si no lo es, Windows-1252 (Excel en Windows). */
fun decodificarArchivo(datos: ByteArray): String {
    var d = datos
    if (d.size >= 3 && d[0] == 0xEF.toByte() && d[1] == 0xBB.toByte() && d[2] == 0xBF.toByte()) d = d.copyOfRange(3, d.size)
    try {
        return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(d)).toString()
    } catch (_: CharacterCodingException) {
    }
    return try { String(d, Charset.forName("windows-1252")) } catch (_: Exception) { String(d, Charsets.ISO_8859_1) }
}

fun partirCsv(texto: String, separador: Char): List<List<String>> {
    val filas = mutableListOf<List<String>>()
    var fila = mutableListOf<String>()
    val actual = StringBuilder()
    var comillas = false
    var inicio = true
    val n = texto.length
    var i = 0
    while (i < n) {
        val c = texto[i]
        if (comillas) {
            if (c == '"') {
                if (i + 1 < n && texto[i + 1] == '"') { actual.append('"'); i++ } else comillas = false
            } else actual.append(c)
            i++
            continue
        }
        if (c == '"' && inicio) {
            comillas = true
            inicio = false
        } else if (c == separador) {
            fila += actual.toString(); actual.clear(); inicio = true
        } else if (c == '\n' || c == '\r') {
            if (c == '\r' && i + 1 < n && texto[i + 1] == '\n') i++
            fila += actual.toString()
            filas += fila
            fila = mutableListOf()
            actual.clear()
            inicio = true
        } else {
            actual.append(c)
            inicio = false
        }
        i++
    }
    if (actual.isNotEmpty() || fila.isNotEmpty()) {
        fila += actual.toString()
        filas += fila
    }
    return filas
}

fun leerCsv(texto: String): LecturaCsv {
    val res = LecturaCsv()
    val t = texto.removePrefix("﻿")
    if (esReporteExpenless(t.substringBefore('\n'))) return leerExpenless(t)
    val filas = partirCsv(t, detectarSeparador(t))
    if (filas.isEmpty()) {
        res.error = "El archivo está vacío."
        return res
    }
    val columnas = filas.first().map(::columnaDeTitulo)
    val hayTipo = Col.Tipo in columnas
    if (Col.Fecha !in columnas || Col.Monto !in columnas) {
        res.error = "No encontré las columnas «Fecha» y «Monto» en la primera línea del archivo."
        return res
    }
    for (i in 1 until filas.size) {
        val f = filas[i]
        if (f.joinToString("").recortado().isEmpty()) continue
        val linea = i + 1
        var textoFecha = ""
        var textoTipo = ""
        var textoMonto = ""
        val fila = FilaImportada(linea = linea)
        for (j in 0 until minOf(f.size, columnas.size)) {
            val v = f[j].recortado()
            when (columnas[j]) {
                Col.Fecha -> textoFecha = v
                Col.Tipo -> textoTipo = v
                Col.Categoria -> fila.categoria = v
                Col.Monto -> textoMonto = v
                Col.Descripcion -> fila.descripcion = v
                Col.Cuenta -> fila.cuenta = v
                Col.Ninguna -> {}
            }
        }
        fila.fecha = parsearFecha(textoFecha)
        if (fila.fecha == null) {
            res.avisos += "Línea $linea: fecha no válida «$textoFecha», no se importó."
            continue
        }
        val monto = parsearPesos(textoMonto, true)
        if (monto == null || monto == 0L) {
            res.avisos += "Línea $linea: monto no válido «$textoMonto», no se importó."
            continue
        }
        if (hayTipo) {
            fila.tipo = tipoDesdeTexto(textoTipo) ?: run {
                res.avisos += "Línea $linea: tipo «$textoTipo» no es Ingreso ni Gasto, no se importó."
                null
            } ?: continue
        } else {
            fila.tipo = if (monto < 0) Tipo.Gasto else Tipo.Ingreso
        }
        fila.monto = if (monto < 0) -monto else monto
        res.filas += fila
    }
    res.ok = true
    return res
}
