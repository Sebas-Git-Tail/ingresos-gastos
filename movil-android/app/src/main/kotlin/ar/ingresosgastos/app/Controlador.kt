// Todo lo que usan las pantallas (lo mismo que movil/controlador.cpp de la versión Qt, con los mismos textos):
// el período que se mira, los movimientos, las tarjetas, los gráficos y los totales, categorías, cuentas,
// presupuestos, movimientos fijos, archivos y la sincronización con la PC.
package ar.ingresosgastos.app

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ar.ingresosgastos.app.nucleo.*
import com.sebastian.comun.sinc.BaseSinc
import com.sebastian.comun.sinc.ClienteSinc
import com.sebastian.comun.sinc.Par
import com.sebastian.comun.sinc.ResultadoAplicar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Mensajito abajo de la pantalla, con un botón opcional («Deshacer»). */
class Aviso(val texto: String, val boton: String? = null, val milisegundos: Long = 3500, val alBoton: (() -> Unit)? = null)

/** Un renglón de la lista de movimientos. color: posición en la paleta; -1 = transferencia (gris). */
data class FilaMov(val id: Long, val dia: String, val categoria: String, val color: Int, val descripcion: String,
                   val montoTexto: String, val ingreso: Boolean, val transferencia: Boolean)

/** Lo que muestra el editor de un ingreso o gasto, todo como texto (tipo: 0 ingreso, 1 gasto). */
data class FormMovimiento(val id: Long = 0, val tipo: Int = 1, val fechaIso: String = "", val categoriaId: Long = 0,
                          val monto: String = "", val descripcion: String = "", val cuentaId: Long = 0,
                          val transferencia: Boolean = false)

data class FormTransferencia(val id: Long = 0, val desdeCuenta: Long = 0, val hastaCuenta: Long = 0, val monto: String = "",
                             val fechaIso: String = "", val descripcion: String = "")

data class FormFijo(val id: Long = 0, val tipo: Int = 1, val categoriaId: Long = 0, val categoria: String = "",
                    val cuentaId: Long = 0, val cuenta: String = "", val monto: String = "", val montoTexto: String = "",
                    val descripcion: String = "", val dia: Int = 1, val desdeIso: String = "", val hastaIso: String = "",
                    val activo: Boolean = true)

data class FilaCategoria(val id: Long, val nombre: String, val colorIndice: Int, val movimientos: Int, val presupuesto: String)

data class FilaCuenta(val id: Long, val nombre: String, val saldo: String, val signo: Int, val saldoInicial: String,
                      val principal: Boolean, val movimientos: Int)

/** Renglón de mes o año en Totales. */
data class FilaTotal(val nombre: String, val ingresos: String, val gastos: String, val saldo: String, val signo: Int,
                     val signoIngresos: Int, val signoGastos: Int, val marcado: Boolean, val total: Boolean)

/** Renglón de Totales por categoría. clase: "titulo" (Gastos / Ingresos) o "cat"; color: posición en la paleta. */
data class FilaTotalCategoria(val clase: String, val nombre: String, val total: String, val signo: Int, val pct: String,
                              val color: Int, val antes: String, val signoAntes: Int)

data class FilaEtiqueta(val nombre: String, val total: String, val signo: Int, val detalle: String)

/** Barras de ingresos y gastos (por mes o por año). */
data class DatosBarras(val titulo: String = "", val etiquetas: List<String> = emptyList(), val detalles: List<String> = emptyList(),
                       val ingresos: List<Long> = emptyList(), val gastos: List<Long> = emptyList(), val marcado: Int = -1,
                       val vacio: String = "Sin movimientos")

data class DatosTorta(val titulo: String = "", val vacio: String = "Sin movimientos", val totales: List<TotalCategoria> = emptyList())

/** Lo que dice el CSV antes de importarlo. */
data class PreviaImportacion(val ok: Boolean, val error: String = "", val nuevos: Int = 0, val repetidos: Int = 0,
                             val categorias: String = "", val avisos: Int = 0, val detalleAvisos: String = "")

/**
 * La sincronización corre en otro hilo y la pantalla en el principal: los dos tocan la base. Cada uso de
 * Cuentas pasa por el mismo candado (el objeto cuentas), así un cambio a mano y uno que llega de la PC no se mezclan.
 */
private class BaseConCandado(private val c: Cuentas) : BaseSinc {
    override val dispositivo get() = synchronized(c) { c.dispositivo }
    override val nombreDispositivo get() = synchronized(c) { c.nombreDispositivo }
    override fun secuencia() = synchronized(c) { c.secuencia() }
    override fun cambiosDesde(desde: Long): JSONArray = synchronized(c) { c.cambiosDesde(desde) }
    override fun filasPorUuid(uuids: List<String>): JSONArray = synchronized(c) { c.filasPorUuid(uuids) }
    override fun aplicarCambios(filas: JSONArray): ResultadoAplicar = synchronized(c) { c.aplicarCambios(filas) }
    override fun par(dispositivo: String): Par? = synchronized(c) { c.par(dispositivo) }
    override fun guardarPar(p: Par) = synchronized(c) { c.guardarPar(p) }
}

private val FORMATO_DIA = DateTimeFormatter.ofPattern("dd/MM/uuuu")
private val FORMATO_DIA_HORA = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm")

fun signo(c: Long) = if (c > 0) 1 else if (c < 0) -1 else 0

/** 42.34 % -> "42,3 %" (QString::number(…, 'f', 1)); vacío si el total no es positivo. */
fun pct(parte: Long, total: Long): String {
    if (total <= 0) return ""
    return BigDecimal(100.0 * parte.toDouble() / total.toDouble()).setScale(1, RoundingMode.HALF_UP).toPlainString()
        .replace('.', ',') + " %"
}

/** El monto para un campo: "1.234,56" (y "-1.234,56" si es negativo). */
fun montoParaCampo(c: Long): String = formatearPesos(c).replace("$ ", "")

