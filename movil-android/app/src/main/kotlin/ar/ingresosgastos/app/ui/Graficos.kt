// Los gráficos con Canvas, con las mismas cuentas que nucleo/dibujo.cpp de la PC: barras de ingresos y gastos por
// mes (o por año) y tortas por categoría (7 porciones + «Otros»). Tocar una barra o una porción la señala.
package ar.ingresosgastos.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ar.ingresosgastos.app.DatosBarras
import ar.ingresosgastos.app.nucleo.TotalCategoria
import ar.ingresosgastos.app.nucleo.TotalPeriodo
import ar.ingresosgastos.app.nucleo.formatearPesos
import ar.ingresosgastos.app.nucleo.formatearPesosConSigno
import ar.ingresosgastos.app.nucleo.formatearPesosCorto
import com.sebastian.comun.ui.colores
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

// La paleta categórica (8 colores, en orden fijo) en su versión clara u oscura. Ingresos = 0 (azul), gastos = 1 (naranja).
private val SERIE_CLARO = listOf(0xFF2A78D6, 0xFFEB6834, 0xFF1BAF7A, 0xFFEDA100, 0xFFE87BA4, 0xFF008300, 0xFF6250D6, 0xFFE34948)
private val SERIE_OSCURO = listOf(0xFF3987E5, 0xFFD95926, 0xFF199E70, 0xFFC98500, 0xFFD55181, 0xFF008300, 0xFF9085E9, 0xFFE66767)
private val GRIS = Color(0xFF898781)

/** El color de una categoría (posición en la paleta); -1 = gris (transferencias, «Otros»). */
@Composable
fun colorSerie(i: Int): Color = if (i < 0) GRIS else Color((if (colores.oscuro) SERIE_OSCURO else SERIE_CLARO)[i.coerceIn(0, 7)])

/** Los 8 colores para elegir el de una categoría. */
@Composable
fun paleta(): List<Color> = (if (colores.oscuro) SERIE_OSCURO else SERIE_CLARO).map { Color(it) }

/** TemaGrafico::crear */
private class TemaGrafico(val oscuro: Boolean) {
    val serie = (if (oscuro) SERIE_OSCURO else SERIE_CLARO).map { Color(it) }
    val superficie = Color(if (oscuro) 0xFF1A1A19 else 0xFFFCFCFB)
    val tintaPrimaria = Color(if (oscuro) 0xFFF0EFEC else 0xFF0B0B0B)
    val tintaSecundaria = Color(if (oscuro) 0xFFC3C2B7 else 0xFF52514E)
    val grilla = Color(if (oscuro) 0xFF2C2C2A else 0xFFE1E0D9)
    val base = Color(if (oscuro) 0xFF383835 else 0xFFC3C2B7)
    val tintaApagada = GRIS
    val otros = GRIS
}

/** Escala "linda" del eje (0, 5 mil, 10 mil...). */
fun marcasLindas(maximo: Double, cantidadAprox: Int = 4): List<Double> {
    if (maximo <= 0) return listOf(0.0)
    val crudo = maximo / cantidadAprox
    val potencia = 10.0.pow(floor(log10(crudo)))
    var paso = potencia
    for (m in listOf(1.0, 2.0, 2.5, 5.0, 10.0)) if (m * potencia >= crudo) { paso = m * potencia; break }
    val marcas = mutableListOf<Double>()
    var v = 0.0
    while (v < maximo + paso * 0.999) { marcas += v; v += paso }
    return marcas
}

/** Textos medidos para el Canvas (como QFontMetricsF): las letras de los gráficos son relativas a una base. */
private class Letras(val medidor: TextMeasurer, base: TextUnit) {
    val titulo = TextStyle(fontSize = base * 1.1f, fontWeight = FontWeight.Bold)
    val chica = TextStyle(fontSize = base * 0.9f)
    val normal = TextStyle(fontSize = base)
    fun medir(t: String, s: TextStyle): TextLayoutResult = medidor.measure(t, s)
    fun ancho(t: String, s: TextStyle) = medir(t, s).size.width.toFloat()
    fun alto(s: TextStyle) = medir("Ág", s).size.height.toFloat()
    /** Cortado con «…» si no entra en [ancho]. */
    fun cortado(t: String, s: TextStyle, ancho: Float): TextLayoutResult =
        medidor.measure(AnnotatedString(t), s, overflow = TextOverflow.Ellipsis, maxLines = 1, softWrap = false,
            constraints = Constraints(maxWidth = max(0, ancho.toInt())))
}

