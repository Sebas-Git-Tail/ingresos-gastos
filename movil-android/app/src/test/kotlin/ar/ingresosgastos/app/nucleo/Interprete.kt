// Las mismas órdenes que herramientas/servidor_ig/main.cpp, sobre la base en Kotlin: así la prueba cruzada le manda
// lo mismo a la PC (C++) y al celular (Kotlin) y compara las respuestas.
package ar.ingresosgastos.app.nucleo

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

class Interprete(val c: Cuentas) {
    private fun iso(d: LocalDate?) = d?.toString() ?: ""
    private fun tipoDe(s: String) = if (s == "ingreso") Tipo.Ingreso else Tipo.Gasto
    private fun texto(s: String) = JSONObject.quote(s)
    private fun responder(r: Resultado) = if (r.ok) "OK ${r.id}" else "NO ${r.error}"
    private fun fecha(s: String): LocalDate? = fechaIso(s)
    /** QString::toLongLong: 0 si no es un número. */
    private fun num(s: String?) = s?.toLongOrNull() ?: 0L
    /** QJsonValue::toInteger */
    private fun JSONObject.ent(k: String): Long = (opt(k) as? Number)?.toLong() ?: 0L
    private fun JSONObject.txt(k: String): String = opt(k) as? String ?: ""

    fun resumen(): List<String> {
        val l = mutableListOf<String>()
        for (m in c.movimientos())
            l += "mov|${iso(m.fecha)}|${m.categoria}|${m.tipo.texto}|${m.monto}|${m.descripcion}|${m.cuenta}|${if (m.transferencia) 1 else 0}|${m.cuentaContraria}"
        for (k in c.categorias()) l += "cat|${k.nombre}|${k.tipo.texto}|${k.color}|${k.presupuesto}|${k.movimientos}"
        for (k in c.cuentasDinero()) l += "cta|${k.nombre}|${k.saldoInicial}|${if (k.principal) 1 else 0}|${k.movimientos}|${k.saldo}"
        for (r in c.recurrentes())
            l += "rec|${r.categoria}|${r.tipo.texto}|${r.cuenta}|${r.monto}|${r.descripcion}|${r.dia}|${iso(r.desde)}|${iso(r.hasta)}|${if (r.activo) 1 else 0}"
        l += "saldo|${c.saldoInicial()}"
        return l.sorted()
    }

    fun informe(desde: LocalDate?, hasta: LocalDate?, anio: Int, mes: Int): List<String> {
        val l = mutableListOf<String>()
        val t = c.totales(desde, hasta)
        l += "tot|${t.ingresos}|${t.gastos}"
        l += "saldo|${c.saldo(hasta ?: LocalDate.of(2100, 1, 1))}|${c.saldoInicial()}"
        for (tipo in listOf(Tipo.Ingreso, Tipo.Gasto))
            for (k in c.totalesPorCategoria(desde, hasta, tipo)) l += "torta|${tipo.texto}|${k.nombre}|${k.color}|${k.total}"
        for (e in c.totalesPorEtiqueta(desde, hasta)) l += "etq|${e.nombre}|${e.ingresos}|${e.gastos}|${e.movimientos}"
        c.totalesPorMes(anio).forEachIndexed { i, m -> l += "mes|${i + 1}|${m.ingresos}|${m.gastos}" }
        for ((a, tp) in c.totalesPorAnio()) l += "anio|$a|${tp.ingresos}|${tp.gastos}"
        for (p in c.presupuestos(anio, mes)) l += "pres|${p.nombre}|${p.color}|${p.presupuesto}|${p.gastado}|${p.porcentaje}"
        for (k in c.cuentasDinero()) l += "cta|${k.nombre}|${k.saldo}|${k.movimientos}|${if (k.principal) 1 else 0}"
        for (k in c.categorias()) l += "orden|${k.tipo.texto}|${k.nombre}"
        l += "inicial|${c.categoriaInicial(Tipo.Ingreso)}|${c.categoriaInicial(Tipo.Gasto)}"
        l += "fechas|${iso(c.primeraFecha())}|${iso(c.ultimaFecha())}"
        for (m in c.movimientos(desde, hasta))
            l += "m|${m.id}|${iso(m.fecha)}|${textoCategoria(m)}|${m.monto}|${m.descripcion}|${m.cuenta}|${textoBusqueda(m)}"
        for (r in c.recurrentes()) l += "fijo|${r.id}|${r.categoria}|${r.dia}"
        return l
    }

    private fun responderImportacion(r: ResultadoImportacion, l: LecturaCsv) =
        "OK ${r.nuevos} ${r.repetidos} ${texto(r.categoriasNuevas.joinToString("|"))} ${texto(r.cuentasNuevas.joinToString("|"))} " +
            texto(l.avisos.joinToString("|"))

