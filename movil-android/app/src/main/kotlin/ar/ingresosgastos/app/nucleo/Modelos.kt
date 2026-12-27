// Los datos de ingresos y gastos (igual que nucleo/modelos.h y csv.h de la PC).
// Los montos se guardan en CENTAVOS enteros (Long): así las sumas son exactas.
package ar.ingresosgastos.app.nucleo

import java.time.LocalDate

enum class Tipo {
    Ingreso, Gasto;

    /** Como se guarda en la base: "ingreso" / "gasto". */
    val bd: String get() = if (this == Ingreso) "ingreso" else "gasto"
    /** Como se muestra: "Ingreso" / "Gasto". */
    val texto: String get() = if (this == Ingreso) "Ingreso" else "Gasto"

    companion object {
        fun deBd(s: String) = if (s == "ingreso") Ingreso else Gasto
    }
}

data class Categoria(
    val id: Long = 0,
    val nombre: String = "",
    val tipo: Tipo = Tipo.Gasto,
    val color: Int = 0,                 // posición en la paleta de los gráficos (0 a 7)
    val movimientos: Int = 0,           // cuántos movimientos la usan
    val presupuesto: Long = 0,          // (gastos) cuánto se piensa gastar por mes; 0 = sin presupuesto
)

data class Movimiento(
    val id: Long = 0,
    val fecha: LocalDate? = null,
    val categoriaId: Long = 0,
    val categoria: String = "",
    val tipo: Tipo = Tipo.Gasto,        // el de su categoría
    val color: Int = 0,
    val monto: Long = 0,                // siempre positivo; el tipo dice si suma o resta
    val descripcion: String = "",
    val cuentaId: Long = 0,             // 0 = la principal
    val cuenta: String = "",
    // Una mitad de una transferencia entre cuentas (no cuenta en los totales ni en las tortas)
    val transferencia: Boolean = false,
    val cuentaContrariaId: Long = 0,    // la otra cuenta; 0 si no se sabe
    val cuentaContraria: String = "",
)

/** Plata que pasa de una cuenta a otra. En la base son dos movimientos: la salida y la entrada. */
data class Transferencia(
    val id: Long = 0,                   // id de cualquiera de las dos mitades; 0 = una nueva
    val fecha: LocalDate? = null,
    val desde: Long = 0,
    val hasta: Long = 0,
    val monto: Long = 0,
    val descripcion: String = "",
)

data class CuentaDinero(
    val id: Long = 0,
    val nombre: String = "",
    val saldoInicial: Long = 0,
    val saldo: Long = 0,                // saldo inicial + ingresos - gastos hasta hoy
    val movimientos: Int = 0,
    val principal: Boolean = false,     // la que trae el programa: no se puede eliminar
)

/** Un movimiento fijo que se carga solo todos los meses (sueldo, alquiler...). */
data class Recurrente(
    val id: Long = 0,
    val categoriaId: Long = 0,
    val categoria: String = "",
    val tipo: Tipo = Tipo.Gasto,
    val cuentaId: Long = 0,
    val cuenta: String = "",
    val monto: Long = 0,
    val descripcion: String = "",
    val dia: Int = 1,                   // día del mes (si el mes es más corto, el último día)
    val desde: LocalDate? = null,
    val hasta: LocalDate? = null,       // null = sin fin
    val activo: Boolean = true,
)

data class EstadoPresupuesto(
    val categoriaId: Long = 0,
    val nombre: String = "",
    val color: Int = 0,
    val presupuesto: Long = 0,
    val gastado: Long = 0,
) {
    val porcentaje: Int get() = if (presupuesto > 0) (gastado * 100 / presupuesto).toInt() else 0
}

/**
 * «¿Cuánto puedo gastar hoy?»: lo que queda del mes repartido entre los días que faltan. Con presupuestos, sale de
 * ellos (y cuentan solo los gastos y los fijos de esas categorías); sin ninguno, de lo que ya entró este mes.
 * Es de todas las cuentas, como los presupuestos.
 */