private fun DrawScope.texto(l: TextLayoutResult, color: Color, x: Float, y: Float) = drawText(l, color, Offset(x, y))

private fun DrawScope.fondo(t: TemaGrafico, d: Float) {
    drawRoundRect(t.superficie, Offset(0.5f, 0.5f), Size(size.width - 1, size.height - 1), CornerRadius(8 * d))
}

/** Cuadradito de color de la leyenda. */
private fun DrawScope.muestra(x: Float, y: Float, lado: Float, color: Color, d: Float) =
    drawRoundRect(color, Offset(x, y), Size(lado, lado), CornerRadius(2 * d))

private fun porcentaje(v: Double) = BigDecimal(v).setScale(1, RoundingMode.HALF_UP).toPlainString().replace('.', ',') + " %"

// ====================================================================== barras

private class GeoBarras(val datos: DatosBarras, val ancho: Float, val alto: Float, val l: Letras, val d: Float) {
    val margen = 14 * d
    val n = datos.etiquetas.size
    fun ingreso(i: Int) = datos.ingresos.getOrElse(i) { 0L }
    fun gasto(i: Int) = datos.gastos.getOrElse(i) { 0L }
    val maximo: Long = (0 until n).maxOfOrNull { max(ingreso(it), gasto(it)) }?.coerceAtLeast(0) ?: 0L
    val marcas = marcasLindas(maximo / 100.0)

    val area: Rect by lazy {
        var anchoEje = 0f
        for (v in marcas) anchoEje = max(anchoEje, l.ancho(formatearPesosCorto((v * 100).roundToLong()), l.chica))
        val arriba = margen + l.alto(l.titulo) + 14 * d + l.alto(l.chica) / 2
        val abajo = margen + l.alto(l.chica) + 6 * d
        Rect(margen + anchoEje + 8 * d, arriba, ancho - margen, alto - abajo)
    }

    fun rectBarra(g: Int, esIngreso: Boolean): Rect? {
        if (n == 0 || maximo <= 0 || g < 0 || g >= n) return null
        val a = area
        val tope = marcas.last() * 100.0                     // el eje llega a la última marca
        val anchoGrupo = a.width / n
        val anchoBarra = max(2 * d, min(24 * d, (anchoGrupo - 8 * d - 2 * d) / 2))
        val x0 = a.left + g * anchoGrupo + (anchoGrupo - (2 * anchoBarra + 2 * d)) / 2
        val valor = if (esIngreso) ingreso(g) else gasto(g)
        val h = (a.height * valor / tope).toFloat()
        val x = if (esIngreso) x0 else x0 + anchoBarra + 2 * d
        return Rect(x, a.bottom - h, x + anchoBarra, a.bottom)
    }

    /** Toda la columna del período (incluidas las etiquetas) cuenta: es más fácil apuntarle que a una barra finita. */
    fun grupoEn(p: Offset): Int {
        if (n == 0 || maximo <= 0) return -1
        val a = area
        if (p.x < a.left || p.x > a.right || p.y < a.top || p.y > alto) return -1
        return ((p.x - a.left) / (a.width / n)).toInt().coerceIn(0, n - 1)
    }
}

/** Barra con la punta redondeada y la base recta, apoyada en la línea de base. */
private fun barra(r: Rect, d: Float): Path {
    val rad = minOf(4 * d, r.height, r.width / 2)
    return Path().apply {
        moveTo(r.left, r.bottom)
        lineTo(r.left, r.top + rad)
        quadraticTo(r.left, r.top, r.left + rad, r.top)
        lineTo(r.right - rad, r.top)
        quadraticTo(r.right, r.top, r.right, r.top + rad)
        lineTo(r.right, r.bottom)
        close()
    }
}

/** "Octubre 2026 · Ingresos $ … · Gastos $ … · Saldo +$ …" del período señalado. */
fun detalleBarra(datos: DatosBarras, i: Int): String {
    if (i < 0 || i >= datos.etiquetas.size) return ""
    val t = TotalPeriodo(datos.ingresos.getOrElse(i) { 0 }, datos.gastos.getOrElse(i) { 0 })
    return "${datos.detalles.getOrElse(i) { datos.etiquetas[i] }} · Ingresos ${formatearPesos(t.ingresos)} · " +
        "Gastos ${formatearPesos(t.gastos)} · Saldo ${formatearPesosConSigno(t.saldo)}"
}