/** "Domingo 1 de noviembre de 2026" (vacío si no es una fecha). */
fun fechaTexto(iso: String): String {
    val d = fechaIso(iso) ?: return ""
    return "${nombreDia(d)} ${d.dayOfMonth} de ${nombreMes(d.monthValue).lowercase()} de ${d.year}"
}

fun hoyIso(): String = LocalDate.now().toString()

private fun filaTotal(nombre: String, t: TotalPeriodo, marcado: Boolean, esTotal: Boolean) =
    FilaTotal(nombre, formatearPesos(t.ingresos), formatearPesos(t.gastos), formatearPesosConSigno(t.saldo), signo(t.saldo),
        signo(t.ingresos), -signo(t.gastos), marcado, esTotal)

class Controlador(private val contexto: Context, private val cuentas: Cuentas) {
    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val cliente = ClienteSinc(BaseConCandado(cuentas), PERFIL_IG)
    val version: String = BuildConfig.VERSION_NAME

    private inline fun <T> c(bloque: Cuentas.() -> T): T = synchronized(cuentas) { cuentas.bloque() }

    // ---- período: vista 0 mes, 1 año, 2 todo, 3 entre fechas
    var vista by mutableIntStateOf(0); private set
    private var periodo: LocalDate = LocalDate.now().withDayOfMonth(1)
    private var desdeRango: LocalDate? = null
    private var hastaRango: LocalDate? = null
    var periodoTexto by mutableStateOf(""); private set
    val navegable get() = vista != 2
    /** El rango que se mira ("" en «Todo»). */
    val desdeIso get() = rango().first?.toString() ?: ""
    val hastaIso get() = rango().second?.toString() ?: ""

    // ---- movimientos
    var busqueda by mutableStateOf(""); private set
    var filtroTipo by mutableIntStateOf(0); private set
    var movimientos by mutableStateOf<List<FilaMov>>(emptyList()); private set
    var cantidadTexto by mutableStateOf(""); private set

    // ---- saldo y tarjetas
    var saldoTexto by mutableStateOf(""); private set
    var saldoSigno by mutableIntStateOf(0); private set
    var saldoAyuda by mutableStateOf(""); private set
    var ingresosTexto by mutableStateOf(""); private set
    var gastosTexto by mutableStateOf(""); private set
    var resultadoTexto by mutableStateOf(""); private set
    var ingresosSigno by mutableIntStateOf(0); private set
    var gastosSigno by mutableIntStateOf(0); private set
    var resultadoSigno by mutableIntStateOf(0); private set
    var ingresosComparacion by mutableStateOf(""); private set
    var gastosComparacion by mutableStateOf(""); private set
    var resultadoComparacion by mutableStateOf(""); private set
    var ingresosComparacionSigno by mutableIntStateOf(0); private set
    var gastosComparacionSigno by mutableIntStateOf(0); private set
    var avisoPresupuesto by mutableStateOf(""); private set
    var presupuestoPasado by mutableStateOf(false); private set
    /** «Hoy podés gastar»; sin monto = no se muestra. */
    var gastoHoy by mutableStateOf(TextosGastoDiario()); private set
    /** «Tu mes en cinco tarjetas»: el que ofrece la pantalla principal; sin título = no se muestra. */
    var resumen by mutableStateOf(TextosResumenMes()); private set
    /** Es el aviso del mes que acaba de cerrar (se puede cerrar); si no, es del mes que se está mirando. */
    var resumenEsAviso by mutableStateOf(false); private set
    private var mesResumen = ""                              // el de «resumen», como «2026-11»
    private val prefsResumen = contexto.getSharedPreferences("resumen", Context.MODE_PRIVATE)

    // ---- gráficos y totales
    var barras by mutableStateOf(DatosBarras()); private set
    var tortaGastos by mutableStateOf(DatosTorta()); private set
    var tortaIngresos by mutableStateOf(DatosTorta()); private set
    private var mesesBarras: List<LocalDate> = emptyList()
    private var aniosBarras: List<Int> = emptyList()
    private var barrasPorAnio = false
    var totalesMeses by mutableStateOf<List<FilaTotal>>(emptyList()); private set
    var totalesAnios by mutableStateOf<List<FilaTotal>>(emptyList()); private set
    var totalesCategorias by mutableStateOf<List<FilaTotalCategoria>>(emptyList()); private set
    var totalesEtiquetas by mutableStateOf<List<FilaEtiqueta>>(emptyList()); private set
    var tituloMeses by mutableStateOf(""); private set

    // ---- cuentas y fijos
    var listaCuentas by mutableStateOf<List<FilaCuenta>>(emptyList()); private set
    var cuentaVista by mutableStateOf(0L); private set
    var fijos by mutableStateOf<List<FormFijo>>(emptyList()); private set
    /** Sube con cada cambio en la base: las listas de las páginas se vuelven a armar. */
    var revision by mutableIntStateOf(0); private set

    // ---- sincronización
    private var pares by mutableStateOf<List<Par>>(emptyList())
    var sincronizando by mutableStateOf(false); private set
    var estadoSinc by mutableStateOf(""); private set
    var nombreDispositivo by mutableStateOf(""); private set
    val pcEmparejada get() = pares.isNotEmpty()
    val nombrePc get() = pares.firstOrNull()?.nombre ?: ""
    val direccionPc get() = pares.firstOrNull()?.let { "${it.host}:${it.puerto}" } ?: ""
    val ultimaSincTexto: String get() {
        val p = pares.firstOrNull()
        val cuando = p?.ultimaSinc?.let { runCatching { LocalDateTime.parse(it.take(19)) }.getOrNull() }
        return if (cuando == null) "Todavía no se sincronizó" else "Última vez: " + cuando.format(FORMATO_DIA_HORA)
    }
    val puertoPorDefecto = PUERTO_SINC

    /** Mensajitos para abajo de la pantalla. */
    val avisos = MutableSharedFlow<Aviso>(extraBufferCapacity = 16)
    /** Cada vez que termina una sincronización o un emparejamiento: si salió bien. */
    val sincTerminadas = MutableSharedFlow<Boolean>(extraBufferCapacity = 4)

