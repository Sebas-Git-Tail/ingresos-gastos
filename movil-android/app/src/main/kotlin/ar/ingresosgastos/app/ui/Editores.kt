// Cargar o editar un ingreso o gasto, una transferencia entre cuentas o un movimiento fijo
// (EditorMovimiento.qml, EditorTransferencia.qml y EditorFijo.qml).
package ar.ingresosgastos.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ar.ingresosgastos.app.Controlador
import ar.ingresosgastos.app.FilaCategoria
import ar.ingresosgastos.app.FormFijo
import ar.ingresosgastos.app.FormMovimiento
import ar.ingresosgastos.app.FormTransferencia
import ar.ingresosgastos.app.fechaTexto
import ar.ingresosgastos.app.hoyIso
import com.sebastian.comun.ui.colores

/** Lista desplegable con un cuadradito de color en cada opción (las categorías). */
@Composable
fun ComboColores(opciones: List<Pair<String, Color>>, elegida: Int, alElegir: (Int) -> Unit, modifier: Modifier = Modifier) {
    var abierto by remember { mutableStateOf(false) }
    @Composable fun renglon(texto: String, color: Color, m: Modifier) {
        Row(m, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(color))
            Text(texto, Modifier.weight(1f), color = colores.tinta, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Box(modifier) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).background(colores.superficie)
            .border(1.dp, colores.borde, RoundedCornerShape(10.dp)).clickable { abierto = true }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            val o = opciones.getOrNull(elegida)
            if (o != null) renglon(o.first, o.second, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
            Icon(Icons.Filled.ArrowDropDown, null, tint = colores.tintaSecundaria)
        }
        DropdownMenu(abierto, { abierto = false }, containerColor = colores.superficie) {
            opciones.forEachIndexed { i, (texto, color) ->
                DropdownMenuItem({ renglon(texto, color, Modifier) }, { abierto = false; alElegir(i) })
            }
        }
    }
}

/** Si no se pide una (o ya no está): la inicial y no la primera de la lista, que por orden alfabético sería una de «Varios». */
private fun elegirCategoria(lista: List<FilaCategoria>, pedida: Long, inicial: Long): Long =
    (lista.firstOrNull { it.id == pedida } ?: lista.firstOrNull { it.id == inicial } ?: lista.firstOrNull())?.id ?: 0L

@Composable
private fun TextoError(error: String) {
    if (error.isNotEmpty()) Text(error, color = ROJO_ERROR)
}

