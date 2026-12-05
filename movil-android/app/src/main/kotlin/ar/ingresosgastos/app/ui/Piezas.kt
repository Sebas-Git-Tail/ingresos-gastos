// Piezas que usan varias pantallas: barra de arriba, campos, combos, aviso flotante, estado vacío y
// el calendario para elegir una fecha.
package ar.ingresosgastos.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ar.ingresosgastos.app.Aviso
import ar.ingresosgastos.app.nucleo.NOMBRES_MESES
import com.sebastian.comun.ui.colores
import java.time.LocalDate

/** Rojo de los errores (#e34948, como en QML). */
val ROJO_ERROR = Color(0xFFE34948)

/** Barra azul de arriba de cada página: «atrás», el título y botones a la derecha. */
@Composable
fun BarraPagina(titulo: String, alVolver: () -> Unit, acciones: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().background(colores.barra).statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(alVolver) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver", tint = Color.White) }
        Text(titulo, Modifier.weight(1f), color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        acciones()
    }
}

/** Botón de texto blanco para la barra azul. */
@Composable
fun BotonBarra(texto: String, alTocar: () -> Unit) {
    TextButton(alTocar, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(texto, fontSize = 15.sp) }
}

/** Ícono blanco para la barra azul. */
@Composable
fun IconoBarra(icono: ImageVector, descripcion: String, habilitado: Boolean = true, alTocar: () -> Unit) {
    IconButton(alTocar, enabled = habilitado) {
        Icon(icono, descripcion, tint = Color.White.copy(alpha = if (habilitado) 1f else 0.5f))
    }
}

/** Página con la barra arriba y el contenido debajo, por encima del teclado. */
@Composable
fun Pagina(titulo: String, alVolver: () -> Unit, acciones: @Composable RowScope.() -> Unit = {},
           contenido: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(colores.fondo).imePadding()) {
        BarraPagina(titulo, alVolver, acciones)
        contenido()
    }
}

/** Campo de texto con su ayuda adentro (placeholder) o arriba (etiqueta). */
@Composable
fun CampoTexto(
    valor: String,
    alCambiar: (String) -> Unit,
    modifier: Modifier = Modifier,
    ayuda: String = "",
    etiqueta: String = "",
    teclado: KeyboardType = KeyboardType.Text,
    mayusculas: Boolean = true,
    centrado: Boolean = false,
    alineadoDerecha: Boolean = false,
    tamano: Int = 16,
    lineas: Int = 1,
    foco: FocusRequester? = null,
) {
    OutlinedTextField(
        valor, alCambiar, if (foco != null) modifier.focusRequester(foco) else modifier,
        label = if (etiqueta.isNotEmpty()) ({ Text(etiqueta) }) else null,
        placeholder = if (ayuda.isNotEmpty()) ({ Text(ayuda, color = colores.tintaApagada, fontSize = tamano.sp,
            modifier = if (centrado || alineadoDerecha) Modifier.fillMaxWidth() else Modifier,
            textAlign = if (centrado) TextAlign.Center else if (alineadoDerecha) TextAlign.End else null) }) else null,
        singleLine = lineas == 1,
        minLines = lineas,
        textStyle = LocalTextStyle.current.copy(fontSize = tamano.sp,
            textAlign = if (centrado) TextAlign.Center else if (alineadoDerecha) TextAlign.End else TextAlign.Start),
        keyboardOptions = KeyboardOptions(
            capitalization = if (mayusculas && teclado == KeyboardType.Text) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
            autoCorrectEnabled = teclado == KeyboardType.Text && mayusculas,
            keyboardType = teclado,
        ),
        shape = RoundedCornerShape(10.dp),
    )
}

/** Lista desplegable (ComboBox): muestra la opción elegida y abre las demás. */
@Composable
fun Combo(opciones: List<String>, elegida: Int, alElegir: (Int) -> Unit, modifier: Modifier = Modifier) {
    var abierto by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).background(colores.superficie)
                .border(1.dp, colores.borde, RoundedCornerShape(10.dp)).clickable { abierto = true }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(opciones.getOrElse(elegida) { "" }, Modifier.weight(1f), color = colores.tinta)
            Icon(Icons.Filled.ArrowDropDown, null, tint = colores.tintaSecundaria)
        }
        DropdownMenu(abierto, { abierto = false }, containerColor = colores.superficie) {
            opciones.forEachIndexed { i, texto ->
                DropdownMenuItem({ Text(texto, color = colores.tinta) }, { abierto = false; alElegir(i) })
            }
        }
    }
}