data class GastoDiario(
    val hay: Boolean = false,           // false: ni presupuestos ni ingresos este mes (no hay de dónde sacar la cuenta)
    val porPresupuesto: Boolean = false,
    val total: Long = 0,                // la suma de los presupuestos, o lo que entró hasta hoy
    val gastado: Long = 0,              // en todo el mes (también lo de hoy y lo anotado con fecha futura)
    val gastadoHoy: Long = 0,           // hoy, sin los gastos fijos
    val fijosPendientes: Long = 0,      // gastos fijos de este mes que todavía no se cargaron
    val dias: Int = 0,                  // los que quedan del mes, contando hoy
) {
    val libre: Long get() = total - gastado - fijosPendientes
    /** Lo de cada día, como estaba al empezar el de hoy (en pesos enteros, para abajo): lo que se gasta hoy sale de lo de hoy. */
    val porDia: Long get() {
        val base = libre + gastadoHoy
        return if (base > 0 && dias > 0) base / dias / 100 * 100 else 0
    }
    val paraHoy: Long get() = porDia - gastadoHoy       // negativo: hoy se gastó de más
}

data class TotalCategoria(val categoriaId: Long, val nombre: String, val tipo: Tipo, val color: Int, val total: Long)

data class TotalEtiqueta(val nombre: String, var ingresos: Long = 0, var gastos: Long = 0, var movimientos: Int = 0) {
    val saldo: Long get() = ingresos - gastos
}

data class TotalPeriodo(var ingresos: Long = 0, var gastos: Long = 0) {
    val saldo: Long get() = ingresos - gastos
}

data class Resultado(val ok: Boolean = true, val error: String = "", val id: Long = 0)

data class ResultadoRespaldo(
    val ok: Boolean = true,
    val hecha: Boolean = false,         // false: la de hoy ya estaba
    val ruta: String = "",
    val error: String = "",
    val borradas: Int = 0,
)

data class ResultadoImportacion(
    var nuevos: Int = 0,
    var repetidos: Int = 0,             // ya estaban: no se duplican
    val categoriasNuevas: MutableList<String> = mutableListOf(),   // "Gasto: Farmacia"
    val cuentasNuevas: MutableList<String> = mutableListOf(),
)

data class FilaImportada(
    var fecha: LocalDate? = null,
    var tipo: Tipo = Tipo.Gasto,
    var categoria: String = "",         // vacío = «Gastos Varios» / «Ingresos Varios»
    var monto: Long = 0,                // siempre positivo
    var descripcion: String = "",
    var cuenta: String = "",            // vacío = la cuenta que se mira (o la principal)
    var linea: Int = 0,
)

data class LecturaCsv(
    var ok: Boolean = false,
    var error: String = "",
    val filas: MutableList<FilaImportada> = mutableListOf(),
    val avisos: MutableList<String> = mutableListOf(),
)

/** Cuánto cambió lo gastado en una categoría contra el mes anterior. Sin nombre: ninguna. */
data class CambioCategoria(val nombre: String = "", val color: Int = 0, val antes: Long = 0, val ahora: Long = 0) {
    val diferencia: Long get() = ahora - antes
}

/**
 * «Tu mes en cinco tarjetas»: qué subió, qué bajó, el gasto más grande, el día más caro y cuánto quedó.
 * Solo de un mes que ya terminó y tuvo gastos. Es de la cuenta que se mira, como las tarjetas del período.
 */
data class ResumenMes(
    val hay: Boolean = false,
    val mes: LocalDate? = null,                         // el día 1
    val hayAntes: Boolean = false,                      // el mes anterior tuvo gastos: hay contra qué comparar
    val subio: CambioCategoria = CambioCategoria(),     // la categoría de gasto que más plata subió
    val bajo: CambioCategoria = CambioCategoria(),      // y la que más bajó
    val mayorFecha: LocalDate? = null,                  // el gasto más grande
    val mayorCategoria: String = "",
    val mayorDescripcion: String = "",
    val mayorColor: Int = 0,
    val mayorMonto: Long = 0,
    val diaCaro: LocalDate? = null,                     // el día que más se gastó
    val diaTotal: Long = 0,
    val diaGastos: Int = 0,                             // cuántos gastos hubo ese día
    val total: TotalPeriodo = TotalPeriodo(),
)