/** Un ingreso o gasto. [alReemplazar]: «Repetir» cambia este editor por uno nuevo con los mismos datos. */
@Composable
fun EditorMovimiento(c: Controlador, datos: FormMovimiento, alVolver: () -> Unit, alReemplazar: (FormMovimiento) -> Unit) {
    val nuevo = datos.id == 0L
    var tipo by remember { mutableIntStateOf(datos.tipo) }
    var fechaIso by remember { mutableStateOf(datos.fechaIso.ifEmpty { hoyIso() }) }
    var monto by remember { mutableStateOf(datos.monto) }
    var descripcion by remember { mutableStateOf(datos.descripcion) }
    var cuentaId by remember { mutableLongStateOf(datos.cuentaId) }
    var error by remember { mutableStateOf("") }
    var calendario by remember { mutableStateOf(false) }
    var nuevaCategoria by remember { mutableStateOf(false) }
    val categorias = remember(tipo, c.revision) { c.categorias(tipo) }
    var categoriaId by remember { mutableLongStateOf(elegirCategoria(c.categorias(datos.tipo), datos.categoriaId, c.categoriaInicial(datos.tipo))) }
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (nuevo) runCatching { foco.requestFocus() } }

    fun cambiarTipo(t: Int) {
        if (t == tipo) return
        tipo = t
        categoriaId = elegirCategoria(c.categorias(t), -1, c.categoriaInicial(t))
    }

    val titulo = if (!nuevo) "Editar movimiento" else if (tipo == 0) "Nuevo ingreso" else "Nuevo gasto"
    Pagina(titulo, alVolver, acciones = {
        if (!nuevo) {
            BotonBarra("Repetir") { c.repetir(datos.id)?.let(alReemplazar) }
            IconoBarra(Icons.Filled.Delete, "Eliminar") { alVolver(); c.borrar(datos.id) }   // sin preguntar: el aviso ofrece «Deshacer»
        }
    }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TabRow(tipo, containerColor = colores.superficie, contentColor = colores.azul) {
                listOf("Ingreso", "Gasto").forEachIndexed { i, t ->
                    Tab(tipo == i, { cambiarTipo(i) }, text = { Text(t, color = if (tipo == i) colores.azul else colores.tintaSecundaria) })
                }
            }

            Rotulo("Monto ($)")
            CampoTexto(monto, { monto = it; error = "" }, Modifier.fillMaxWidth(), ayuda = "Ej.: 15.430,50",
                teclado = KeyboardType.Decimal, tamano = 24, foco = foco, alineadoDerecha = true)

            Rotulo("Categoría")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ComboColores(categorias.map { it.nombre to colorSerie(it.colorIndice) }, categorias.indexOfFirst { it.id == categoriaId },
                    { i -> categoriaId = categorias[i].id }, Modifier.weight(1f))
                BotonClaro("+", Modifier.width(56.dp), tamano = 20) { nuevaCategoria = true }
            }

            Rotulo("Fecha")
            BotonFecha(fechaTexto(fechaIso), Modifier.fillMaxWidth()) { calendario = true }

            Rotulo("Descripción")
            CampoTexto(descripcion, { descripcion = it }, Modifier.fillMaxWidth(), ayuda = "Opcional")

            // Con una sola cuenta no hace falta elegir
            if (c.listaCuentas.size > 1) {
                Rotulo("Cuenta")
                Combo(c.listaCuentas.map { it.nombre }, c.listaCuentas.indexOfFirst { it.id == cuentaId }.coerceAtLeast(0),
                    { i -> cuentaId = c.listaCuentas[i].id }, Modifier.fillMaxWidth())
            }

            TextoError(error)
            BotonAzul("Guardar", Modifier.fillMaxWidth().padding(top = 8.dp)) {
                val cuenta = if (c.listaCuentas.any { it.id == cuentaId }) cuentaId else c.listaCuentas.firstOrNull()?.id ?: 0L
                val e = c.guardarMovimiento(FormMovimiento(datos.id, tipo, fechaIso, categoriaId, monto, descripcion, cuenta))
                if (e.isEmpty()) alVolver() else error = e
            }
        }
    }

    if (calendario) SelectorFecha(fechaIso, { fechaIso = it; calendario = false }, { calendario = false })
    if (nuevaCategoria) {
        DialogoCampo(if (tipo == 0) "Nueva categoría de ingresos" else "Nueva categoría de gastos", "", ayuda = "Nombre",
            alAceptar = { nombre ->
                nuevaCategoria = false
                val r = c.crearCategoria(nombre, tipo)
                if (r.ok) categoriaId = r.id else error = r.error
            }, alCancelar = { nuevaCategoria = false })
    }
}

/**
 * Una transferencia entre cuentas: plata que pasa de una cuenta a otra (no es ingreso ni gasto; solo cambia el
 * saldo de cada cuenta).
 */