/** Mensajito de abajo («Guardado», «Sincronizado…»), con un botón opcional («Deshacer»). */
@Composable
fun AvisoFlotante(aviso: Aviso?, margenAbajo: Dp, alCerrar: () -> Unit) {
    if (aviso == null) return
    Box(Modifier.fillMaxSize().navigationBarsPadding().imePadding().padding(start = 16.dp, end = 16.dp, bottom = margenAbajo),
        contentAlignment = Alignment.BottomCenter) {
        Row(
            Modifier.widthIn(max = 480.dp).clip(RoundedCornerShape(12.dp))
                .background(if (colores.oscuro) Color(0xFF3A3A38) else Color(0xFF2B2B29))
                .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp).heightIn(min = 40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(aviso.texto, Modifier.weight(1f, fill = false).padding(vertical = 6.dp), color = Color.White, fontSize = 14.sp)
            if (aviso.boton != null) {
                TextButton({ alCerrar(); aviso.alBoton?.invoke() },
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFF8BD18F))) {
                    Text(aviso.boton, fontWeight = FontWeight.SemiBold)
                }
            } else Spacer(Modifier.width(10.dp))
        }
    }
}

/** Lo que se ve cuando una lista está vacía: ícono, título, explicación y un botón. */
@Composable
fun EstadoVacio(icono: ImageVector, titulo: String, texto: String, textoBoton: String, alTocar: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icono, null, Modifier.size(48.dp), tint = colores.tintaApagada)
        Text(titulo, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colores.tinta, textAlign = TextAlign.Center)
        Text(texto, color = colores.tintaSecundaria, textAlign = TextAlign.Center)
        TextButton(alTocar, colors = ButtonDefaults.textButtonColors(contentColor = colores.azul)) { Text(textoBoton) }
    }
}

/** Texto apagado centrado (lista vacía). */
@Composable
fun TextoVacio(texto: String, modifier: Modifier = Modifier) {
    Text(texto, modifier.fillMaxWidth().padding(24.dp), color = colores.tintaApagada, textAlign = TextAlign.Center)
}

/**
 * Calendario para elegir una fecha (meses en castellano; la semana empieza el lunes, como en la versión Qt).
 * [iso] es la fecha marcada ("AAAA-MM-DD" o vacío); [alElegir] recibe la elegida.
 */
@Composable
fun SelectorFecha(iso: String, alElegir: (String) -> Unit, alCancelar: () -> Unit) {
    val inicial = runCatching { LocalDate.parse(iso) }.getOrNull()
    val hoy = LocalDate.now()
    var mes by remember { mutableStateOf((inicial ?: hoy).withDayOfMonth(1)) }
    val c = colores
    val acento = c.acento
    AlertDialog(
        onDismissRequest = alCancelar,
        confirmButton = {},
        dismissButton = { TextButton(alCancelar, colors = ButtonDefaults.textButtonColors(contentColor = c.azul)) { Text("Cancelar") } },
        containerColor = c.superficie,
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ mes = mes.minusMonths(1) }) { Icon(Icons.Filled.ChevronLeft, "Mes anterior", tint = c.tinta) }
                    Text(NOMBRES_MESES[mes.monthValue - 1] + " " + mes.year, Modifier.weight(1f), textAlign = TextAlign.Center,
                        fontSize = 17.sp, fontWeight = FontWeight.Bold, color = c.tinta)
                    IconButton({ mes = mes.plusMonths(1) }) { Icon(Icons.Filled.ChevronRight, "Mes siguiente", tint = c.tinta) }
                }
                Row {
                    for (d in listOf("lu", "ma", "mi", "ju", "vi", "sá", "do"))
                        Text(d, Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 12.sp, color = c.tintaApagada)
                }
                // 6 semanas, desde el lunes anterior (o igual) al 1.º del mes
                val primero = mes.minusDays((mes.dayOfWeek.value - 1).toLong())
                for (semana in 0 until 6) {
                    Row {
                        for (dia in 0 until 7) {
                            val f = primero.plusDays((semana * 7 + dia).toLong())
                            val elegida = f == inicial
                            val esHoy = f == hoy
                            Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp).clip(CircleShape)
                                .background(if (elegida) acento else Color.Transparent)
                                .border(1.dp, if (esHoy && !elegida) acento else Color.Transparent, CircleShape)
                                .clickable { alElegir(f.toString()) }
                                .alpha(if (f.month == mes.month) 1f else 0.35f),
                                contentAlignment = Alignment.Center) {
                                Text(f.dayOfMonth.toString(), color = if (elegida) Color.White else c.tinta,
                                    fontWeight = if (esHoy) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                }
                TextButton({ alElegir(hoy.toString()) }, Modifier.align(Alignment.CenterHorizontally),
                    colors = ButtonDefaults.textButtonColors(contentColor = c.azul)) { Text("Hoy") }
            }
        },
    )
}