    private var sincEnSilencio = false
    private var ultimoIntentoAuto = 0L
    private var temporizadorSinc: Job? = null
    private var primeraVez = true
    /** Qué día era al cargar los datos. */
    private var diaCargado: LocalDate? = null

    init {
        nombreDispositivo = c { nombreDispositivo }
        pares = c { pares() }
        refrescar()
    }

    fun avisar(texto: String) { avisos.tryEmit(Aviso(texto)) }

    /**
     * Al abrir la app y al volver a ella: los movimientos fijos del día, la copia automática (quedan las
     * últimas 7) y la sincronización si hay PC. La primera vez, un rato después de abrir (como el Timer de QML).
     */
    fun alActivar() {
        if (diaCargado != LocalDate.now()) refrescar()      // quedó abierta de un día para otro: lo de «hoy» es de hoy
        alcance.launch {
            if (primeraVez) { primeraVez = false; delay(1500) }
            cargarFijos()
            respaldar()
            sincronizarSiCorresponde()
        }
    }

    // ================================================================ período

    private fun rango(): Pair<LocalDate?, LocalDate?> = when (vista) {
        0 -> periodo to periodo.plusMonths(1).minusDays(1)
        1 -> LocalDate.of(periodo.year, 1, 1) to LocalDate.of(periodo.year, 12, 31)
        3 -> if (desdeRango != null && hastaRango != null) desdeRango to hastaRango
             else periodo to periodo.plusMonths(1).minusDays(1)      // sin fechas elegidas todavía: el mes
        else -> null to null
    }

    private fun textoPeriodo(): String = when (vista) {
        0 -> "${nombreMes(periodo.monthValue)} ${periodo.year}"
        1 -> periodo.year.toString()
        3 -> { val (d, h) = rango(); nombrePeriodo(d, h) }
        else -> "Todo"
    }

    fun fijarVista(v0: Int) {
        val v = v0.coerceIn(0, 3)
        if (v == vista) return
        if (v == 3 && desdeRango == null) {                // la primera vez: lo que se estaba mirando (o el mes)
            val (d, h) = rango()
            desdeRango = d ?: periodo
            hastaRango = h ?: periodo.plusMonths(1).minusDays(1)
        }
        vista = v
        refrescar()
    }

    private fun fijarPeriodo(f: LocalDate?) {
        if (f == null) return
        periodo = f.withDayOfMonth(1)
        if (vista == 3) vista = 0                          // ir a una fecha (lo guardado, lo importado): su mes
        refrescar()
    }

    fun anterior() {
        when (vista) {
            0 -> fijarPeriodo(periodo.minusMonths(1))
            1 -> fijarPeriodo(periodo.minusYears(1))
            3 -> rangoMovido(desdeRango, hastaRango, -1)?.let { (d, h) -> verRango(d.toString(), h.toString()) }   // los mismos meses o días, antes
        }
    }

    fun siguiente() {
        when (vista) {
            0 -> fijarPeriodo(periodo.plusMonths(1))
            1 -> fijarPeriodo(periodo.plusYears(1))
            3 -> rangoMovido(desdeRango, hastaRango, 1)?.let { (d, h) -> verRango(d.toString(), h.toString()) }
        }
    }

    fun verRango(desdeIso: String, hastaIso: String) {
        val d = fechaIso(desdeIso) ?: return
        val h = fechaIso(hastaIso) ?: return
        desdeRango = minOf(d, h)
        hastaRango = maxOf(d, h)
        periodo = desdeRango!!.withDayOfMonth(1)
        vista = 3
        refrescar()
    }

    fun hoy() = fijarPeriodo(LocalDate.now())

    /** Tocar «Ver mes» / «Ver año» de una barra. */
    fun irAPeriodo(indice: Int) {
        if (indice < 0) return
        when (vista) {
            3 -> {
                if (indice >= mesesBarras.size) return
                periodo = mesesBarras[indice]
                vista = if (barrasPorAnio) 1 else 0
            }
            2 -> {
                if (indice >= aniosBarras.size) return
                periodo = LocalDate.of(aniosBarras[indice], 1, 1)
                vista = 1
            }
            else -> {
                if (indice > 11) return
                periodo = LocalDate.of(periodo.year, indice + 1, 1)
                vista = 0
            }
        }
        refrescar()
    }

    fun fijarBusqueda(b: String) {
        if (b == busqueda) return
        busqueda = b
        cargarMovimientos()
    }

    fun fijarFiltroTipo(f: Int) {
        if (f == filtroTipo) return
        filtroTipo = f.coerceIn(0, 3)
        cargarMovimientos()
    }

    // ================================================================ carga de datos

    fun refrescar() {
        diaCargado = LocalDate.now()
        periodoTexto = textoPeriodo()
        cuentaVista = c { cuentaVista }
        listaCuentas = c { cuentasDinero() }.map {
            FilaCuenta(it.id, it.nombre, formatearPesos(it.saldo), signo(it.saldo), montoParaCampo(it.saldoInicial), it.principal, it.movimientos)
        }
        fijos = c { recurrentes() }.map(::mapaFijo)
        cargarMovimientos()
        cargarTarjetas()
        cargarGraficos()
        cargarTotales()
        cargarPresupuestos()
        cargarGastoHoy()
        cargarResumen()
        revision++
    }