@Composable
fun EditorTransferencia(c: Controlador, datos: FormTransferencia, alVolver: () -> Unit, alReemplazar: (FormTransferencia) -> Unit) {
    val nueva = datos.id == 0L
    // Las cuentas de cuando se abrió: si la lista cambia mientras tanto (llegó una sincronización), los combos no vuelven a la primera
    val cuentas = remember { c.listaCuentas }
    var desde by remember { mutableLongStateOf(cuentas.firstOrNull { it.id == datos.desdeCuenta }?.id ?: cuentas.firstOrNull()?.id ?: 0L) }
    var hasta by remember { mutableLongStateOf(cuentas.firstOrNull { it.id == datos.hastaCuenta }?.id ?: cuentas.firstOrNull()?.id ?: 0L) }
    var monto by remember { mutableStateOf(datos.monto) }
    var fechaIso by remember { mutableStateOf(datos.fechaIso.ifEmpty { hoyIso() }) }
    var descripcion by remember { mutableStateOf(datos.descripcion) }
    var error by remember { mutableStateOf("") }
    var calendario by remember { mutableStateOf(false) }
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (nueva) runCatching { foco.requestFocus() } }

    Pagina(if (nueva) "Nueva transferencia" else "Editar transferencia", alVolver, acciones = {
        if (!nueva) {
            BotonBarra("Repetir") { c.repetirTransferencia(datos.id)?.let(alReemplazar) }
            IconoBarra(Icons.Filled.Delete, "Eliminar") { alVolver(); c.borrar(datos.id) }
        }
    }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("No cuenta como ingreso ni como gasto: solo pasa la plata de una cuenta a la otra.", color = colores.tintaSecundaria)
            Rotulo("Sale de")
            Combo(cuentas.map { it.nombre }, cuentas.indexOfFirst { it.id == desde }.coerceAtLeast(0), { desde = cuentas[it].id },
                Modifier.fillMaxWidth())
            Rotulo("Entra en")
            Combo(cuentas.map { it.nombre }, cuentas.indexOfFirst { it.id == hasta }.coerceAtLeast(0), { hasta = cuentas[it].id },
                Modifier.fillMaxWidth())
            Rotulo("Monto ($)")
            CampoTexto(monto, { monto = it; error = "" }, Modifier.fillMaxWidth(), ayuda = "Ej.: 15.430,50",
                teclado = KeyboardType.Decimal, tamano = 24, foco = foco, alineadoDerecha = true)
            Rotulo("Fecha")
            BotonFecha(fechaTexto(fechaIso), Modifier.fillMaxWidth()) { calendario = true }
            Rotulo("Descripción")
            CampoTexto(descripcion, { descripcion = it }, Modifier.fillMaxWidth(), ayuda = "Opcional")
            TextoError(error)
            BotonAzul("Guardar", Modifier.fillMaxWidth().padding(top = 8.dp)) {
                val e = c.guardarTransferencia(FormTransferencia(datos.id, desde, hasta, monto, fechaIso, descripcion))
                if (e.isEmpty()) alVolver() else error = e
            }
        }
    }
    if (calendario) SelectorFecha(fechaIso, { fechaIso = it; calendario = false }, { calendario = false })
}

