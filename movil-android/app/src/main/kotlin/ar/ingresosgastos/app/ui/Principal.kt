// La pantalla de entrada: el período arriba, el saldo y las tarjetas, el aviso de presupuesto y tres pestañas
// (Movimientos, Gráficos, Totales). Lo mismo que la página principal de movil/qml/Main.qml y sus pestañas.
package ar.ingresosgastos.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ar.ingresosgastos.app.Controlador
import ar.ingresosgastos.app.FilaMov
import ar.ingresosgastos.app.FilaTotal
import ar.ingresosgastos.app.fechaTexto
import ar.ingresosgastos.app.nucleo.TextosGastoDiario
import com.sebastian.comun.ui.Linea
import com.sebastian.comun.ui.colores
import kotlinx.coroutines.launch

/** Lo que la pantalla principal le pide a la ventana. */
class AccionesPrincipal(
    val abrirMenu: () -> Unit,
    val abrir: (String) -> Unit,                 // "categorias", "rango"…
    val editar: (FilaMov) -> Unit,
    val nuevo: (Int) -> Unit,                    // 0 ingreso, 1 gasto
    val transferir: () -> Unit,
    val repetir: (FilaMov) -> Unit,
    val repetirTodosLosMeses: (FilaMov) -> Unit,
    val borrar: (Long) -> Unit,                  // sin preguntar: el aviso ofrece «Deshacer»
)

@Composable
fun PantallaPrincipal(c: Controlador, puntoMenu: Boolean, a: AccionesPrincipal, paginas: PagerState, lista: LazyListState) {
    val alcance = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().imePadding()) {
        BarraPeriodo(c, puntoMenu, a)

        // Saldo de la cuenta y tarjetas del período
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (c.listaCuentas.size > 1) "Saldo de" else "Saldo de la cuenta", color = colores.tintaSecundaria)
                // Con más de una cuenta: cuál mirar (o todas)
                if (c.listaCuentas.size > 1) {
                    val opciones = listOf(0L to "Todas") + c.listaCuentas.map { it.id to it.nombre }
                    Combo(opciones.map { it.second }, opciones.indexOfFirst { it.first == c.cuentaVista }.coerceAtLeast(0),
                        { i -> c.fijarCuentaVista(opciones[i].first) }, Modifier.weight(1f))
                } else Spacer(Modifier.weight(1f))
                Text(c.saldoTexto, Modifier.clickable { c.avisar(c.saldoAyuda) }, color = colorMonto(c.saldoSigno),
                    fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tarjeta("Ingresos", c.ingresosTexto, c.ingresosSigno, colorSerie(0), c.ingresosComparacion, c.ingresosComparacionSigno, Modifier.weight(1f))
                Tarjeta("Gastos", c.gastosTexto, c.gastosSigno, colorSerie(1), c.gastosComparacion, c.gastosComparacionSigno, Modifier.weight(1f))
                Tarjeta("Resultado", c.resultadoTexto, c.resultadoSigno, Color.Transparent, c.resultadoComparacion, 0, Modifier.weight(1f))
            }
            if (c.gastoHoy.monto.isNotEmpty()) TarjetaHoy(c.gastoHoy)
            if (c.resumen.titulo.isNotEmpty())
                FilaResumen(c.resumen.titulo, { a.abrir("resumen") }, if (c.resumenEsAviso) c::resumenVisto else null)
        }

        // Aviso de presupuesto (tocar abre las categorías, donde se cambia). Pasado: naranja fuerte; solo cerca (80 %): amarillo
        if (c.avisoPresupuesto.isNotEmpty()) {
            val o = colores.oscuro
            Row(Modifier.fillMaxWidth().background(if (c.presupuestoPasado) Color(if (o) 0xFF5A2A1A else 0xFFFDE0D0)
                    else Color(if (o) 0xFF4A3D12 else 0xFFFDF0C8)).clickable { a.abrir("categorias") }.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.WarningAmber, null, Modifier.size(20.dp), tint = colores.naranja)
                Text(c.avisoPresupuesto, Modifier.weight(1f), color = colores.tinta)
            }
        }

        TabRow(paginas.currentPage, containerColor = colores.superficie, contentColor = colores.azul) {
            listOf("Movimientos", "Gráficos", "Totales").forEachIndexed { i, t ->
                Tab(paginas.currentPage == i, { alcance.launch { paginas.animateScrollToPage(i) } },
                    text = { Text(t, color = if (paginas.currentPage == i) colores.azul else colores.tintaSecundaria) })
            }
        }
        HorizontalPager(paginas, Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.Top) { p ->
            when (p) {
                0 -> PestanaMovimientos(c, a, lista)
                1 -> PestanaGraficos(c)
                else -> PestanaTotales(c)
            }
        }
    }
}