    private fun cargarMovimientos() {
        val (desde, hasta) = rango()
        val todos = c { movimientos(desde, hasta) }
        val b = Busqueda(busqueda)      // palabras, #etiquetas y montos («1000-5000», «>20000»)
        val lista = todos.filter { m ->
            // 1 = ingresos, 2 = gastos (las transferencias no son ninguno de los dos), 3 = transferencias
            when {
                filtroTipo == 1 && (m.transferencia || m.tipo != Tipo.Ingreso) -> false
                filtroTipo == 2 && (m.transferencia || m.tipo != Tipo.Gasto) -> false
                filtroTipo == 3 && !m.transferencia -> false
                !b.vacia && !b.coincide(textoBusqueda(m), m.monto) -> false
                else -> true
            }
        }
        movimientos = lista.map { m ->
            FilaMov(m.id, m.fecha?.toString() ?: "", textoCategoria(m), if (m.transferencia) -1 else m.color.coerceIn(0, 7),
                m.descripcion, formatearPesosConSigno(if (m.tipo == Tipo.Ingreso) m.monto else -m.monto),
                m.tipo == Tipo.Ingreso, m.transferencia)
        }
        cantidadTexto = if (lista.size == todos.size) (if (todos.size == 1) "1 movimiento" else "${todos.size} movimientos")
                        else "${lista.size} de ${todos.size} movimientos"
    }

    private fun cargarTarjetas() {
        val (desde, hasta) = rango()
        val t = c { totales(desde, hasta) }
        ingresosTexto = formatearPesos(t.ingresos)
        gastosTexto = formatearPesos(t.gastos)
        resultadoTexto = formatearPesosConSigno(t.saldo)
        resultadoSigno = signo(t.saldo)
        ingresosSigno = signo(t.ingresos)
        gastosSigno = -signo(t.gastos)

        // Comparación con el período anterior (el mes, el año o los mismos días antes); en «Todo» no hay
        val anterior = periodoAnterior(desde, hasta)
        if (anterior != null) {
            val a = c { totales(anterior.first, anterior.second) }
            val contra = textoPeriodoAnterior(desde, hasta)
            fun texto(ahora: Long, antes: Long): String {
                val v = textoVariacion(ahora, antes)
                return if (v.isEmpty()) "Sin datos $contra" else "$v que $contra"
            }
            ingresosComparacion = texto(t.ingresos, a.ingresos)
            gastosComparacion = texto(t.gastos, a.gastos)
            ingresosComparacionSigno = signoVariacion(t.ingresos, a.ingresos)       // más ingresos: bueno
            gastosComparacionSigno = -signoVariacion(t.gastos, a.gastos)           // más gastos: malo
            resultadoComparacion = "${if (contra.startsWith("en ")) contra.substring(3) else contra}: ${formatearPesosConSigno(a.saldo)}"
        } else {
            ingresosComparacion = ""
            gastosComparacion = ""
            resultadoComparacion = ""
            ingresosComparacionSigno = 0
            gastosComparacionSigno = 0
        }
        val h = LocalDate.now()
        val saldo = c { saldo(h) }
        saldoTexto = formatearPesos(saldo)
        saldoSigno = signo(saldo)
        saldoAyuda = "Al ${h.format(FORMATO_DIA)}: saldo inicial ${formatearPesos(c { saldoInicial() })} + ingresos − gastos"
    }

    private fun cargarGraficos() {
        val etiquetas = mutableListOf<String>()
        val detalles = mutableListOf<String>()
        val ing = mutableListOf<Long>()
        val gas = mutableListOf<Long>()
        val titulo: String
        val marcado: Int
        val vacio: String
        when (vista) {
            3 -> {
                // Entre fechas: una barra por mes del rango (o por año, si son más de dos años)
                val (desde, hasta) = rango()
                desde!!; hasta!!
                val meses = mutableListOf<LocalDate>()
                barrasPorAnio = (hasta.year - desde.year) * 12 + hasta.monthValue - desde.monthValue >= 24
                var d = LocalDate.of(desde.year, if (barrasPorAnio) 1 else desde.monthValue, 1)
                while (!d.isAfter(hasta)) {
                    val fin = if (barrasPorAnio) LocalDate.of(d.year, 12, 31) else d.plusMonths(1).minusDays(1)
                    val t = c { totales(maxOf(d, desde), minOf(fin, hasta)) }
                    meses += d
                    etiquetas += if (barrasPorAnio) (d.year % 100).toString() else nombreMesCorto(d.monthValue).take(1)
                    detalles += if (barrasPorAnio) d.year.toString() else "${nombreMes(d.monthValue)} ${d.year}"
                    ing += t.ingresos
                    gas += t.gastos
                    d = if (barrasPorAnio) d.plusYears(1) else d.plusMonths(1)
                }
                mesesBarras = meses
                titulo = periodoTexto
                marcado = -1
                vacio = "Sin movimientos entre esas fechas"
            }
            2 -> {
                val anios = mutableListOf<Int>()
                for ((anio, t) in c { totalesPorAnio() }) {
                    anios += anio
                    etiquetas += anio.toString()
                    ing += t.ingresos
                    gas += t.gastos
                }
                aniosBarras = anios
                detalles += etiquetas
                titulo = "Por año"
                marcado = anios.indexOf(periodo.year)
                vacio = "Todavía no hay movimientos"
            }
            else -> {
                val anio = periodo.year
                val meses = c { totalesPorMes(anio) }
                for (m in 1..12) {
                    etiquetas += nombreMesCorto(m).take(1)          // en el celular entra una letra: E F M A M J...
                    detalles += "${nombreMes(m)} $anio"
                    ing += meses.getOrNull(m - 1)?.ingresos ?: 0
                    gas += meses.getOrNull(m - 1)?.gastos ?: 0
                }
                titulo = anio.toString()
                marcado = if (vista == 0) periodo.monthValue - 1 else -1
                vacio = "Sin movimientos en $anio"
            }
        }
        barras = DatosBarras(titulo, etiquetas, detalles, ing, gas, marcado, vacio)

        val (desde, hasta) = rango()
        tortaGastos = DatosTorta("Gastos por categoría", "Sin gastos en este período", c { totalesPorCategoria(desde, hasta, Tipo.Gasto) })
        tortaIngresos = DatosTorta("Ingresos por categoría", "Sin ingresos en este período", c { totalesPorCategoria(desde, hasta, Tipo.Ingreso) })
    }

