// Las páginas del menú: categorías y presupuestos, cuentas y movimientos fijos
// (PaginaCategorias.qml, PaginaCuentas.qml y PaginaFijos.qml).
package ar.ingresosgastos.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ar.ingresosgastos.app.Controlador
import ar.ingresosgastos.app.FilaCategoria
import ar.ingresosgastos.app.FilaCuenta
import ar.ingresosgastos.app.FormFijo
import com.sebastian.comun.ui.Dialogo
import com.sebastian.comun.ui.Linea
import com.sebastian.comun.ui.colores

/** Opción de un menú desplegable. */
@Composable
private fun Opcion(texto: String, habilitada: Boolean = true, alTocar: () -> Unit) {
    DropdownMenuItem({ Text(texto) }, alTocar, enabled = habilitada, colors = MenuDefaults.itemColors(textColor = colores.tinta))
}

// ====================================================================== categorías

/** Categorías: agregar, renombrar, cambiar el color, presupuesto y eliminar (pasando los movimientos a otra). */
@Composable
fun PantallaCategorias(c: Controlador, alVolver: () -> Unit) {
    var tipo by remember { mutableIntStateOf(1) }              // 1 = gastos, 0 = ingresos
    val lista = remember(tipo, c.revision) { c.categorias(tipo) }
    var elegida by remember { mutableStateOf<FilaCategoria?>(null) }
    var menu by remember { mutableLongStateOf(-1L) }
    var dialogo by remember { mutableStateOf("") }               // nueva, renombrar, color, presupuesto, eliminar
    fun mostrar(e: String) { if (e.isNotEmpty()) c.avisar(e) }

    Pagina("Categorías", alVolver) {
        TabRow(if (tipo == 1) 0 else 1, containerColor = colores.superficie, contentColor = colores.azul) {
            listOf("Gastos", "Ingresos").forEachIndexed { i, t ->
                val sel = (if (tipo == 1) 0 else 1) == i
                Tab(sel, { tipo = if (i == 0) 1 else 0 }, text = { Text(t, color = if (sel) colores.azul else colores.tintaSecundaria) })
            }
        }
        LazyColumn(Modifier.weight(1f)) {
            items(lista, key = { it.id }) { k ->
                Box {
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { elegida = k; menu = k.id }.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(14.dp).clip(RoundedCornerShape(3.dp)).background(colorSerie(k.colorIndice)))
                        Text(k.nombre, Modifier.weight(1f), fontSize = 15.sp, color = colores.tinta, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text((if (k.movimientos == 1) "1 movimiento" else "${k.movimientos} movimientos") +
                            (if (k.presupuesto.isNotEmpty()) "\nPresupuesto $ ${k.presupuesto}" else ""),
                            fontSize = 12.sp, color = colores.tintaApagada, textAlign = TextAlign.End)
                    }
                    DropdownMenu(menu == k.id, { menu = -1 }, containerColor = colores.superficie) {
                        Opcion("Renombrar") { menu = -1; dialogo = "renombrar" }
                        Opcion("Cambiar color") { menu = -1; dialogo = "color" }
                        if (tipo == 1) Opcion("Presupuesto por mes") { menu = -1; dialogo = "presupuesto" }
                        Opcion("Eliminar", lista.size > 1) { menu = -1; dialogo = "eliminar" }
                    }
                }
            }
        }
        BotonAzul(if (tipo == 1) "+ Agregar categoría de gastos" else "+ Agregar categoría de ingresos",
            Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp)) { dialogo = "nueva" }
    }

    val k = elegida
    when (dialogo) {
        "nueva" -> DialogoCampo("Nueva categoría", "", ayuda = "Nombre", alAceptar = { n ->
            dialogo = ""; val r = c.crearCategoria(n, tipo); mostrar(if (r.ok) "" else r.error) }, alCancelar = { dialogo = "" })
        "renombrar" -> if (k != null) DialogoCampo("Renombrar «${k.nombre}»", k.nombre, ayuda = "Nombre",
            alAceptar = { n -> dialogo = ""; mostrar(c.renombrarCategoria(k.id, n)) }, alCancelar = { dialogo = "" })
        "color" -> if (k != null) Dialogo("Color de «${k.nombre}»", aceptar = "Cancelar", cancelar = null,
            alAceptar = { dialogo = "" }, alCancelar = { dialogo = "" }) {
            val colores8 = paleta()
            for (fila in 0 until 2) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (col in 0 until 4) {
                    val i = fila * 4 + col
                    Box(Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)).background(colores8[i])
                        .border(if (i == k.colorIndice) 3.dp else 0.dp, colores.tinta, RoundedCornerShape(8.dp))
                        .clickable { dialogo = ""; mostrar(c.cambiarColor(k.id, i)) })
                }
            }
        }
        "presupuesto" -> if (k != null) DialogoCampo("Presupuesto de «${k.nombre}»", k.presupuesto, ayuda = "150.000",
            explicacion = "¿Cuánto pensás gastar por mes? Vacío = sin presupuesto. Si te pasás, la pantalla principal avisa.",
            teclado = KeyboardType.Decimal, alAceptar = { t -> dialogo = ""; mostrar(c.fijarPresupuesto(k.id, t)) },
            alCancelar = { dialogo = "" })
        "eliminar" -> if (k != null) {
            val otras = lista.filter { it.id != k.id }
            var destino by remember { mutableIntStateOf(otras.indexOfLast { it.nombre.contains("Varios") }.coerceAtLeast(0)) }
            Dialogo("Eliminar «${k.nombre}»", aceptar = "Aceptar", cancelar = "Cancelar", alAceptar = {
                dialogo = ""
                mostrar(c.eliminarCategoria(k.id, if (k.movimientos > 0) otras.getOrNull(destino)?.id ?: 0L else 0L))
            }, alCancelar = { dialogo = "" }) {
                Text(if (k.movimientos > 0) "Tiene ${k.movimientos} movimiento(s). ¿A qué categoría los paso?" else "¿Eliminar esta categoría?",
                    color = colores.tinta)
                if (k.movimientos > 0) Combo(otras.map { it.nombre }, destino, { destino = it }, Modifier.fillMaxWidth())
            }
        }
    }
}