/** Barra azul: menú, ‹ período ▾ ›, y sincronizar si hay PC. */
@Composable
private fun BarraPeriodo(c: Controlador, puntoMenu: Boolean, a: AccionesPrincipal) {
    var menuVista by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().background(colores.barra).statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box {
            IconoBarra(Icons.Filled.Menu, "Menú", alTocar = a.abrirMenu)
            if (puntoMenu)
                Box(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp).size(9.dp).clip(CircleShape)
                    .background(Color(0xFFFF9800)))
        }
        IconoBarra(Icons.Filled.ChevronLeft, "Anterior", c.navegable) { c.anterior() }
        Box(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { menuVista = true }.padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Text(c.periodoTexto, Modifier.weight(1f, fill = false), color = Color.White, fontSize = 18.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Filled.ArrowDropDown, null, tint = Color.White)
            }
            DropdownMenu(menuVista, { menuVista = false }, containerColor = colores.superficie) {
                @Composable fun item(t: String, habilitado: Boolean = true, accion: () -> Unit) =
                    DropdownMenuItem({ Text(t, color = colores.tinta) }, { menuVista = false; accion() }, enabled = habilitado)
                item("Ver un mes") { c.fijarVista(0) }
                item("Ver un año") { c.fijarVista(1) }
                item("Ver todo") { c.fijarVista(2) }
                item("Entre fechas…") { a.abrir("rango") }
                HorizontalDivider(color = colores.borde)
                item("Ir a hoy", c.navegable) { c.hoy() }
            }
        }
        IconoBarra(Icons.Filled.ChevronRight, "Siguiente", c.navegable) { c.siguiente() }
        if (c.pcEmparejada) {
            if (c.sincronizando)
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
                }
            else IconoBarra(Icons.Filled.Sync, "Sincronizar con la PC") { c.sincronizar() }
        }
    }
}

/** «Hoy podés gastar»: el monto y cuánto queda; al tocarla muestra de dónde sale la cuenta. */
@Composable
private fun TarjetaHoy(t: TextosGastoDiario) {
    var abierta by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(colores.superficie)
        .border(1.dp, colores.borde, RoundedCornerShape(6.dp)).clickable { abierta = !abierta }
        .padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Hoy podés gastar", fontSize = 12.sp, color = colores.tintaSecundaria)
                Text(t.detalle, fontSize = 12.sp, color = colores.tintaSecundaria)
            }
            Text(t.monto, color = colorMonto(t.signo), fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        if (abierta) Text(t.ayuda, fontSize = 12.sp, color = colores.tinta)
    }
}

/** «Tu noviembre en cinco tarjetas»: al tocarlo se abre; alCerrar (la ×) solo en el aviso del mes que acaba de cerrar. */
@Composable
private fun FilaResumen(titulo: String, alVer: () -> Unit, alCerrar: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(colores.superficie)
        .border(1.dp, colores.borde, RoundedCornerShape(6.dp)).clickable(onClick = alVer).heightIn(min = 44.dp)
        .padding(start = 10.dp, end = if (alCerrar == null) 10.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(titulo, Modifier.weight(1f), fontSize = 14.sp, color = colores.tinta)
        Text("Ver", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = colores.azul)
        if (alCerrar != null)
            IconButton(alCerrar, Modifier.size(44.dp)) {
                Icon(Icons.Filled.Close, "No mostrar más este aviso", Modifier.size(18.dp), tint = colores.tintaApagada)
            }
    }
}

