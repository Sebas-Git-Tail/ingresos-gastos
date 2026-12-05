package com.sebastian.comun.ui

import android.content.Context
import com.sebastian.comun.R
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Colores y piezas de la interfaz de las apps en Kotlin: los mismos que tenían en QML (comun-qt/ui/qml/Tema.qml),
// claro u oscuro, con el acento de cada app (azul #2a78d6 en Ingresos y Gastos y Android-Manager, verde #2e7d32
// en el Gestor de Stock). Salió de Tema.kt de Android-Manager.

/** Qt::lighter: sube el brillo (HSV) y, si se pasa, baja la saturación. */
fun aclarar(color: Color, factor: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.RGBToHSV((color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt(), hsv)
    var v = hsv[2] * factor
    var s = hsv[1]
    if (v > 1f) { s = (s - (v - 1f)).coerceAtLeast(0f); v = 1f }
    return Color(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], s, v))).copy(alpha = color.alpha)
}

class Colores(val oscuro: Boolean, val base: Color = Color(0xFF2A78D6)) {
    val fondo = if (oscuro) Color(0xFF111110) else Color(0xFFF3F3F1)
    val superficie = if (oscuro) Color(0xFF1C1C1B) else Color(0xFFFFFFFF)
    val presionado = if (oscuro) Color(0xFF262625) else Color(0xFFEFEFEC)
    val borde = if (oscuro) Color(0xFF2C2C2A) else Color(0xFFE1E0D9)
    val tinta = if (oscuro) Color(0xFFF0EFEC) else Color(0xFF1B1B1A)
    val tintaSecundaria = if (oscuro) Color(0xFFC3C2B7) else Color(0xFF52514E)
    val tintaApagada = Color(0xFF898781)
    val barra = base
    val azul = if (oscuro) aclarar(base, 1.45f) else base        // texto e íconos de acento (acentoTexto en QML)
    val acento = if (oscuro) aclarar(base, 1.1f) else base       // relleno de botones, texto blanco (acentoRelleno)
    val azulSuave = base.copy(alpha = if (oscuro) 0.18f else 0.12f)
    val acentoSuave = base.copy(alpha = if (oscuro) 0.2f else 0.12f)
    val verde = if (oscuro) Color(0xFF4CC38A) else Color(0xFF1F8A54)
    val verdeRelleno = if (oscuro) Color(0xFF24935C) else Color(0xFF1F8A54)
    val rojo = if (oscuro) Color(0xFFF07070) else Color(0xFFD23C3B)
    val rojoRelleno = if (oscuro) Color(0xFFC43C3C) else Color(0xFFD23C3B)
    val naranja = if (oscuro) Color(0xFFF0954F) else Color(0xFFC4621C)
    val naranjaSuave = if (oscuro) Color(0xFF3A2616) else Color(0xFFFDEEDD)
    val violeta = if (oscuro) Color(0xFFC48DF0) else Color(0xFF8A4FC4)
    val velo = Color.Black.copy(alpha = if (oscuro) 0.6f else 0.4f)

    /** 0 info, 1 éxito, 2 error, 3 advertencia */
    fun estado(tipo: Int) = when (tipo) {
        1 -> verde
        2 -> rojo
        3 -> naranja
        else -> tintaSecundaria
    }
}

val LocalColores = staticCompositionLocalOf { Colores(false) }
val colores: Colores @Composable get() = LocalColores.current

/** Claro u oscuro: hasta que se elige uno, el del sistema. Queda guardado (antes lo guardaba QML en tema.ini). */
object ModoTema {
    var modo by mutableStateOf("")       // "", "claro" u "oscuro"
        private set
    private const val CLAVE = "modo"

    fun cargar(contexto: Context) {
        val prefs = contexto.getSharedPreferences("tema", Context.MODE_PRIVATE)
        if (!prefs.contains(CLAVE)) {
            // La primera vez después de la versión QML: lo que había elegido ahí (files/settings/tema.ini)
            val viejo = java.io.File(contexto.filesDir, "settings/tema.ini")
            val elegido = runCatching { viejo.readLines() }.getOrDefault(emptyList())
                .firstOrNull { it.startsWith("modo=") }?.substringAfter("=")?.trim() ?: ""
            prefs.edit().putString(CLAVE, elegido).apply()
        }
        modo = prefs.getString(CLAVE, "") ?: ""
    }