    fun ejecutar(lineaCruda: String): String {
        val linea = lineaCruda.recortado()
        val esp = linea.indexOf(' ')
        val cmd = if (esp < 0) linea else linea.substring(0, esp)
        val resto = if (esp < 0) "" else linea.substring(esp + 1)
        val p = resto.split(' ')
        val trasPrimero = resto.drop(p[0].length + 1)
        val o = runCatching { JSONObject(resto) }.getOrDefault(JSONObject())
        return when (cmd) {
            "resumen" -> "RESUMEN " + JSONArray(resumen())
            "informe" -> "INFORME " + JSONArray(informe(fecha(p.getOrElse(0) { "" }), fecha(p.getOrElse(1) { "" }),
                num(p.getOrNull(2)).toInt(), num(p.getOrNull(3)).toInt()))
            "gasto" -> {
                val g = c.gastoDiario(fecha(p[0]))
                val t = textosGastoDiario(g)
                "GASTO " + JSONArray(listOf("${if (g.hay) 1 else 0}|${if (g.porPresupuesto) 1 else 0}|${g.total}|${g.gastado}|${g.gastadoHoy}|" +
                    "${g.fijosPendientes}|${g.dias}", "${g.libre}|${g.porDia}|${g.paraHoy}", t.monto, t.detalle, t.ayuda, t.signo))
            }
            "mes" -> {
                val r = c.resumenMes(fecha(p[0]), fecha(p.getOrElse(1) { "" }))
                val t = textosResumenMes(r)
                fun cambio(k: CambioCategoria) = "${k.nombre}|${k.color}|${k.antes}|${k.ahora}"
                "MES " + JSONArray(listOf("${if (r.hay) 1 else 0}|${iso(r.mes)}|${if (r.hayAntes) 1 else 0}", cambio(r.subio), cambio(r.bajo),
                    "${iso(r.mayorFecha)}|${r.mayorCategoria}|${r.mayorDescripcion}|${r.mayorColor}|${r.mayorMonto}",
                    "${iso(r.diaCaro)}|${r.diaTotal}|${r.diaGastos}|${r.total.ingresos}|${r.total.gastos}", t.titulo, t.mes) +
                    t.tarjetas.map { "${it.titulo}|${it.valor}|${it.signoValor}|${it.color}|${it.renglon}|${it.signoRenglon}|${it.detalle}" })
            }
            "cambios" -> "CAMBIOS " + c.cambiosDesde(num(p.getOrNull(0)))
            "aplicar" -> {
                val r = c.aplicarCambios(JSONArray(resto))
                if (r.ok) "OK ${r.aplicadas} ${r.ignoradas} ${texto(r.aceptadas.joinToString("|"))} ${texto(r.ganadorasLocales.joinToString("|"))}"
                else "NO ${r.error}"
            }
            "pares" -> "PARES ${c.pares().size}"
            "olvidar" -> { c.pares().forEach { c.eliminarPar(it.dispositivo) }; "OK" }
            "dispositivo" -> "DISPOSITIVO ${c.dispositivo}"
            "secuencia" -> "SECUENCIA ${c.secuencia()}"
            "categoria" -> responder(c.crearCategoria(trasPrimero, tipoDe(p[0])))
            "renombrarCat" -> responder(c.renombrarCategoria(num(p[0]), trasPrimero))
            "color" -> responder(c.cambiarColor(num(p[0]), num(p.getOrNull(1)).toInt()))
            "eliminarCat" -> responder(c.eliminarCategoria(num(p[0]), num(p.getOrNull(1))))
            "presupuesto" -> responder(c.fijarPresupuesto(num(p[0]), num(p.getOrNull(1))))
            "idcat" -> "OK ${c.buscarCategoria(trasPrimero, tipoDe(p[0]))?.id ?: 0}"
            "idcuenta" -> "OK ${c.cuentasDinero().lastOrNull { it.nombre == resto }?.id ?: 0}"
            "verCuenta" -> { c.cuentaVista = num(p[0]); "OK" }
            "saldoInicial" -> { c.fijarSaldoInicial(num(p[0])); "OK" }
            "mov" -> {
                val m = Movimiento(id = o.ent("id"), fecha = fecha(o.txt("f")), categoriaId = o.ent("cat"), monto = o.ent("mo"),
                    descripcion = o.txt("d"), cuentaId = o.ent("cu"))
                responder(if (m.id != 0L) c.actualizarMovimiento(m) else c.crearMovimiento(m))
            }
            "eliminar" -> responder(c.eliminarMovimiento(num(p[0])))
            "restaurar" -> responder(c.restaurarMovimiento(num(p[0])))
            "transf" -> responder(c.guardarTransferencia(Transferencia(id = o.ent("id"), fecha = fecha(o.txt("f")), desde = o.ent("de"),
                hasta = o.ent("a"), monto = o.ent("mo"), descripcion = o.txt("d"))))
            "cuenta" -> responder(c.crearCuentaDinero(trasPrimero, num(p[0])))
            "renombrarCuenta" -> responder(c.renombrarCuentaDinero(num(p[0]), trasPrimero))
            "saldoCuenta" -> responder(c.fijarSaldoInicialCuenta(num(p[0]), num(p.getOrNull(1))))
            "eliminarCuenta" -> responder(c.eliminarCuentaDinero(num(p[0]), num(p.getOrNull(1))))
            "fijo" -> responder(c.guardarRecurrente(Recurrente(id = o.ent("id"), categoriaId = o.ent("cat"), cuentaId = o.ent("cu"),
                monto = o.ent("mo"), descripcion = o.txt("d"), dia = o.ent("dia").toInt(), desde = fecha(o.txt("de")),
                hasta = fecha(o.txt("ha")), activo = o.opt("ac") as? Boolean ?: true)))
            "eliminarFijo" -> responder(c.eliminarRecurrente(num(p[0])))
            "generar" -> "OK ${c.generarRecurrentes(fecha(p[0]) ?: LocalDate.MIN)}"
            "importar", "previsualizar" -> {
                val l = leerCsv(JSONArray("[$resto]").getString(0))
                if (!l.ok) "NO ${l.error}"
                else responderImportacion(if (cmd == "importar") c.importar(l.filas) else c.previsualizarImportacion(l.filas), l)
            }
            "csv" -> "CSV " + texto(movimientosACsv(c.movimientos()))
            else -> "NO orden desconocida: $cmd"
        }
    }
}