/** Tarjeta chica del período: título, monto y una rayita del color de la serie (Tarjeta.qml). */
@Composable
private fun Tarjeta(titulo: String, valor: String, signo: Int, marca: Color, detalle: String, signoDetalle: Int, modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(6.dp)).background(colores.superficie).border(1.dp, colores.borde, RoundedCornerShape(6.dp))) {
        Box(Modifier.matchParentSize().padding(1.dp)) {   // rayita de color a la izquierda (como en la PC)
            Box(Modifier.fillMaxHeight().width(4.dp).clip(RoundedCornerShape(2.dp)).background(marca))
        }
        Column(Modifier.padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(titulo, fontSize = 12.sp, color = colores.tintaSecundaria)
            // Los montos grandes se achican, nunca se cortan
            var tamano by remember(valor) { mutableFloatStateOf(15f) }
            Text(valor, color = colorMonto(signo), fontSize = tamano.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                onTextLayout = { if (it.hasVisualOverflow && tamano > 9f) tamano -= 1f })
            if (detalle.isNotEmpty())
                Text(detalle, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (signoDetalle != 0) colorMonto(signoDetalle) else colores.tintaApagada)
        }
    }
}

// ====================================================================== Movimientos

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PestanaMovimientos(c: Controlador, a: AccionesPrincipal, estadoLista: LazyListState) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(c.busqueda, c::fijarBusqueda, Modifier.weight(1f), singleLine = true,
                placeholder = { Text("Buscar (también #etiqueta, >20000)…", color = colores.tintaApagada, maxLines = 1,
                    overflow = TextOverflow.Ellipsis) },
                trailingIcon = if (c.busqueda.isNotEmpty()) ({
                    IconButton({ c.fijarBusqueda("") }) { Icon(Icons.Filled.Close, "Limpiar la búsqueda", tint = colores.tintaSecundaria) }
                }) else null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
                    imeAction = ImeAction.Search),
                shape = RoundedCornerShape(10.dp))
            Combo(listOf("Todos", "Ingresos", "Gastos", "Transferencias"), c.filtroTipo, c::fijarFiltroTipo, Modifier.width(150.dp))
        }

        Box(Modifier.weight(1f)) {
            val lista = c.movimientos
            if (lista.isEmpty()) {
                val filtrando = c.busqueda.isNotEmpty() || c.filtroTipo != 0
                Vacio(if (filtrando) Icons.Filled.Search else Icons.Filled.Payments,
                    if (filtrando) "Nada coincide con la búsqueda" else "No hay movimientos en ${c.periodoTexto}",
                    if (filtrando) "Probá con otra palabra, una categoría o un monto." else "Cargá el primero con el botón de abajo.",
                    Modifier.align(Alignment.Center))
            } else {
                LazyColumn(Modifier.fillMaxSize(), state = estadoLista) {
                    var diaAnterior = ""
                    for (m in lista) {
                        if (m.dia != diaAnterior) {
                            val dia = m.dia
                            item(key = "d$dia") {
                                Text(fechaTexto(dia), Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp), fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold, color = colores.tintaSecundaria)
                            }
                            diaAnterior = dia
                        }
                        item(key = m.id) { RenglonMovimiento(m, a) }
                    }
                }
            }
        }

        Text(c.cantidadTexto, Modifier.fillMaxWidth().padding(bottom = 4.dp), textAlign = TextAlign.Center, fontSize = 12.sp,
            color = colores.tintaApagada)
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BotonAzul("+ Ingreso", Modifier.weight(1f)) { a.nuevo(0) }
            BotonAzul("− Gasto", Modifier.weight(1f)) { a.nuevo(1) }
            if (c.listaCuentas.size > 1) BotonClaro("Transferir", Modifier.weight(1f)) { a.transferir() }   // con una sola cuenta no hay a dónde
        }
    }
}