    private fun cargarTotales() {
        val anio = periodo.year
        tituloMeses = "Por mes — $anio"
        val filasMeses = mutableListOf<FilaTotal>()
        val totalAnio = TotalPeriodo()
        val meses = c { totalesPorMes(anio) }
        for (m in 0 until 12) {
            val t = meses.getOrNull(m) ?: TotalPeriodo()
            totalAnio.ingresos += t.ingresos
            totalAnio.gastos += t.gastos
            filasMeses += filaTotal(nombreMes(m + 1), t, vista == 0 && m == periodo.monthValue - 1, false)
        }
        filasMeses += filaTotal("Total $anio", totalAnio, false, true)
        totalesMeses = filasMeses

        val (desde, hasta) = rango()
        // Cada categoría con lo que cambió contra el período anterior («antes»: "+12 %"; en gastos, subir es malo)
        val anterior = periodoAnterior(desde, hasta)
        val filasCat = mutableListOf<FilaTotalCategoria>()
        for (tipo in listOf(Tipo.Gasto, Tipo.Ingreso)) {
            val lista = c { totalesPorCategoria(desde, hasta, tipo) }
            val antes = HashMap<Long, Long>()
            var totalAntes = 0L
            if (anterior != null)
                for (tc in c { totalesPorCategoria(anterior.first, anterior.second, tipo) }) {
                    antes[tc.categoriaId] = tc.total
                    totalAntes += tc.total
                }
            val bueno = if (tipo == Tipo.Ingreso) 1 else -1
            val total = lista.sumOf { it.total }
            filasCat += FilaTotalCategoria("titulo", if (tipo == Tipo.Gasto) "Gastos" else "Ingresos", formatearPesos(total),
                if (tipo == Tipo.Gasto) -signo(total) else signo(total), "", -1,
                textoVariacion(total, totalAntes), bueno * signoVariacion(total, totalAntes))
            for (tc in lista) {
                if (tc.total <= 0) continue
                val a = antes[tc.categoriaId] ?: 0L
                filasCat += FilaTotalCategoria("cat", tc.nombre, formatearPesos(tc.total), if (tipo == Tipo.Gasto) -1 else 1,
                    pct(tc.total, total), tc.color.coerceIn(0, 7), textoVariacion(tc.total, a), bueno * signoVariacion(tc.total, a))
            }
        }
        totalesCategorias = filasCat

        totalesEtiquetas = c { totalesPorEtiqueta(desde, hasta) }.map { e ->
            FilaEtiqueta(e.nombre, formatearPesosConSigno(e.saldo), signo(e.saldo),
                "${e.movimientos} mov. · ingresos ${formatearPesos(e.ingresos)} · gastos ${formatearPesos(e.gastos)}")
        }

        val filasAnios = mutableListOf<FilaTotal>()
        val total = TotalPeriodo()
        for ((a, t) in c { totalesPorAnio() }) {
            total.ingresos += t.ingresos
            total.gastos += t.gastos
            filasAnios += filaTotal(a.toString(), t, vista != 2 && a == anio, false)
        }
        filasAnios += filaTotal("Total", total, false, true)
        totalesAnios = filasAnios
    }

    // Como en la PC: te pasaste del presupuesto, o estás cerca (desde el 80 %)
    private fun cargarPresupuestos() {
        val mes = if (vista == 0) periodo else LocalDate.now()
        val pasados = mutableListOf<String>()
        val cerca = mutableListOf<String>()
        for (p in c { presupuestos(mes.year, mes.monthValue) }) {
            if (p.gastado > p.presupuesto) pasados += "${p.nombre} (${p.porcentaje} %)"
            else if (p.porcentaje >= 80) cerca += "${p.nombre} (${p.porcentaje} %)"
        }
        val partes = mutableListOf<String>()
        if (pasados.isNotEmpty()) partes += "Te pasaste del presupuesto: " + pasados.joinToString(", ")
        if (cerca.isNotEmpty()) partes += "Cerca del presupuesto: " + cerca.joinToString(", ")
        avisoPresupuesto = partes.joinToString("\n")
        presupuestoPasado = pasados.isNotEmpty()
    }

    private fun miraHoy(): Boolean {
        val (desde, hasta) = rango()
        val h = LocalDate.now()
        return desde == null || hasta == null || (!h.isBefore(desde) && !h.isAfter(hasta))
    }

    // Como en la PC: solo si lo que se mira incluye hoy
    private fun cargarGastoHoy() {
        gastoHoy = if (miraHoy()) textosGastoDiario(c { gastoDiario() }) else TextosGastoDiario()
    }

    // Como en la PC: en un mes que ya terminó está siempre; mirando hoy, se ofrece el del mes que acaba de cerrar
    // hasta que se lo mira o se cierra el aviso.
    private fun cargarResumen() {
        val h = LocalDate.now()
        val cerrado = vista == 0 && periodo < h.withDayOfMonth(1)
        val mes = when {
            cerrado -> periodo
            miraHoy() && (prefsResumen.getString("visto", "") ?: "") < ultimoCerrado() -> h.minusMonths(1)
            else -> null
        }
        resumenEsAviso = !cerrado
        mesResumen = mes?.toString()?.take(7) ?: ""
        resumen = if (mes != null) textosResumenMes(c { resumenMes(mes, h) }) else TextosResumenMes()
    }

    /** El último mes que terminó, como «2026-11». */
    private fun ultimoCerrado() = LocalDate.now().minusMonths(1).toString().take(7)

    /** Ya se miró el que se ofrecía, o se cerró el aviso: no se vuelve a ofrecer solo (ni ese ni los anteriores). */
    fun resumenVisto() {
        if (mesResumen > (prefsResumen.getString("visto", "") ?: "")) prefsResumen.edit().putString("visto", mesResumen).apply()
        cargarResumen()
    }

    /** El nombre de la cuenta que se mira; vacío = todas. */
    val nombreCuentaVista get() = if (cuentaVista == 0L) "" else listaCuentas.firstOrNull { it.id == cuentaVista }?.nombre ?: ""

    /** Después de un cambio hecho a mano: se vuelve a armar todo y se sincroniza al rato. */
    private fun cambio() {
        refrescar()
        programarSincronizacion()
    }