// ====================================================================== cuentas

/** Cuentas de dinero: efectivo, banco, Mercado Pago… Agregar, renombrar, saldo inicial y eliminar. */
@Composable
fun PantallaCuentas(c: Controlador, alVolver: () -> Unit) {
    var elegida by remember { mutableStateOf<FilaCuenta?>(null) }
    var menu by remember { mutableLongStateOf(-1L) }
    var dialogo by remember { mutableStateOf("") }
    fun mostrar(e: String) { if (e.isNotEmpty()) c.avisar(e) }

    Pagina("Cuentas", alVolver) {
        Text("Dónde está la plata. Cada movimiento va en una cuenta; arriba, en la pantalla principal, se puede mirar una sola o todas.",
            Modifier.padding(12.dp), color = colores.tintaSecundaria)
        LazyColumn(Modifier.weight(1f)) {
            items(c.listaCuentas, key = { it.id }) { k ->
                Box {
                    Row(Modifier.fillMaxWidth().clickable { elegida = k; menu = k.id }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(k.nombre + (if (k.principal && k.nombre != "Principal") " (principal)" else ""), fontSize = 16.sp,
                                fontWeight = FontWeight.Bold, color = colores.tinta)
                            Text("${k.movimientos} movimiento(s) · saldo inicial $ ${k.saldoInicial}", fontSize = 12.sp, color = colores.tintaApagada)
                        }
                        Text(k.saldo, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colorMonto(k.signo))
                    }
                    DropdownMenu(menu == k.id, { menu = -1 }, containerColor = colores.superficie) {
                        Opcion("Renombrar") { menu = -1; dialogo = "renombrar" }
                        Opcion("Saldo inicial") { menu = -1; dialogo = "saldo" }
                        Opcion("Eliminar", !k.principal) { menu = -1; dialogo = "eliminar" }
                    }
                }
            }
        }
        BotonAzul("+ Agregar cuenta", Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp)) { dialogo = "nueva" }
    }

    val k = elegida
    when (dialogo) {
        "nueva" -> {
            var nombre by remember { mutableStateOf("") }
            var saldo by remember { mutableStateOf("") }
            Dialogo("Nueva cuenta", aceptar = "Aceptar", cancelar = "Cancelar",
                alAceptar = { dialogo = ""; mostrar(c.crearCuenta(nombre, saldo)) }, alCancelar = { dialogo = "" }) {
                CampoTexto(nombre, { nombre = it }, Modifier.fillMaxWidth(), ayuda = "Nombre (Banco, Mercado Pago…)")
                CampoTexto(saldo, { saldo = it }, Modifier.fillMaxWidth(), ayuda = "Saldo inicial (opcional)", teclado = KeyboardType.Decimal)
            }
        }
        "renombrar" -> if (k != null) DialogoCampo("Renombrar cuenta", k.nombre,
            alAceptar = { n -> dialogo = ""; mostrar(c.renombrarCuenta(k.id, n)) }, alCancelar = { dialogo = "" })
        "saldo" -> if (k != null) DialogoCampo("Saldo inicial de «${k.nombre}»", k.saldoInicial,
            explicacion = "Plata que había antes del primer movimiento cargado. Puede ser negativo.", teclado = KeyboardType.Decimal,
            alAceptar = { t -> dialogo = ""; mostrar(c.fijarSaldoInicialCuenta(k.id, t)) }, alCancelar = { dialogo = "" })
        "eliminar" -> if (k != null) {
            val otras = c.listaCuentas.filter { it.id != k.id }
            var destino by remember { mutableIntStateOf(0) }
            Dialogo("Eliminar «${k.nombre}»", aceptar = "Aceptar", cancelar = "Cancelar", alAceptar = {
                dialogo = ""
                mostrar(c.eliminarCuenta(k.id, if (k.movimientos > 0) otras.getOrNull(destino)?.id ?: 0L else 0L))
            }, alCancelar = { dialogo = "" }) {
                Text(if (k.movimientos > 0) "Tiene ${k.movimientos} movimiento(s). ¿A qué cuenta los paso?" else "¿Eliminar esta cuenta?",
                    color = colores.tinta)
                if (k.movimientos > 0) Combo(otras.map { it.nombre }, destino, { destino = it }, Modifier.fillMaxWidth())
            }
        }
    }
}