/** Un movimiento: tocarlo lo edita; mantenerlo apretado, más opciones. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RenglonMovimiento(m: FilaMov, a: AccionesPrincipal) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.fillMaxWidth().height(60.dp).combinedClickable(onLongClick = { menu = true }) { a.editar(m) }
            .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(colorSerie(m.color)))
            Column(Modifier.weight(1f)) {
                Text(m.categoria, fontSize = 15.sp, color = colores.tinta, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (m.descripcion.isNotEmpty())
                    Text(m.descripcion, fontSize = 13.sp, color = colores.tintaSecundaria, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // Una transferencia no es ingreso ni gasto: el monto en el color normal
            Text(m.montoTexto, fontSize = 15.sp, fontWeight = if (m.ingreso && !m.transferencia) FontWeight.Bold else FontWeight.Normal,
                color = colorMonto(if (m.transferencia) 0 else if (m.ingreso) 1 else -1))
        }
        DropdownMenu(menu, { menu = false }, containerColor = colores.superficie) {
            DropdownMenuItem({ Text("Editar", color = colores.tinta) }, { menu = false; a.editar(m) })
            DropdownMenuItem({ Text("Repetir con fecha de hoy", color = colores.tinta) }, { menu = false; a.repetir(m) })
            DropdownMenuItem({ Text("Repetir todos los meses") }, { menu = false; a.repetirTodosLosMeses(m) },   // los fijos son ingresos o gastos
                enabled = !m.transferencia, colors = MenuDefaults.itemColors(textColor = colores.tinta))
            DropdownMenuItem({ Text("Eliminar", color = colores.tinta) }, { menu = false; a.borrar(m.id) })
        }
    }
}

/** Lista vacía: ícono, título y explicación. */
@Composable
private fun Vacio(icono: ImageVector, titulo: String, texto: String, modifier: Modifier) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icono, null, Modifier.size(48.dp), tint = colores.tintaApagada)
        Text(titulo, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colores.tinta, textAlign = TextAlign.Center)
        Text(texto, color = colores.tintaSecundaria, textAlign = TextAlign.Center)
    }
}

// ====================================================================== Gráficos

@Composable
private fun PestanaGraficos(c: Controlador) {
    val barras = c.barras
    var marcada by remember(barras) { mutableIntStateOf(-1) }
    val porGastos = remember(c.tortaGastos) { porcionesDe(c.tortaGastos.totales) }
    val porIngresos = remember(c.tortaIngresos) { porcionesDe(c.tortaIngresos.totales) }
    var gasto by remember(porGastos) { mutableIntStateOf(-1) }
    var ingreso by remember(porIngresos) { mutableIntStateOf(-1) }
    val unidad = if (c.vista == 2) "año" else "mes"
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GraficoBarras(barras, marcada, { g -> marcada = if (g == marcada) -1 else g }, Modifier.fillMaxWidth().height(250.dp))
        // Lo que se tocó: los números y un botón para ir a ese mes
        if (marcada >= 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(detalleBarra(barras, marcada), Modifier.weight(1f), fontSize = 13.sp, color = colores.tinta)
                TextButton({ c.irAPeriodo(marcada) }, colors = ButtonDefaults.textButtonColors(contentColor = colores.azul)) {
                    Text(if (c.vista == 2) "Ver año" else "Ver mes")
                }
            }
        } else Text("Tocá un $unidad para ver sus números", Modifier.fillMaxWidth(), fontSize = 12.sp, color = colores.tintaApagada,
            textAlign = TextAlign.Center)

        GraficoTorta(c.tortaGastos.titulo, c.tortaGastos.vacio, porGastos, gasto, { i -> gasto = if (i == gasto) -1 else i })
        if (gasto >= 0) Text(detallePorcion(porGastos, gasto), fontSize = 13.sp, color = colores.tinta)
        GraficoTorta(c.tortaIngresos.titulo, c.tortaIngresos.vacio, porIngresos, ingreso, { i -> ingreso = if (i == ingreso) -1 else i })
        if (ingreso >= 0) Text(detallePorcion(porIngresos, ingreso), fontSize = 13.sp, color = colores.tinta)
        Spacer(Modifier.navigationBarsPadding())
    }
}