    /** Fecha inicial de algo nuevo: hoy si cae en el período que se está mirando; si no, el primer día del período. */
    private fun fechaInicial(): LocalDate {
        val (desde, hasta) = rango()
        val h = LocalDate.now()
        return if (desde == null || hasta == null || (!h.isBefore(desde) && !h.isAfter(hasta))) h else desde
    }

    private fun cuentaPorDefecto(): Long { val v = c { cuentaVista }; return if (v != 0L) v else c { cuentaPrincipal() } }

    /** Si lo guardado quedó fuera de lo que se mira, se va a su mes; si no, se refresca. */
    private fun mostrarFecha(f: LocalDate?) {
        val (desde, hasta) = rango()
        if (f != null && desde != null && hasta != null && (f.isBefore(desde) || f.isAfter(hasta))) fijarPeriodo(f)
        else refrescar()
    }

    // ================================================================ movimientos

    fun nuevoMovimiento(tipo: Int) = FormMovimiento(0, tipo, fechaInicial().toString(), categoriaInicial(tipo), "", "", cuentaPorDefecto())

    fun movimiento(id: Long): FormMovimiento? {
        val m = c { movimiento(id) } ?: return null
        return FormMovimiento(m.id, if (m.tipo == Tipo.Ingreso) 0 else 1, m.fecha?.toString() ?: "", m.categoriaId,
            montoParaCampo(m.monto), m.descripcion, m.cuentaId, m.transferencia)
    }

    fun repetir(id: Long): FormMovimiento? = movimiento(id)?.copy(id = 0, fechaIso = hoyIso())

    fun guardarMovimiento(d: FormMovimiento): String {
        val monto = parsearPesos(d.monto)
        if (monto == null || monto <= 0) return "Escribí un monto mayor que cero, por ejemplo 15.430,50"
        val tipo = if (d.tipo == 0) Tipo.Ingreso else Tipo.Gasto
        val m = Movimiento(id = d.id, tipo = tipo, fecha = fechaIso(d.fechaIso), categoriaId = d.categoriaId, monto = monto,
            descripcion = d.descripcion.recortado(), cuentaId = d.cuentaId)
        val cat = c { categoria(m.categoriaId) }
        if (cat == null || cat.tipo != tipo) return "Elegí una categoría."
        val r = c { if (m.id != 0L) actualizarMovimiento(m) else crearMovimiento(m) }
        if (!r.ok) return r.error
        mostrarFecha(m.fecha)                // que se vea lo que se acaba de guardar (si quedó en otro mes)
        avisar("${tipo.texto} guardado: ${formatearPesos(m.monto)} en ${cat.nombre}")
        programarSincronizacion()
        return ""
    }

    /** Borrar sin preguntar: el aviso ofrece «Deshacer» unos segundos (como en la PC). */
    fun borrar(id: Long) {
        val r = c { eliminarMovimiento(id) }
        if (!r.ok) { avisar(r.error); return }
        cambio()
        avisos.tryEmit(Aviso("Movimiento eliminado", "Deshacer", 7000) {
            val rr = c { restaurarMovimiento(id) }
            if (rr.ok) cambio() else avisar(rr.error)
        })
    }

    // ================================================================ transferencias

    private fun mapaTransferencia(t: Transferencia) = FormTransferencia(t.id, t.desde, t.hasta,
        if (t.monto > 0) montoParaCampo(t.monto) else "", t.fecha?.toString() ?: "", t.descripcion)

    fun nuevaTransferencia(): FormTransferencia {
        // Sale de la que se mira (o la principal) y entra en otra
        val desde = cuentaPorDefecto()
        val hasta = c { cuentasDinero() }.firstOrNull { it.id != desde }?.id ?: 0L
        return mapaTransferencia(Transferencia(fecha = fechaInicial(), desde = desde, hasta = hasta))
    }

    fun transferencia(idMovimiento: Long): FormTransferencia? = c { transferencia(idMovimiento) }?.let(::mapaTransferencia)

    fun repetirTransferencia(idMovimiento: Long): FormTransferencia? = transferencia(idMovimiento)?.copy(id = 0, fechaIso = hoyIso())

    fun guardarTransferencia(d: FormTransferencia): String {
        val monto = parsearPesos(d.monto)
        if (monto == null || monto <= 0) return "Escribí un monto mayor que cero, por ejemplo 15.430,50"
        val t = Transferencia(d.id, fechaIso(d.fechaIso), d.desdeCuenta, d.hastaCuenta, monto, d.descripcion.recortado())
        val r = c { guardarTransferencia(t) }
        if (!r.ok) return r.error
        mostrarFecha(t.fecha)
        avisar("Transferencia guardada: ${formatearPesos(t.monto)}")
        programarSincronizacion()
        return ""
    }

    // ================================================================ categorías

    fun categorias(tipo: Int): List<FilaCategoria> = c { categorias(if (tipo == 0) Tipo.Ingreso else Tipo.Gasto) }.map {
        FilaCategoria(it.id, it.nombre, it.color, it.movimientos, if (it.presupuesto > 0) montoParaCampo(it.presupuesto) else "")
    }

    fun categoriaInicial(tipo: Int): Long = c { categoriaInicial(if (tipo == 0) Tipo.Ingreso else Tipo.Gasto) }

    fun crearCategoria(nombre: String, tipo: Int): Resultado {
        val r = c { crearCategoria(nombre, if (tipo == 0) Tipo.Ingreso else Tipo.Gasto) }
        if (r.ok) cambio()
        return r
    }

    private fun error(r: Resultado): String { if (r.ok) cambio(); return if (r.ok) "" else r.error }

    fun renombrarCategoria(id: Long, nombre: String) = error(c { renombrarCategoria(id, nombre) })
    fun cambiarColor(id: Long, color: Int) = error(c { cambiarColor(id, color) })
    fun eliminarCategoria(id: Long, moverA: Long) = error(c { eliminarCategoria(id, moverA) })