@Composable
fun GraficoBarras(datos: DatosBarras, resaltado: Int, alTocar: (Int) -> Unit, modifier: Modifier = Modifier) {
    val l = Letras(rememberTextMeasurer(), 12.sp)
    val t = TemaGrafico(colores.oscuro)
    val d = LocalDensity.current.density
    Canvas(modifier.pointerInput(datos) {
        detectTapGestures { p ->
            val g = GeoBarras(datos, size.width.toFloat(), size.height.toFloat(), l, d).grupoEn(p)
            if (g >= 0) alTocar(g)
        }
    }) {
        val geo = GeoBarras(datos, size.width, size.height, l, d)
        val m = geo.margen
        fondo(t, d)

        // Título y leyenda (la leyenda siempre está: son dos series)
        val nombres = listOf("Ingresos", "Gastos")
        val anchoLeyenda = l.ancho(nombres[0], l.normal) + l.ancho(nombres[1], l.normal) + 2 * 16 * d + 14 * d
        val tit = l.cortado(datos.titulo, l.titulo, size.width - 2 * m - anchoLeyenda - 12 * d)
        texto(tit, t.tintaPrimaria, m, m)
        val linea = m + tit.firstBaseline
        var x = size.width - m
        for (i in 1 downTo 0) {
            val nom = l.medir(nombres[i], l.normal)
            x -= nom.size.width
            texto(nom, t.tintaSecundaria, x, linea - nom.firstBaseline)
            x -= 16 * d
            muestra(x, linea - 10 * d, 10 * d, t.serie[i], d)
            x -= 14 * d
        }

        if (geo.n == 0 || geo.maximo <= 0) {
            val v = l.medir(datos.vacio, l.normal)
            val altoTit = l.alto(l.titulo)
            texto(v, t.tintaApagada, (size.width - v.size.width) / 2, altoTit + (size.height - altoTit - v.size.height) / 2)
            return@Canvas
        }

        val a = geo.area
        val tope = geo.marcas.last()
        val anchoGrupo = a.width / geo.n

        // Período señalado: una franja suave detrás
        if (resaltado in 0 until geo.n)
            drawRoundRect(t.grilla.copy(alpha = (if (t.oscuro) 200 else 140) / 255f),
                Offset(a.left + resaltado * anchoGrupo + 2 * d, a.top - 6 * d), Size(anchoGrupo - 4 * d, a.height + 6 * d),
                CornerRadius(4 * d))

        // Grilla (finita y discreta) con los montos a la izquierda
        for (v in geo.marcas) {
            val y = Math.round(a.bottom - a.height * v / tope).toFloat() + 0.5f
            drawLine(if (v == 0.0) t.base else t.grilla, Offset(a.left, y), Offset(a.right, y), strokeWidth = d)
            val e = l.medir(formatearPesosCorto((v * 100).roundToLong()), l.chica)
            texto(e, t.tintaApagada, a.left - 8 * d - e.size.width, y - e.size.height / 2)
        }

        // Barras
        for (i in 0 until geo.n) for (esIngreso in listOf(true, false)) {
            val r = geo.rectBarra(i, esIngreso) ?: continue
            if (r.height <= 0) continue
            drawPath(barra(r, d), t.serie[if (esIngreso) 0 else 1])
        }

        // Etiquetas de abajo (la del período elegido, en negrita)
        for (i in 0 until geo.n) {
            val marcado = i == datos.marcado
            val e = l.medir(datos.etiquetas[i], if (marcado) l.chica.copy(fontWeight = FontWeight.Bold) else l.chica)
            texto(e, if (marcado) t.tintaPrimaria else t.tintaApagada, a.left + i * anchoGrupo + (anchoGrupo - e.size.width) / 2,
                a.bottom + 4 * d)
        }
    }
}

// ====================================================================== torta

/** color: posición en la paleta; -1 = «Otros» (gris), que agrupa las categorías de [incluye]. */
data class Porcion(val nombre: String, val color: Int, val total: Long, val incluye: List<String> = emptyList())

private const val MAX_PORCIONES = 8         // 7 categorías + «Otros»