/** Botón común (no destacado). */
@Composable
fun BotonClaro(texto: String, modifier: Modifier = Modifier, habilitado: Boolean = true, tamano: Int = 14, alTocar: () -> Unit) {
    FilledTonalButton(alTocar, modifier.height(48.dp), enabled = habilitado, shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = colores.acentoSuave, contentColor = colores.azul),
        contentPadding = PaddingValues(horizontal = 12.dp)) {
        Text(texto, fontSize = tamano.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Botón azul relleno (highlighted en QML). */
@Composable
fun BotonAzul(texto: String, modifier: Modifier = Modifier, habilitado: Boolean = true, alTocar: () -> Unit) {
    Button(alTocar, modifier.height(48.dp), enabled = habilitado, shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(containerColor = colores.acento, contentColor = Color.White),
        contentPadding = PaddingValues(horizontal = 12.dp)) {
        Text(texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Montos: verde lo que suma, rojo lo que resta (signo -1, 0, 1; 0 = color normal). */
@Composable
fun colorMonto(signo: Int): Color = when {
    signo > 0 -> colores.verde
    signo < 0 -> colores.rojo
    else -> colores.tinta
}

/** Etiqueta gris de arriba de un campo. */
@Composable
fun Rotulo(texto: String, modifier: Modifier = Modifier) {
    Text(texto, modifier, color = colores.tintaSecundaria)
}

/** Botón que muestra una fecha y abre el calendario (con el texto largo: «Lunes 2 de noviembre de 2026»). */
@Composable
fun BotonFecha(texto: String, modifier: Modifier = Modifier, habilitado: Boolean = true, alTocar: () -> Unit) {
    OutlinedButton(alTocar, modifier.heightIn(min = 48.dp), enabled = habilitado, shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = colores.tinta),
        border = androidx.compose.foundation.BorderStroke(1.dp, colores.borde)) {
        Text(texto, textAlign = TextAlign.Center)
    }
}

/** Diálogo con un campo de texto (nombre de categoría, de cuenta, presupuesto…). */
@Composable
fun DialogoCampo(titulo: String, inicial: String, ayuda: String = "", explicacion: String = "",
                 teclado: KeyboardType = KeyboardType.Text, alAceptar: (String) -> Unit, alCancelar: () -> Unit) {
    var texto by remember { mutableStateOf(inicial) }
    val foco = remember { FocusRequester() }
    com.sebastian.comun.ui.Dialogo(titulo, aceptar = "Aceptar", cancelar = "Cancelar", alAceptar = { alAceptar(texto) },
        alCancelar = alCancelar) {
        if (explicacion.isNotEmpty()) Text(explicacion, color = colores.tinta)
        CampoTexto(texto, { texto = it }, Modifier.fillMaxWidth(), ayuda = ayuda, teclado = teclado, foco = foco)
    }
    LaunchedEffect(Unit) { runCatching { foco.requestFocus() } }
}