    fun fijarPresupuesto(categoriaId: Long, texto: String): String {
        var monto = 0L
        if (texto.isNotBlank()) monto = parsearPesos(texto) ?: return "«$texto» no es un monto válido."
        return error(c { fijarPresupuesto(categoriaId, monto) })
    }

    // ================================================================ saldo inicial

    fun saldoInicialTexto(): String = montoParaCampo(c { saldoInicial() })

    fun fijarSaldoInicial(texto: String): Boolean {
        var monto = 0L
        if (texto.isNotBlank()) monto = parsearPesos(texto, true) ?: return false
        c { fijarSaldoInicial(monto) }
        cambio()
        return true
    }

    // ================================================================ cuentas

    fun fijarCuentaVista(id: Long) {
        if (id == c { cuentaVista }) return
        c { cuentaVista = id }
        refrescar()
    }

    fun crearCuenta(nombre: String, saldoInicial: String): String {
        var saldo = 0L
        if (saldoInicial.isNotBlank()) saldo = parsearPesos(saldoInicial, true) ?: return "«$saldoInicial» no es un monto válido."
        return error(c { crearCuentaDinero(nombre, saldo) })
    }

    fun renombrarCuenta(id: Long, nombre: String) = error(c { renombrarCuentaDinero(id, nombre) })

    fun fijarSaldoInicialCuenta(id: Long, texto: String): String {
        var monto = 0L
        if (texto.isNotBlank()) monto = parsearPesos(texto, true) ?: return "«$texto» no es un monto válido."
        return error(c { fijarSaldoInicialCuenta(id, monto) })
    }

    fun eliminarCuenta(id: Long, moverA: Long) = error(c { eliminarCuentaDinero(id, moverA) })

    // ================================================================ movimientos fijos

    private fun mapaFijo(r: Recurrente) = FormFijo(
        id = r.id, tipo = if (r.tipo == Tipo.Ingreso) 0 else 1, categoriaId = r.categoriaId, categoria = r.categoria,
        cuentaId = r.cuentaId, cuenta = r.cuenta, monto = if (r.monto > 0) montoParaCampo(r.monto) else "",
        montoTexto = (if (r.tipo == Tipo.Ingreso) "+" else "−") + formatearPesos(r.monto),
        descripcion = r.descripcion, dia = r.dia, desdeIso = r.desde?.toString() ?: "", hastaIso = r.hasta?.toString() ?: "",
        activo = r.activo,
    )

    fun nuevoFijo(tipo: Int): FormFijo {
        val h = LocalDate.now()
        return mapaFijo(Recurrente(tipo = if (tipo == 0) Tipo.Ingreso else Tipo.Gasto, categoriaId = categoriaInicial(tipo),
            cuentaId = cuentaPorDefecto(), dia = h.dayOfMonth, desde = h))
    }

    fun fijo(id: Long): FormFijo? = c { recurrentes() }.firstOrNull { it.id == id }?.let(::mapaFijo)

    fun fijoDesdeMovimiento(idMovimiento: Long): FormFijo? {
        val m = c { movimiento(idMovimiento) } ?: return null
        if (m.transferencia) return null          // los fijos son ingresos o gastos
        return mapaFijo(Recurrente(tipo = m.tipo, categoriaId = m.categoriaId, cuentaId = m.cuentaId, monto = m.monto,
            descripcion = m.descripcion, dia = m.fecha?.dayOfMonth ?: 1, desde = m.fecha?.plusMonths(1)))   // ese mes ya está cargado
    }

    fun guardarFijo(d: FormFijo): String {
        val monto = parsearPesos(d.monto)
        if (monto == null || monto <= 0) return "Escribí un monto mayor que cero, por ejemplo 15.430,50"
        val r = Recurrente(id = d.id, categoriaId = d.categoriaId, cuentaId = d.cuentaId, monto = monto,
            descripcion = d.descripcion.recortado(), dia = d.dia, desde = fechaIso(d.desdeIso), hasta = fechaIso(d.hastaIso),
            activo = d.activo)
        val res = c { guardarRecurrente(r) }
        if (!res.ok) return res.error
        cargarFijos()
        cambio()
        return ""
    }

    fun eliminarFijo(id: Long) = error(c { eliminarRecurrente(id) })

    fun cargarFijos(): Int {
        val n = c { generarRecurrentes() }
        if (n > 0) {
            refrescar()
            avisar(if (n == 1) "Se cargó 1 movimiento fijo" else "Se cargaron $n movimientos fijos")
            programarSincronizacion()
        }
        return n
    }

    // ================================================================ archivos (Android: content://… del selector)

    private fun escribir(uri: Uri, datos: ByteArray): String = try {
        val salida = contexto.contentResolver.openOutputStream(uri, "wt") ?: throw Exception("no se pudo abrir el archivo")
        salida.use { it.write(datos) }
        ""
    } catch (e: Exception) { e.message ?: e.toString() }

    private fun leer(uri: Uri): Pair<LecturaCsv?, String> = try {
        val datos = contexto.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw Exception("no se pudo abrir")
        val l = leerCsv(decodificarArchivo(datos))
        if (l.ok) l to "" else null to l.error
    } catch (e: Exception) { null to "No se pudo abrir el archivo: ${e.message ?: e}" }

    fun previsualizarImportacion(uri: Uri): PreviaImportacion {
        val (l, error) = leer(uri)
        if (l == null) return PreviaImportacion(false, error)
        val r = c { previsualizarImportacion(l.filas) }
        return PreviaImportacion(true, "", r.nuevos, r.repetidos, r.categoriasNuevas.joinToString(", "), l.avisos.size,
            l.avisos.take(30).joinToString("\n"))
    }

    fun importar(uri: Uri): String {
        val (l, error) = leer(uri)
        if (l == null) return error
        val r = c { importar(l.filas) }
        refrescar()
        // El período que se veía quedó vacío: ir a lo importado
        if (vista != 2 && movimientos.isEmpty()) l.filas.mapNotNull { it.fecha }.maxOrNull()?.let(::fijarPeriodo)
        avisar(if (r.nuevos == 1) "Se importó 1 movimiento" else "Se importaron ${r.nuevos} movimientos")
        programarSincronizacion()
        return ""
    }