/** Las porciones de la torta (DibujoTorta::setDatos). */
fun porcionesDe(totales: List<TotalCategoria>): List<Porcion> {
    val lista = totales.filter { it.total > 0 }.sortedByDescending { it.total }      // sortedBy es estable
    // Se muestran las 7 más grandes (8 si son justo 8); el resto va a «Otros» (gris).
    val directas = lista.take(if (lista.size == MAX_PORCIONES) MAX_PORCIONES else MAX_PORCIONES - 1)
    val resto = lista.drop(directas.size)
    // Colores: cada una con el suyo; si dos de las que se muestran tienen el mismo (hay más categorías
    // que colores), la más chica toma, solo en este gráfico, un color de la paleta que nadie use.
    val colores = IntArray(directas.size)
    val usados = mutableSetOf<Int>()
    val repetidas = mutableListOf<Int>()
    directas.forEachIndexed { i, tc ->
        val c = tc.color.coerceIn(0, 7)
        if (c in usados) repetidas += i else { colores[i] = c; usados += c }
    }
    for (i in repetidas) {
        var libre = 0
        while (libre in usados) libre++
        colores[i] = libre
        usados += libre
    }
    val porciones = directas.mapIndexed { i, tc -> Porcion(tc.nombre, colores[i], tc.total) }.toMutableList()
    if (resto.isNotEmpty()) porciones += Porcion("Otros", -1, resto.sumOf { it.total }, resto.map { it.nombre })
    return porciones
}

private fun totalDe(p: List<Porcion>) = p.sumOf { it.total }

private fun textoPorcentaje(p: List<Porcion>, i: Int): String {
    val t = totalDe(p)
    if (t <= 0 || i < 0 || i >= p.size) return ""
    return porcentaje(100.0 * p[i].total.toDouble() / t.toDouble())
}

/** "Comida: $ 12.000,00 (42,3 %)" (y en «Otros», qué agrupa). */
fun detallePorcion(p: List<Porcion>, i: Int): String {
    if (i < 0 || i >= p.size) return ""
    var t = "${p[i].nombre}: ${formatearPesos(p[i].total)} (${textoPorcentaje(p, i)})"
    if (p[i].incluye.isNotEmpty()) t += " — " + p[i].incluye.joinToString(", ")
    return t
}

private class GeoTorta(val p: List<Porcion>, val ancho: Float, val alto: Float, val l: Letras, val d: Float) {
    val margen = 14 * d
    val vertical = ancho < 520 * d                      // más angosto: leyenda debajo
    val arriba = margen + l.alto(l.titulo) + l.alto(l.normal) + 12 * d
    val altoRenglon = l.alto(l.normal) + (if (vertical) 14 else 8) * d   // en el celular, renglones cómodos para el dedo

    val torta: Rect get() {
        if (vertical) {
            val lado = max(40 * d, min(200 * d, ancho - 2 * margen))
            return Rect(Offset((ancho - lado) / 2, arriba), Size(lado, lado))
        }
        val a = alto - arriba - margen
        val lado = max(40 * d, min(a, ancho * 0.42f))
        return Rect(Offset(margen, arriba + (a - lado) / 2), Size(lado, lado))
    }

    val leyenda: Rect get() {
        val t = torta
        if (vertical) return Rect(margen + 4 * d, t.bottom + 14 * d, ancho - margen - 4 * d, t.bottom + 14 * d + altoRenglon * p.size)
        return Rect(t.right + 20 * d, t.top, ancho - margen, t.bottom)
    }

    fun renglon(i: Int): Rect {
        val ly = leyenda
        val total = altoRenglon * p.size
        val y0 = ly.top + max(0f, (ly.height - total) / 2)
        return Rect(ly.left, y0 + i * altoRenglon, ly.right, y0 + (i + 1) * altoRenglon)
    }

    /** Para la versión vertical: cuánto alto ocupa todo. */
    fun altoNecesario(): Float {
        if (!vertical) return 240 * d
        if (p.isEmpty()) return arriba + 70 * d
        return leyenda.bottom + margen
    }