// ====================================================================== Totales

@Composable
private fun PestanaTotales(c: Controlador) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Titulo("Por categoría — ${c.periodoTexto}")
        for (f in c.totalesCategorias) {
            Row(Modifier.fillMaxWidth().padding(top = if (f.clase == "titulo") 8.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (f.clase == "cat") Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(colorSerie(f.color)))
                val negrita = if (f.clase == "titulo") FontWeight.Bold else FontWeight.Normal
                Text(f.nombre, Modifier.weight(1f), fontSize = 15.sp, fontWeight = negrita, color = colores.tinta, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Text(f.total, fontSize = 15.sp, fontWeight = negrita, color = colorMonto(f.signo))
                Text(f.pct, Modifier.width(52.dp), fontSize = 13.sp, color = colores.tintaApagada, textAlign = TextAlign.End)
                if (c.vista != 2)   // contra el período anterior: "+12 %" (en gastos, subir va en rojo)
                    Text(f.antes, Modifier.width(48.dp), fontSize = 12.sp, textAlign = TextAlign.End,
                        color = if (f.signoAntes != 0) colorMonto(f.signoAntes) else colores.tintaApagada)
            }
        }

        if (c.totalesEtiquetas.isNotEmpty()) {
            Titulo("Etiquetas")
            Text("Las palabras con # en la descripción (por ejemplo #vacaciones).", fontSize = 12.sp, color = colores.tintaApagada)
            for (e in c.totalesEtiquetas) {
                Column(Modifier.fillMaxWidth()) {
                    Row {
                        Text(e.nombre, Modifier.weight(1f), fontSize = 15.sp, color = colores.tinta, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(e.total, fontSize = 15.sp, color = colorMonto(e.signo))
                    }
                    Text(e.detalle, fontSize = 12.sp, color = colores.tintaSecundaria, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        Titulo(c.tituloMeses)
        for (f in c.totalesMeses) FilaPeriodo(f)
        Titulo("Por año")
        for (f in c.totalesAnios) FilaPeriodo(f)
        Spacer(Modifier.navigationBarsPadding().height(16.dp))
    }
}

@Composable
private fun Titulo(texto: String) {
    Text(texto, Modifier.padding(top = 12.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colores.tinta)
}

/** Renglón de mes o año: nombre y saldo arriba, ingresos y gastos abajo. */
@Composable
private fun FilaPeriodo(f: FilaTotal) {
    val negrita = if (f.marcado || f.total) FontWeight.Bold else FontWeight.Normal
    val verde = colorMonto(1)
    val rojo = colorMonto(-1)
    fun color(s: Int) = if (s > 0) verde else if (s < 0) rojo else null
    Column(Modifier.fillMaxWidth()) {
        Row {
            Text(f.nombre, Modifier.weight(1f), fontSize = 15.sp, fontWeight = negrita, color = colores.tinta)
            Text(f.saldo, fontSize = 15.sp, fontWeight = negrita, color = colorMonto(f.signo))
        }
        Text(buildAnnotatedString {
            append("Ingresos ")
            color(f.signoIngresos)?.let { withStyle(SpanStyle(color = it)) { append(f.ingresos) } } ?: append(f.ingresos)
            append("   ·   Gastos ")
            color(f.signoGastos)?.let { withStyle(SpanStyle(color = it)) { append(f.gastos) } } ?: append(f.gastos)
        }, fontSize = 12.sp, color = colores.tintaSecundaria, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Linea(Modifier.padding(top = 6.dp))
    }
}