    /** Los movimientos entre dos fechas ("" = sin límite) en CSV. Devuelve el error ("" si salió bien). */
    fun exportarEntre(uri: Uri, desdeIso: String, hastaIso: String): String {
        val desde = fechaIso(desdeIso)
        val hasta = fechaIso(hastaIso)
        if (desde != null && hasta != null && hasta.isBefore(desde)) return "La fecha «hasta» es anterior a «desde»."
        val lista = c { movimientos(desde, hasta) }.reversed()   // en el archivo, del más viejo al más nuevo
        val error = escribir(uri, csvParaGuardar(movimientosACsv(lista)))
        if (error.isEmpty()) avisar("Exportado: ${lista.size} movimientos")
        return error
    }

    fun nombreExportacion(): String {
        var n = "movimientos"
        when (vista) {
            0 -> n += "-%d-%02d".format(java.util.Locale.ROOT, periodo.year, periodo.monthValue)
            1 -> n += "-${periodo.year}"
            3 -> n += "-$desdeIso-al-$hastaIso"
        }
        return "$n.csv"
    }

    fun nombreExportacionEntre(desdeIso: String, hastaIso: String): String {
        if (desdeIso.isEmpty() && hastaIso.isEmpty()) return "movimientos-todos.csv"
        return "movimientos-${desdeIso.ifEmpty { "inicio" }}-al-${hastaIso.ifEmpty { "hoy" }}.csv"
    }

    fun nombreBackup() = "cuentas-${LocalDate.now()}.db"

    /** Copia del día dentro de la app (quedan las últimas 7). */
    private suspend fun respaldar() {
        withContext(Dispatchers.IO) { c { respaldoAutomatico(Cuentas.carpetaRespaldos(ruta)) } }
    }

    /** Copia de la base. Devuelve el error ("" si salió bien). */
    fun backup(uri: Uri): String {
        val temporal = File(contexto.cacheDir, "copia-temporal.db")
        val r = c { backup(temporal.path) }
        if (!r.ok) return r.error
        val error = try { escribir(uri, temporal.readBytes()) } catch (e: Exception) { e.message ?: e.toString() }
        temporal.delete()
        if (error.isEmpty()) avisar("Copia de seguridad guardada")
        return error
    }

    // ================================================================ sincronización

    private fun alTerminar(r: ClienteSinc.Resultado) {
        sincronizando = false
        estadoSinc = r.mensaje
        // Siempre con una sola PC: si se emparejó con otra, la anterior se olvida
        val lista = c { pares() }
        if (r.ok && lista.size > 1) {
            val masNuevo = lista.maxBy { it.ultimaSinc }
            for (p in lista) if (p.dispositivo != masNuevo.dispositivo) c { eliminarPar(p.dispositivo) }
        }
        pares = c { pares() }
        if (r.ok && r.recibidas > 0) refrescar()
        // En silencio solo se avisa si trajo algo; si falla en silencio (fuera de casa) no se molesta
        if (!sincEnSilencio || (r.ok && r.recibidas > 0)) avisar(r.mensaje)
        sincEnSilencio = false
        sincTerminadas.tryEmit(r.ok)
    }

    private fun alEstado(t: String) { alcance.launch { if (sincronizando) estadoSinc = t } }

    fun emparejar(host: String, puerto: Int, codigo: String) {
        if (sincronizando) return
        sincronizando = true
        sincEnSilencio = false
        estadoSinc = "Emparejando…"
        alcance.launch {
            val r = withContext(Dispatchers.IO) { cliente.emparejar(host, if (puerto > 0) puerto else PUERTO_SINC, codigo, ::alEstado) }
            alTerminar(r)
        }
    }

    fun sincronizar() {
        if (sincronizando) return
        val p = pares.firstOrNull()
        if (p == null) {
            avisar("Primero emparejá el celular con la PC (menú → Sincronizar con la PC)")
            return
        }
        temporizadorSinc?.cancel()
        sincronizando = true
        estadoSinc = "Conectando…"
        alcance.launch {
            val r = withContext(Dispatchers.IO) { cliente.sincronizar(p.dispositivo, ::alEstado) }
            alTerminar(r)
        }
    }

    /** Al volver a la app: en silencio, si hay PC emparejada, no más de una vez por minuto. */
    fun sincronizarSiCorresponde() {
        if (sincronizando || !pcEmparejada) return
        val ahora = System.currentTimeMillis()
        if (ultimoIntentoAuto != 0L && ahora - ultimoIntentoAuto < 60_000) return
        ultimoIntentoAuto = ahora
        sincEnSilencio = true
        sincronizar()
    }

    /** Un rato después de cada cambio, si hay PC emparejada. */
    private fun programarSincronizacion() {
        if (!pcEmparejada) return
        temporizadorSinc?.cancel()
        temporizadorSinc = alcance.launch {
            delay(4000)
            while (sincronizando) delay(4000)
            if (!pcEmparejada) return@launch
            sincEnSilencio = true
            sincronizar()
        }
    }

    /** Busca PCs en el Wi-Fi: [alEncontrar] con cada una, [alTerminar] al final. */
    fun buscarPcs(alEncontrar: (ClienteSinc.Encontrado) -> Unit, alTerminar: () -> Unit) {
        alcance.launch {
            withContext(Dispatchers.IO) { cliente.buscar(2500) { e -> alcance.launch { alEncontrar(e) } } }
            alTerminar()
        }
    }

    fun olvidarPc() {
        for (p in c { pares() }) c { eliminarPar(p.dispositivo) }
        pares = c { pares() }
        estadoSinc = ""
    }

    fun fijarNombreDispositivo(n: String) {
        if (n.isBlank()) return
        c { fijarNombreDispositivo(n) }
        nombreDispositivo = c { nombreDispositivo }
    }
}