/** Alta y edición de un movimiento fijo. */
@Composable
fun EditorFijo(c: Controlador, datos: FormFijo, alVolver: () -> Unit) {
    val nuevo = datos.id == 0L
    var tipo by remember { mutableIntStateOf(datos.tipo) }
    var monto by remember { mutableStateOf(datos.monto) }
    var descripcion by remember { mutableStateOf(datos.descripcion) }
    var dia by remember { mutableIntStateOf(datos.dia.coerceIn(1, 31)) }
    var desdeIso by remember { mutableStateOf(datos.desdeIso.ifEmpty { hoyIso() }) }
    var hastaIso by remember { mutableStateOf(datos.hastaIso) }
    var activo by remember { mutableStateOf(datos.activo) }
    var cuentaId by remember { mutableLongStateOf(datos.cuentaId) }
    var error by remember { mutableStateOf("") }
    var calendario by remember { mutableStateOf("") }        // "desde" / "hasta"
    val categorias = remember(tipo, c.revision) { c.categorias(tipo) }
    var categoriaId by remember { mutableLongStateOf(elegirCategoria(c.categorias(datos.tipo), datos.categoriaId, c.categoriaInicial(datos.tipo))) }

    fun cambiarTipo(t: Int) {
        if (t == tipo) return
        tipo = t
        categoriaId = elegirCategoria(c.categorias(t), -1, c.categoriaInicial(t))
    }

    Pagina(if (nuevo) "Nuevo movimiento fijo" else "Movimiento fijo", alVolver, acciones = {
        if (!nuevo) BotonBarra("Eliminar") { val e = c.eliminarFijo(datos.id); if (e.isEmpty()) alVolver() else error = e }
    }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(tipo == 0, { cambiarTipo(0) }, colors = RadioButtonDefaults.colors(selectedColor = colores.acento))
                Text("Ingreso", Modifier.clickable { cambiarTipo(0) }, color = colores.tinta)
                Spacer(Modifier.width(16.dp))
                RadioButton(tipo == 1, { cambiarTipo(1) }, colors = RadioButtonDefaults.colors(selectedColor = colores.acento))
                Text("Gasto", Modifier.clickable { cambiarTipo(1) }, color = colores.tinta)
            }
            Rotulo("Monto")
            CampoTexto(monto, { monto = it; error = "" }, Modifier.fillMaxWidth(), ayuda = "15.430,50", teclado = KeyboardType.Decimal)
            Rotulo("Categoría")
            ComboColores(categorias.map { it.nombre to colorSerie(it.colorIndice) }, categorias.indexOfFirst { it.id == categoriaId },
                { i -> categoriaId = categorias[i].id }, Modifier.fillMaxWidth())
            if (c.listaCuentas.size > 1) {
                Rotulo("Cuenta")
                Combo(c.listaCuentas.map { it.nombre }, c.listaCuentas.indexOfFirst { it.id == cuentaId }.coerceAtLeast(0),
                    { i -> cuentaId = c.listaCuentas[i].id }, Modifier.fillMaxWidth())
            }
            Rotulo("Descripción")
            CampoTexto(descripcion, { descripcion = it }, Modifier.fillMaxWidth(), ayuda = "Alquiler, sueldo, internet…")
            Rotulo("Día del mes (si el mes es más corto, el último día)")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BotonClaro("−", Modifier.width(56.dp), habilitado = dia > 1, tamano = 22) { dia-- }
                Text(dia.toString(), Modifier.width(48.dp), fontSize = 20.sp, textAlign = TextAlign.Center, color = colores.tinta)
                BotonClaro("+", Modifier.width(56.dp), habilitado = dia < 31, tamano = 22) { dia++ }
            }
            Rotulo("Desde")
            BotonFecha(fechaTexto(desdeIso), Modifier.fillMaxWidth()) { calendario = "desde" }
            Casilla("Hasta una fecha", hastaIso.isNotEmpty()) { hastaIso = if (it) hoyIso() else "" }
            if (hastaIso.isNotEmpty()) BotonFecha(fechaTexto(hastaIso), Modifier.fillMaxWidth()) { calendario = "hasta" }
            Casilla("Activo (si se destilda, deja de cargarse)", activo) { activo = it }
            TextoError(error)
            BotonAzul("Guardar", Modifier.fillMaxWidth().padding(top = 8.dp)) {
                val cuenta = if (c.listaCuentas.any { it.id == cuentaId }) cuentaId else c.listaCuentas.firstOrNull()?.id ?: 0L
                val e = c.guardarFijo(datos.copy(tipo = tipo, categoriaId = categoriaId, cuentaId = cuenta, monto = monto,
                    descripcion = descripcion, dia = dia, desdeIso = desdeIso, hastaIso = hastaIso, activo = activo))
                if (e.isEmpty()) { c.avisar("Movimiento fijo guardado"); alVolver() } else error = e
            }
        }
    }
    when (calendario) {
        "desde" -> SelectorFecha(desdeIso, { desdeIso = it; calendario = "" }, { calendario = "" })
        "hasta" -> SelectorFecha(hastaIso, { hastaIso = it; calendario = "" }, { calendario = "" })
    }
}

/** Casilla con su texto (CheckBox). */
@Composable
fun Casilla(texto: String, marcada: Boolean, alCambiar: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { alCambiar(!marcada) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(marcada, alCambiar, colors = CheckboxDefaults.colors(checkedColor = colores.acento))
        Text(texto, color = colores.tinta)
    }
}