// ====================================================================== movimientos fijos

/** Movimientos fijos: se cargan solos todos los meses (sueldo, alquiler, internet…). */
@Composable
fun PantallaFijos(c: Controlador, alVolver: () -> Unit, alEditar: (FormFijo) -> Unit) {
    Pagina("Movimientos fijos", alVolver) {
        Text("Se cargan solos el día indicado de cada mes (al abrir la app). Si borrás uno de los que se cargaron, no vuelve. " +
            "También se crean desde un movimiento: mantenerlo apretado → «Repetir todos los meses».",
            Modifier.padding(12.dp), color = colores.tintaSecundaria)
        Box(Modifier.weight(1f)) {
            if (c.fijos.isEmpty())
                Text("Todavía no hay movimientos fijos.", Modifier.fillMaxWidth().padding(24.dp).align(Alignment.Center),
                    color = colores.tintaApagada, textAlign = TextAlign.Center)
            LazyColumn(Modifier.fillMaxSize()) {
                items(c.fijos, key = { it.id }) { f ->
                    Row(Modifier.fillMaxWidth().clickable { c.fijo(f.id)?.let(alEditar) }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(f.descripcion.ifEmpty { f.categoria }, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colores.tinta,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Día ${f.dia} · ${f.categoria}" + (if (f.activo) "" else " · pausado") +
                                (if (c.listaCuentas.size > 1) " · ${f.cuenta}" else ""), fontSize = 12.sp, color = colores.tintaApagada)
                        }
                        Text(f.montoTexto, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colores.tinta)
                    }
                    Linea()
                }
            }
        }
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BotonClaro("+ Ingreso fijo", Modifier.weight(1f)) { alEditar(c.nuevoFijo(0)) }
            BotonAzul("+ Gasto fijo", Modifier.weight(1f)) { alEditar(c.nuevoFijo(1)) }
        }
    }
}