    fun alternar(contexto: Context, oscuroAhora: Boolean) {
        modo = if (oscuroAhora) "claro" else "oscuro"
        contexto.getSharedPreferences("tema", Context.MODE_PRIVATE).edit().putString(CLAVE, modo).apply()
    }
}

@Composable
fun TemaApp(oscuro: Boolean, acento: Color = Color(0xFF2A78D6), contenido: @Composable () -> Unit) {
    val c = remember(oscuro, acento) { Colores(oscuro, acento) }
    val esquema = if (oscuro)
        darkColorScheme(primary = c.acento, onPrimary = Color.White, secondary = c.azul, background = c.fondo,
            surface = c.superficie, onSurface = c.tinta, onSurfaceVariant = c.tintaSecundaria, outline = c.borde,
            surfaceContainerHigh = c.superficie, surfaceContainerHighest = c.presionado, error = c.rojo)
    else
        lightColorScheme(primary = c.acento, onPrimary = Color.White, secondary = c.azul, background = c.fondo,
            surface = c.superficie, onSurface = c.tinta, onSurfaceVariant = c.tintaSecundaria, outline = c.borde,
            surfaceContainerHigh = c.superficie, surfaceContainerHighest = c.presionado, error = c.rojo)
    val base = Typography()
    val letra = base.copy(
        bodyLarge = base.bodyLarge.copy(fontSize = 15.sp, lineHeight = 21.sp),
        bodyMedium = base.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
    )
    CompositionLocalProvider(LocalColores provides c) {
        MaterialTheme(colorScheme = esquema, typography = letra, content = contenido)
    }
}

// ── Piezas ──

@Composable
fun Icono(@DrawableRes id: Int, color: Color, modifier: Modifier = Modifier, lado: Dp = 20.dp) {
    Icon(painterResource(id), contentDescription = null, tint = color, modifier = modifier.size(lado))
}

/** Página que se desplaza: columna con márgenes, por encima de la barra de navegación y del teclado. */
@Composable
fun Hoja(contenido: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = contenido,
    )
}

@Composable
fun TituloChico(texto: String, modifier: Modifier = Modifier) {
    Text(texto.uppercase(), modifier, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp,
        color = colores.tintaApagada)
}

@Composable
fun Nota(texto: String, modifier: Modifier = Modifier, color: Color = colores.tintaApagada, tamano: Int = 12) {
    Text(texto, modifier.fillMaxWidth(), fontSize = tamano.sp, color = color)
}

/** Tarjeta con un título chico arriba (Seccion.qml). */
@Composable
fun Seccion(
    titulo: String = "",
    modifier: Modifier = Modifier,
    relleno: PaddingValues = PaddingValues(16.dp),
    habilitada: Boolean = true,
    contenido: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colores.superficie)
            .border(1.dp, colores.borde, RoundedCornerShape(14.dp)).padding(relleno)
            .alpha(if (habilitada) 1f else 0.5f),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (titulo.isNotEmpty())
            TituloChico(titulo)
        contenido()
    }
}

/** Recuadro de color (los avisos de «Falta un permiso», «Qué hace»…). */
@Composable
fun Recuadro(fondo: Color, modifier: Modifier = Modifier, borde: Color? = null, relleno: Dp = 16.dp,
             contenido: @Composable ColumnScope.() -> Unit) {
    var m = modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(fondo)
    if (borde != null)
        m = m.border(1.dp, borde, RoundedCornerShape(14.dp))
    Column(m.padding(relleno), verticalArrangement = Arrangement.spacedBy(8.dp), content = contenido)
}