    /** Sobre la torta o sobre su renglón de la leyenda. */
    fun porcionEn(pos: Offset): Int {
        if (p.isEmpty()) return -1
        for (i in p.indices) if (renglon(i).contains(pos)) return i
        val r = torta
        val dx = pos.x - r.center.x
        val dy = r.center.y - pos.y
        if (hypot(dx, dy) > r.width / 2) return -1
        // ángulo desde las 12, en el sentido de las agujas del reloj (así se dibujan las porciones)
        var grados = Math.toDegrees(atan2(dx.toDouble(), dy.toDouble()))
        if (grados < 0) grados += 360
        val t = totalDe(p).toDouble()
        var acumulado = 0.0
        for (i in p.indices) {
            acumulado += 360.0 * p[i].total / t
            if (grados <= acumulado + 1e-9) return i
        }
        return p.size - 1
    }
}

@Composable
fun GraficoTorta(titulo: String, vacio: String, porciones: List<Porcion>, resaltada: Int, alTocar: (Int) -> Unit,
                 modifier: Modifier = Modifier) {
    val l = Letras(rememberTextMeasurer(), 13.sp)
    val t = TemaGrafico(colores.oscuro)
    val densidad = LocalDensity.current
    val d = densidad.density
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val anchoPx = constraints.maxWidth.toFloat()
        val altoPx = remember(porciones, anchoPx, d) { GeoTorta(porciones, anchoPx, 1000 * d, l, d).altoNecesario() }
        Canvas(Modifier.fillMaxWidth().height(with(densidad) { altoPx.toDp() }).pointerInput(porciones) {
            detectTapGestures { pos -> alTocar(GeoTorta(porciones, size.width.toFloat(), size.height.toFloat(), l, d).porcionEn(pos)) }
        }) {
            val geo = GeoTorta(porciones, size.width, size.height, l, d)
            val m = geo.margen
            fondo(t, d)
            val tit = l.cortado(titulo, l.titulo, size.width - 2 * m)
            texto(tit, t.tintaPrimaria, m, m)

            val tot = totalDe(porciones)
            if (porciones.isEmpty() || tot <= 0) {
                val v = l.medir(vacio, l.normal)
                val altoTit = l.alto(l.titulo)
                texto(v, t.tintaApagada, (size.width - v.size.width) / 2, altoTit + (size.height - altoTit - v.size.height) / 2)
                return@Canvas
            }
            texto(l.medir("Total: " + formatearPesos(tot), l.normal), t.tintaSecundaria, m, m + l.alto(l.titulo) + 4 * d)

            fun color(p: Porcion) = if (p.color < 0) t.otros else t.serie[p.color % 8]

            // Porciones: desde las 12, en el sentido de las agujas del reloj, separadas por 2 px del color del fondo
            val r = geo.torta
            var inicio = -90f
            for ((i, p) in porciones.withIndex()) {
                val barrido = 360f * p.total / tot
                var c = color(p)
                if (resaltada >= 0 && resaltada != i) c = c.copy(alpha = 0.30f)   // al señalar una, las demás se apagan
                if (porciones.size == 1) drawOval(c, r.topLeft, r.size)
                else {
                    drawArc(c, inicio, barrido, true, r.topLeft, r.size)
                    drawArc(t.superficie, inicio, barrido, true, r.topLeft, r.size, style = Stroke(2 * d))
                }
                inicio += barrido
            }

            // Leyenda: muestra de color, nombre (tinta principal), monto y porcentaje
            val anchoPct = l.ancho("100,0 %", l.normal)
            for ((i, p) in porciones.withIndex()) {
                val fila = geo.renglon(i)
                if (i == resaltada)
                    drawRoundRect(t.grilla.copy(alpha = (if (t.oscuro) 220 else 160) / 255f), Offset(fila.left - 6 * d, fila.top),
                        Size(fila.width + 12 * d, fila.height), CornerRadius(4 * d))
                muestra(fila.left, fila.center.y - 5 * d, 10 * d, color(p), d)
                val pc = l.medir(textoPorcentaje(porciones, i), l.normal)
                val monto = l.medir(formatearPesos(p.total), l.normal)
                val derechaMonto = fila.right - anchoPct - 12 * d
                val izqNombre = fila.left + 18 * d
                val nombre = l.cortado(p.nombre, l.normal, derechaMonto - monto.size.width - 10 * d - izqNombre)
                texto(nombre, t.tintaPrimaria, izqNombre, fila.center.y - nombre.size.height / 2)
                texto(monto, t.tintaSecundaria, derechaMonto - monto.size.width, fila.center.y - monto.size.height / 2)
                texto(pc, t.tintaApagada, fila.right - pc.size.width, fila.center.y - pc.size.height / 2)
            }
        }
    }
}