/** Botón grande de una portada (TarjetaHerramienta.qml): ícono de color, título, detalle y progreso. */
@Composable
fun TarjetaHerramienta(
    @DrawableRes icono: Int,
    titulo: String,
    detalle: String,
    tono: Color,
    habilitada: Boolean = true,
    ocupada: Boolean = false,
    progreso: Int = -1,
    insignia: String = "",
    alTocar: () -> Unit,
) {
    val c = colores
    val interaccion = remember { MutableInteractionSource() }
    val apretada by interaccion.collectIsPressedAsState()
    val fondo by animateColorAsState(if (apretada) c.presionado else c.superficie, label = "fondo")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(fondo)
            .border(1.dp, c.borde, RoundedCornerShape(16.dp))
            .clickable(interaccion, indication = null, enabled = habilitada, onClick = alTocar)
            .alpha(if (habilitada) 1f else 0.45f)
            .padding(start = 14.dp, top = 14.dp, bottom = 14.dp, end = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(tono.copy(alpha = if (c.oscuro) 0.18f else 0.12f)),
            contentAlignment = Alignment.Center,
        ) { Icono(icono, tono, lado = 24.dp) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(titulo, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = c.tinta)
                if (insignia.isNotEmpty())
                    Insignia(insignia, c.naranja)
            }
            Text(detalle, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (ocupada) tono else c.tintaSecundaria)
            if (ocupada)
                Barra(progreso, Modifier.padding(top = 4.dp), tono)
        }
        Icono(R.drawable.ic_siguiente, c.tintaApagada)
    }
}

@Composable
fun Insignia(texto: String, fondo: Color, colorTexto: Color = Color.White) {
    Text(texto, Modifier.clip(RoundedCornerShape(50)).background(fondo).padding(horizontal = 7.dp, vertical = 2.dp),
        fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colorTexto)
}

/** Barra de progreso: 0..100, o indeterminada si es -1. */
@Composable
fun Barra(progreso: Int, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    if (progreso < 0)
        LinearProgressIndicator(modifier.fillMaxWidth(), color = color, trackColor = color.copy(alpha = 0.2f))
    else
        LinearProgressIndicator({ progreso / 100f }, modifier.fillMaxWidth(), color = color,
            trackColor = color.copy(alpha = 0.2f), drawStopIndicator = {})
}

/** Cómo va una tarea (TarjetaEstado.qml). */
@Composable
fun TarjetaEstado(
    texto: String,
    tipo: Int,
    trabajando: Boolean,
    progreso: Int = -1,
    detalle: String = "",
    hechas: Int = 0,
    total: Int = 0,
) {
    if (texto.isEmpty() && !trabajando)
        return
    val c = colores
    Seccion {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!trabajando && tipo != 0)
                Icono(if (tipo == 1) R.drawable.ic_listo else R.drawable.ic_error, c.estado(tipo), lado = 22.dp)
            Text(texto, Modifier.weight(1f), fontSize = 15.sp, color = if (tipo == 0) c.tinta else c.estado(tipo))
        }
        if (trabajando || progreso >= 0)
            Barra(if (trabajando) progreso else progreso.coerceAtLeast(0))
        if (detalle.isNotEmpty())
            Text(detalle, fontSize = 12.sp, color = c.tintaSecundaria, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        if (trabajando && total > 1)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LinearProgressIndicator({ hechas.toFloat() / total.coerceAtLeast(1) }, Modifier.weight(1f),
                    color = c.verde, trackColor = c.verde.copy(alpha = 0.2f), drawStopIndicator = {})
                Text("$hechas de $total", fontSize = 12.sp, color = c.tintaSecundaria)
            }
    }
}

/** Lo que fueron diciendo los programas, plegado (Avisos.qml). */
@Composable
fun Avisos(texto: String, cantidad: Int, alLimpiar: () -> Unit) {
    if (cantidad <= 0)
        return
    val c = colores
    var abierto by remember { mutableStateOf(false) }
    val giro by animateFloatAsState(if (abierto) 180f else 0f, label = "giro")
    Seccion(relleno = PaddingValues(start = 6.dp, end = 6.dp, top = 4.dp, bottom = if (abierto) 12.dp else 4.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { abierto = !abierto }.padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Icono(R.drawable.ic_aviso, c.naranja)
            Text("Avisos ($cantidad)", Modifier.weight(1f), fontWeight = FontWeight.SemiBold, color = c.tinta)
            Icono(R.drawable.ic_desplegar, c.tintaApagada, Modifier.rotate(giro))
        }
        if (abierto) {
            Text(texto, Modifier.fillMaxWidth().padding(horizontal = 10.dp), fontSize = 12.sp, color = c.tintaSecundaria)
            BotonPlano("Limpiar", Modifier.align(Alignment.End)) { abierto = false; alLimpiar() }
        }
    }
}

/** Opción para tocar (Chip.qml). */
@Composable
fun Chip(texto: String, elegido: Boolean, alTocar: () -> Unit) {
    val c = colores
    Box(
        Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp))
            .background(if (elegido) c.acentoSuave else Color.Transparent)
            .border(if (elegido) 1.5.dp else 1.dp, if (elegido) c.azul else c.borde, RoundedCornerShape(10.dp))
            .clickable(onClick = alTocar).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(texto, fontWeight = if (elegido) FontWeight.SemiBold else FontWeight.Normal, color = if (elegido) c.azul else c.tinta)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Fila(contenido: @Composable () -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) { contenido() }
}

/** Dos o tres opciones excluyentes en una barra (Segmentos.qml). */
@Composable
fun Segmentos(opciones: List<String>, elegida: Int, alElegir: (Int) -> Unit) {
    val c = colores
    Row(
        Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(12.dp))
            .background(if (c.oscuro) Color(0xFF262625) else Color(0xFFEBEBE7)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        opciones.forEachIndexed { i, texto ->
            val elegido = i == elegida
            val fondo by animateColorAsState(
                if (elegido) (if (c.oscuro) Color(0xFF3A3A38) else c.superficie) else Color.Transparent, label = "segmento")
            Box(
                Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(9.dp)).background(fondo)
                    .border(1.dp, if (elegido) c.borde else Color.Transparent, RoundedCornerShape(9.dp))
                    .clickable { alElegir(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(texto, fontWeight = if (elegido) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (elegido) c.azul else c.tintaSecundaria)
            }
        }
    }
}

/** El botón grande de cada página («Descargar», «Empezar respaldo»), con el color que toque. */
@Composable
fun BotonGrande(texto: String, @DrawableRes icono: Int?, color: Color, habilitado: Boolean = true, alTocar: () -> Unit) {
    Button(
        alTocar, Modifier.fillMaxWidth().height(56.dp), enabled = habilitado, shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White),
    ) {
        if (icono != null) {
            Icono(icono, Color.White)
            Spacer(Modifier.width(8.dp))
        }
        Text(texto, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Botón relleno común (highlighted en QML). */
@Composable
fun Boton(texto: String, modifier: Modifier = Modifier, color: Color = colores.acento, habilitado: Boolean = true,
          @DrawableRes icono: Int? = null, alTocar: () -> Unit) {
    Button(alTocar, modifier, enabled = habilitado, shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)) {
        if (icono != null) {
            Icono(icono, Color.White, lado = 18.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(texto)
    }
}

/** Botón sin fondo (flat en QML). */
@Composable
fun BotonPlano(texto: String, modifier: Modifier = Modifier, color: Color = colores.azul, habilitado: Boolean = true,
               @DrawableRes icono: Int? = null, tamano: Int = 14, alTocar: () -> Unit) {
    TextButton(alTocar, modifier, enabled = habilitado, colors = ButtonDefaults.textButtonColors(contentColor = color)) {
        if (icono != null) {
            Icono(icono, if (habilitado) color else color.copy(alpha = 0.4f), lado = 18.dp)
            Spacer(Modifier.width(6.dp))
        }
        Text(texto, fontSize = tamano.sp)
    }
}

/** Interruptor con su texto (SwitchDelegate). */
@Composable
fun Interruptor(texto: String, encendido: Boolean, habilitado: Boolean = true, alCambiar: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = habilitado) { alCambiar(!encendido) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(texto, Modifier.weight(1f), color = colores.tinta)
        // Deshabilitado (p. ej. mientras descarga), Material lo pinta gris oscuro con la bolita oscura y en
        // modo oscuro parece apagado aunque esté prendido: que conserve el color de prendido, más tenue
        val normal = SwitchDefaults.colors()
        Switch(encendido, alCambiar, enabled = habilitado, colors = SwitchDefaults.colors(
            disabledCheckedTrackColor = normal.checkedTrackColor.copy(alpha = 0.45f),
            disabledCheckedThumbColor = normal.checkedThumbColor.copy(alpha = 0.85f),
            disabledCheckedBorderColor = Color.Transparent,
            disabledCheckedIconColor = normal.checkedIconColor.copy(alpha = 0.45f),
        ))
    }
}

/** Para qué es el campo: define el teclado que se abre. */
enum class TipoCampo { Texto, Url, Nombre, Contrasena, Comando }

private fun opcionesTeclado(tipo: TipoCampo, accion: ImeAction) = when (tipo) {
    TipoCampo.Texto -> KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = accion)
    TipoCampo.Url -> KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
        keyboardType = KeyboardType.Uri, imeAction = accion)
    TipoCampo.Nombre -> KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = accion)
    TipoCampo.Contrasena -> KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = accion)
    TipoCampo.Comando -> KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = accion)
}

/**
 * Campo de texto nativo. El texto es local (el teclado nunca espera a C++); [alCambiar] avisa cada cambio y,
 * si [valorExterno] cambia desde afuera (C++ lo pegó o lo borró), el campo lo toma.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Campo(
    valorExterno: String,
    alCambiar: (String) -> Unit,
    etiqueta: String,
    modifier: Modifier = Modifier,
    tipo: TipoCampo = TipoCampo.Texto,
    lineas: Int = 1,
    habilitado: Boolean = true,
    foco: FocusRequester? = null,
    accion: ImeAction = ImeAction.Done,
    alAceptar: (() -> Unit)? = null,
) {
    var valor by remember { mutableStateOf(TextFieldValue(valorExterno, TextRange(valorExterno.length))) }
    // Lo que el campo ya mandó: si escribiendo rápido llega tarde un valor de esos, es un eco viejo (no hay que
    // volver atrás). Solo un valor distinto de todos es un cambio de afuera (pegar, «Borrar todo»).
    val enviados = remember { ArrayDeque<String>() }
    LaunchedEffect(valorExterno) {
        when {
            valorExterno == valor.text -> enviados.clear()
            valorExterno in enviados -> {}
            else -> {
                valor = TextFieldValue(valorExterno, TextRange(valorExterno.length))
                enviados.clear()
            }
        }
    }
    // Al cerrar el teclado (atrás, «Listo») el campo suelta el foco. Si no, queda enfocado sin teclado y, al
    // volver a la app (p. ej. del reproductor), Compose lo vuelve a poner a la vista y la página salta arriba.
    val tecladoVisible = WindowInsets.isImeVisible
    val focos = LocalFocusManager.current
    var enfocado by remember { mutableStateOf(false) }
    var tecladoAbierto by remember { mutableStateOf(false) }   // ya se abrió el teclado desde que tiene el foco
    LaunchedEffect(tecladoVisible, enfocado) {
        when {
            !enfocado -> tecladoAbierto = false
            tecladoVisible -> tecladoAbierto = true
            tecladoAbierto -> { tecladoAbierto = false; focos.clearFocus() }
        }
    }
    var m = modifier.fillMaxWidth().onFocusChanged { enfocado = it.isFocused }
    if (foco != null)
        m = m.focusRequester(foco)
    OutlinedTextField(
        valor,
        { nuevo ->
            val cambio = nuevo.text != valor.text
            valor = nuevo
            if (cambio) {
                enviados.addLast(nuevo.text)
                if (enviados.size > 200) enviados.removeFirst()
                alCambiar(nuevo.text)
            }
        },
        m,
        enabled = habilitado,
        label = { Text(etiqueta) },
        singleLine = lineas == 1,
        minLines = lineas,
        visualTransformation = if (tipo == TipoCampo.Contrasena) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = opcionesTeclado(tipo, if (lineas > 1) ImeAction.Default else accion),
        keyboardActions = KeyboardActions(onDone = { alAceptar?.invoke() }, onSend = { alAceptar?.invoke() },
            onGo = { alAceptar?.invoke() }),
        shape = RoundedCornerShape(10.dp),
    )
}


/** Diálogo de sí/no (Dialogo.qml). [alCancelar] también corre si se cierra tocando afuera o con «atrás». */
@Composable
fun Dialogo(
    titulo: String,
    texto: String? = null,
    aceptar: String = "Sí",
    cancelar: String? = "No",
    colorAceptar: Color = colores.azul,
    alAceptar: () -> Unit,
    alCancelar: () -> Unit,
    otro: Pair<String, () -> Unit>? = null,
    contenido: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val c = colores
    AlertDialog(
        onDismissRequest = alCancelar,
        title = { Text(titulo) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (texto != null) Text(texto, color = c.tinta)
                contenido?.invoke(this)
            }
        },
        confirmButton = {
            // Si los dos botones no entran en un renglón, el de aceptar baja al siguiente (pegado a la derecha)
            // en vez de que los textos se partan en dos líneas («Entendi / do»)
            BotonesDialogo {
                if (otro != null)
                    TextButton(otro.second, colors = ButtonDefaults.textButtonColors(contentColor = c.azul)) {
                        Text(otro.first, maxLines = 1, softWrap = false)
                    }
                TextButton(alAceptar, colors = ButtonDefaults.textButtonColors(contentColor = colorAceptar)) {
                    Text(aceptar, maxLines = 1, softWrap = false)
                }
            }
        },
        dismissButton = if (cancelar == null) null else {
            { TextButton(alCancelar, colors = ButtonDefaults.textButtonColors(contentColor = c.azul)) { Text(cancelar) } }
        },
        containerColor = c.superficie,
        titleContentColor = c.tinta,
        textContentColor = c.tinta,
    )
}

/** Los botones de abajo de un diálogo: en fila, contra la derecha, y bajan de renglón si no entran. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BotonesDialogo(botones: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.End) { botones() }
}

/** Una fila del menú lateral (ItemMenu.qml). */
@Composable
fun ItemMenu(texto: String, @DrawableRes icono: Int, habilitado: Boolean = true, destacado: Boolean = false,
             alMantener: (() -> Unit)? = null, alTocar: () -> Unit) {
    val c = colores
    val color = if (destacado) c.naranja else c.tinta
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(10.dp))
            .background(if (destacado) c.naranjaSuave else Color.Transparent)
            .combinedClickableCompat(habilitado, alTocar, alMantener)
            .alpha(if (habilitado) 1f else 0.45f)
            .padding(start = 12.dp, end = 8.dp, top = 13.dp, bottom = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icono(icono, if (destacado) c.naranja else c.tintaSecundaria)
        Text(texto, Modifier.weight(1f), color = color, fontWeight = if (destacado) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (destacado)
            Insignia("Nueva versión", c.naranja)
    }
}

/** Tocar y, si hay [alMantener], dejar apretado. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun Modifier.combinedClickableCompat(habilitado: Boolean, alTocar: () -> Unit, alMantener: (() -> Unit)?): Modifier =
    this.combinedClickable(enabled = habilitado, onLongClick = alMantener, onClick = alTocar)

/** Separador fino. */
@Composable
fun Linea(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(colores.borde))
}

@Composable
fun FilaCentrada(modifier: Modifier = Modifier, espacio: Dp = 8.dp, contenido: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(espacio),
        verticalAlignment = Alignment.CenterVertically, content = contenido)
}

/** Recuadro con borde, para texto que largan los programas (salida del servidor, avisos de Minecraft). */
@Composable
fun CajaSalida(texto: String, contenidoExtra: (@Composable ColumnScope.() -> Unit)? = null) {
    val c = colores
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.superficie)
            .border(BorderStroke(1.dp, c.borde), RoundedCornerShape(12.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(texto, fontSize = 12.sp, color = c.tintaSecundaria, style = TextStyle(lineHeight = 16.sp))
        contenidoExtra?.invoke(this)
    }
}
