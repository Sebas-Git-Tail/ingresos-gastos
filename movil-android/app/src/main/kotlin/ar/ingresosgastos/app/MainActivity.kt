// La ventana: la pantalla principal con el período, el saldo y las pestañas; las 3 rayitas abren lo demás (con un
// puntito si hay una versión nueva; «Apps y actualizaciones» se ve destacada en el menú). Lo mismo que movil/qml/Main.qml.
package ar.ingresosgastos.app

import android.graphics.Color as ColorAndroid
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ar.ingresosgastos.app.nucleo.TextosResumenMes
import ar.ingresosgastos.app.ui.*
import com.sebastian.comun.apps.ModeloApps
import com.sebastian.comun.soporte.Novedades
import com.sebastian.comun.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Las pantallas que se apilan (cada editor con los datos con los que se abrió). */
sealed class Pantalla {
    data object Principal : Pantalla()
    class EditorMov(val datos: FormMovimiento) : Pantalla()
    class EditorTransf(val datos: FormTransferencia) : Pantalla()
    class EditorFijo(val datos: FormFijo) : Pantalla()
    data object Categorias : Pantalla()
    data object Cuentas : Pantalla()
    data object Fijos : Pantalla()
    data object Sincronizacion : Pantalla()
    data object Apps : Pantalla()
    class Resumen(val datos: TextosResumenMes, val cuenta: String) : Pantalla()
}

class MainActivity : ComponentActivity() {
    private val app get() = application as Aplicacion

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // La barra azul llega hasta arriba: íconos del sistema blancos
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(ColorAndroid.TRANSPARENT))
        setContent {
            val oscuro = when (ModoTema.modo) { "oscuro" -> true; "claro" -> false; else -> isSystemInDarkTheme() }
            TemaApp(oscuro, Color(0xFF2A78D6)) {
                val c = app.controlador
                if (c == null) BaseSinAbrir(app.errorBase) else Ventana(c, oscuro)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Al volver a la app (o abrirla): movimientos fijos, copia del día y sincronización si hay PC emparejada
        app.controlador?.alActivar()
    }
}

@Composable
private fun BaseSinAbrir(error: String) {
    Box(Modifier.fillMaxSize().background(colores.fondo).systemBarsPadding().padding(20.dp)) {
        Text("No se pudo abrir la base de datos: $error", color = colores.tinta)
    }
}

/** "2026-11-01" -> "01/11/2026" (como split("-").reverse().join("/") en QML). */
private fun isoAlReves(iso: String) = iso.split("-").reversed().joinToString("/")

@Composable
private fun Ventana(c: Controlador, oscuro: Boolean) {
    val contexto = LocalContext.current
    val apps = remember { ModeloApps(contexto.applicationContext, "ingresos-gastos", c.version) }
    val novedades = remember { Novedades(contexto.applicationContext, c.version) }
    val pila = remember { mutableStateListOf<Pantalla>(Pantalla.Principal) }
    val cajon = rememberDrawerState(DrawerValue.Closed)
    val alcance = rememberCoroutineScope()
    val paginas = rememberPagerState { 3 }
    val listaMovimientos = rememberLazyListState()
    var aviso by remember { mutableStateOf<Aviso?>(null) }
    var verNovedades by remember { mutableIntStateOf(if (novedades.hayNuevas) 1 else 0) }   // 1 solo las nuevas, 2 todas
    var versionParaAvisar by remember { mutableStateOf("") }
    var dialogo by remember { mutableStateOf("") }        // saldo, importar, exportar, rango, acerca
    var previa by remember { mutableStateOf<PreviaImportacion?>(null) }
    var archivoImportar by remember { mutableStateOf<android.net.Uri?>(null) }
    // Qué exportar (lo que se ve, todo o entre fechas) y desde / hasta del diálogo de exportar o del rango
    var desdeExportar by remember { mutableStateOf("") }
    var hastaExportar by remember { mutableStateOf("") }

    fun apilar(p: Pantalla) { pila.add(p) }
    fun volver() { if (pila.size > 1) pila.removeAt(pila.lastIndex) }
    fun reemplazar(p: Pantalla) { pila[pila.lastIndex] = p }

    LaunchedEffect(Unit) {
        c.avisos.collectLatest { a ->
            aviso = a
            delay(a.milisegundos)
            aviso = null
        }
    }
    // Versión nueva de la app (se busca cada vez que se abre: marca el menú; pregunta como mucho una vez por día)
    LaunchedEffect(Unit) {
        delay(4000)
        apps.buscarActualizacion(false) { v -> if (pila.size == 1) versionParaAvisar = v }
    }

    // Archivos: el selector de Android elige qué abrir y dónde guardar
    val elegirImportar = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val p = c.previsualizarImportacion(uri)
        if (!p.ok) c.avisar("No se pudo leer: ${p.error}")
        else { archivoImportar = uri; previa = p }
    }
    val elegirExportar = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) c.exportarEntre(uri, desdeExportar, hastaExportar).takeIf { it.isNotEmpty() }?.let { c.avisar("No se pudo guardar: $it") }
    }
    val elegirBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) c.backup(uri).takeIf { it.isNotEmpty() }?.let { c.avisar("No se pudo guardar: $it") }
    }

    fun abrir(accion: String) {
        when (accion) {
            "categorias" -> apilar(Pantalla.Categorias)
            "cuentas" -> apilar(Pantalla.Cuentas)
            "fijos" -> apilar(Pantalla.Fijos)
            "saldo" -> dialogo = "saldo"
            "importar" -> elegirImportar.launch(arrayOf("*/*"))
            "exportar" -> dialogo = "exportar"
            "backup" -> elegirBackup.launch(c.nombreBackup())
            "sinc" -> apilar(Pantalla.Sincronizacion)
            "apps" -> apilar(Pantalla.Apps)
            "acerca" -> dialogo = "acerca"
            "rango" -> dialogo = "rango"
            "resumen" -> { apilar(Pantalla.Resumen(c.resumen, c.nombreCuentaVista)); c.resumenVisto() }
        }
    }

    fun editar(m: FilaMov) {
        if (m.transferencia) c.transferencia(m.id)?.let { apilar(Pantalla.EditorTransf(it)) }
        else c.movimiento(m.id)?.let { apilar(Pantalla.EditorMov(it)) }
    }

    val acciones = AccionesPrincipal(
        abrirMenu = { alcance.launch { cajon.open() } },
        abrir = ::abrir,
        editar = ::editar,
        nuevo = { tipo -> apilar(Pantalla.EditorMov(c.nuevoMovimiento(tipo))) },
        transferir = { apilar(Pantalla.EditorTransf(c.nuevaTransferencia())) },
        repetir = { m ->
            if (m.transferencia) c.repetirTransferencia(m.id)?.let { apilar(Pantalla.EditorTransf(it)) }
            else c.repetir(m.id)?.let { apilar(Pantalla.EditorMov(it)) }
        },
        repetirTodosLosMeses = { m -> c.fijoDesdeMovimiento(m.id)?.let { apilar(Pantalla.EditorFijo(it)) } },
        borrar = c::borrar,
    )

    // Botón «atrás» de Android: cierra el menú o vuelve a la pantalla anterior antes de salir
    BackHandler(cajon.isOpen || pila.size > 1) {
        if (cajon.isOpen) alcance.launch { cajon.close() } else volver()
    }

    val ancho = LocalConfiguration.current.screenWidthDp.dp
    ModalNavigationDrawer(
        drawerState = cajon,
        gesturesEnabled = pila.size == 1,
        drawerContent = {
            ModalDrawerSheet(Modifier.width(minOf(ancho * 0.8f, 320.dp)), drawerContainerColor = colores.superficie) {
                Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState()).statusBarsPadding()) {
                    Text("Ingresos y Gastos", Modifier.padding(20.dp), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colores.tinta)
                    val items = listOf(
                        Triple("Categorías y presupuestos", "categorias", Icons.Filled.Category),
                        Triple("Cuentas", "cuentas", Icons.Filled.AccountBalance),
                        Triple("Movimientos fijos", "fijos", Icons.Filled.EventRepeat),
                        Triple("Saldo inicial", "saldo", Icons.Filled.AccountBalanceWallet),
                        Triple("Importar CSV (también de ExpenLess)", "importar", Icons.Filled.FileOpen),
                        Triple("Exportar CSV", "exportar", Icons.Filled.TableView),
                        Triple("Copia de seguridad", "backup", Icons.Filled.Backup),
                        Triple("Sincronizar con la PC", "sinc", Icons.Filled.Sync),
                        Triple("Apps y actualizaciones", "apps", Icons.Filled.SystemUpdate),
                        Triple("Acerca de", "acerca", Icons.Filled.Info),
                    )
                    for ((texto, accion, icono) in items) {
                        ItemMenuApp(texto, icono, destacado = accion == "apps" && apps.versionNueva.isNotEmpty()) {
                            alcance.launch { cajon.close() }
                            abrir(accion)
                        }
                    }
                    // Qué cambió e informe de fallas; dejarlo apretado prende el modo Sebastián (escondido)
                    ItemMenuApp("Novedades", Icons.Filled.NewReleases, alMantener = { novedades.alternarDesarrollador() }) {
                        alcance.launch { cajon.close() }
                        verNovedades = 2
                    }
                    Linea(Modifier.padding(vertical = 8.dp))
                    // El menú queda abierto: se ve el cambio enseguida
                    ItemMenuApp(if (oscuro) "Modo claro" else "Modo oscuro", if (oscuro) Icons.Filled.LightMode else Icons.Filled.DarkMode) {
                        ModoTema.alternar(contexto, oscuro)
                    }
                }
            }
        },
    ) {
        Box(Modifier.fillMaxSize().background(colores.fondo)) {
            when (val p = pila.last()) {
                Pantalla.Principal -> PantallaPrincipal(c, apps.versionNueva.isNotEmpty(), acciones, paginas, listaMovimientos)
                is Pantalla.EditorMov -> key(p) {
                    EditorMovimiento(c, p.datos, ::volver) { nuevo -> reemplazar(Pantalla.EditorMov(nuevo)) }
                }
                is Pantalla.EditorTransf -> key(p) {
                    EditorTransferencia(c, p.datos, ::volver) { nuevo -> reemplazar(Pantalla.EditorTransf(nuevo)) }
                }
                is Pantalla.EditorFijo -> key(p) { EditorFijo(c, p.datos, ::volver) }
                Pantalla.Categorias -> PantallaCategorias(c, ::volver)
                Pantalla.Cuentas -> PantallaCuentas(c, ::volver)
                Pantalla.Fijos -> PantallaFijos(c, ::volver) { f -> apilar(Pantalla.EditorFijo(f)) }
                Pantalla.Sincronizacion -> PantallaSincronizacion(c, ::volver)
                is Pantalla.Resumen -> PantallaResumen(p.datos, p.cuenta, ::volver)
                Pantalla.Apps -> Pagina("Apps y actualizaciones", ::volver) {
                    Box(Modifier.weight(1f)) { PaginaApps(apps, "Ingresos y Gastos") }
                }
            }
            AvisoFlotante(aviso, if (pila.size == 1) 90.dp else 24.dp) { aviso = null }
        }
    }

    // ---------------------------------------------------------------- diálogos
    when (dialogo) {
        "saldo" -> {
            var texto by remember { mutableStateOf(c.saldoInicialTexto()) }
            var error by remember { mutableStateOf("") }
            Dialogo("Saldo inicial", aceptar = "Aceptar", cancelar = "Cancelar", alAceptar = {
                if (c.fijarSaldoInicial(texto)) dialogo = "" else error = "No es un monto válido. Ejemplo: 150.000,00"
            }, alCancelar = { dialogo = "" }) {
                Text("Plata que había en la cuenta antes del primer movimiento cargado. Puede ser negativo (por ejemplo -5.000).",
                    color = colores.tinta)
                CampoTexto(texto, { texto = it; error = "" }, Modifier.fillMaxWidth(), teclado = KeyboardType.Decimal, alineadoDerecha = true)
                if (error.isNotEmpty()) Text(error, color = ROJO_ERROR)
            }
        }
        "exportar" -> {
            var opcion by remember { mutableIntStateOf(0) }       // 0 lo que se ve, 1 todo, 2 entre fechas
            var desde by remember { mutableStateOf(c.desdeIso.ifEmpty { hoyIso() }) }
            var hasta by remember { mutableStateOf(c.hastaIso.ifEmpty { hoyIso() }) }
            var calendario by remember { mutableStateOf("") }
            Dialogo("Exportar CSV", aceptar = "Aceptar", cancelar = "Cancelar", alAceptar = {
                // Fechas al revés: se avisa antes de abrir el selector (si no, deja creado un archivo vacío)
                if (opcion == 2 && desde > hasta) { c.avisar("La fecha «hasta» es anterior a «desde»."); dialogo = "" }
                else {
                    when (opcion) {
                        1 -> { desdeExportar = ""; hastaExportar = "" }
                        2 -> { desdeExportar = desde; hastaExportar = hasta }
                        else -> { desdeExportar = c.desdeIso; hastaExportar = c.hastaIso }
                    }
                    dialogo = ""
                    elegirExportar.launch(if (opcion == 0) c.nombreExportacion() else c.nombreExportacionEntre(desdeExportar, hastaExportar))
                }
            }, alCancelar = { dialogo = "" }) {
                Radio("Lo que se ve: ${c.periodoTexto}", opcion == 0) { opcion = 0 }
                Radio("Todo", opcion == 1) { opcion = 1 }
                Radio("Entre estas fechas:", opcion == 2) { opcion = 2 }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BotonFecha("Desde ${isoAlReves(desde)}", Modifier.weight(1f), habilitado = opcion == 2) { calendario = "desde" }
                    BotonFecha("Hasta ${isoAlReves(hasta)}", Modifier.weight(1f), habilitado = opcion == 2) { calendario = "hasta" }
                }
            }
            when (calendario) {
                "desde" -> SelectorFecha(desde, { desde = it; calendario = "" }, { calendario = "" })
                "hasta" -> SelectorFecha(hasta, { hasta = it; calendario = "" }, { calendario = "" })
            }
        }
        // «Entre fechas…»: ver (y comparar con los mismos días antes) un rango a elección
        "rango" -> {
            var desde by remember { mutableStateOf(c.desdeIso.ifEmpty { hoyIso() }) }
            var hasta by remember { mutableStateOf(c.hastaIso.ifEmpty { hoyIso() }) }
            var calendario by remember { mutableStateOf("") }
            Dialogo("Ver entre fechas", aceptar = "Aceptar", cancelar = "Cancelar",
                alAceptar = { dialogo = ""; c.verRango(desde, hasta) }, alCancelar = { dialogo = "" }) {
                Text("Las tarjetas y los totales se comparan con la misma cantidad de días justo antes.", color = colores.tintaSecundaria)
                BotonFecha("Desde: ${fechaTexto(desde)}", Modifier.fillMaxWidth()) { calendario = "desde" }
                BotonFecha("Hasta: ${fechaTexto(hasta)}", Modifier.fillMaxWidth()) { calendario = "hasta" }
            }
            when (calendario) {
                "desde" -> SelectorFecha(desde, { desde = it; calendario = "" }, { calendario = "" })
                "hasta" -> SelectorFecha(hasta, { hasta = it; calendario = "" }, { calendario = "" })
            }
        }
        "acerca" -> Dialogo("Ingresos y Gastos ${c.version}",
            "Ingresos, gastos y saldo de la cuenta, en pesos argentinos.\n\n" +
                "Se sincroniza con Ingresos y Gastos de la PC (Linux).\n\n" +
                "Todos los días guarda sola una copia de la base dentro de la app (quedan las últimas 7). " +
                "Para tener una afuera del celular, usá «Copia de seguridad».\n\n" +
                "Hecho en Kotlin.",
            aceptar = "Cerrar", cancelar = null, alAceptar = { dialogo = "" }, alCancelar = { dialogo = "" })
    }

    // Confirmar la importación: cuántos se agregan, cuántos ya estaban y qué no se pudo leer
    previa?.let { d ->
        var t = if (d.nuevos > 0) "Se van a agregar ${d.nuevos} movimiento(s)." else "No hay movimientos nuevos para agregar."
        if (d.repetidos > 0) t += "\n${d.repetidos} ya estaba(n) cargado(s) y no se duplica(n)."
        if (d.categorias.isNotEmpty()) t += "\n\nCategorías nuevas: ${d.categorias}"
        if (d.avisos > 0) t += "\n\n${d.avisos} renglón(es) no se pudieron leer:\n${d.detalleAvisos}"
        if (d.nuevos > 0)
            Dialogo("Importar", t, aceptar = "Aceptar", cancelar = "Cancelar", alAceptar = {
                previa = null
                archivoImportar?.let { u -> c.importar(u).takeIf { it.isNotEmpty() }?.let { c.avisar("No se pudo leer: $it") } }
            }, alCancelar = { previa = null })
        else Dialogo("Importar", t, aceptar = "Cerrar", cancelar = null, alAceptar = { previa = null }, alCancelar = { previa = null })
    }

    // Lo nuevo de esta versión: se abre solo la primera vez
    if (verNovedades != 0) {
        DialogoNovedades(novedades, soloNuevas = verNovedades == 1) {
            if (verNovedades == 1) novedades.marcarVistas()
            verNovedades = 0
        }
    }
    if (versionParaAvisar.isNotEmpty()) {
        Dialogo("Versión nueva",
            "Hay una versión nueva de Ingresos y Gastos: la $versionParaAvisar (tenés la ${apps.versionPropia}).\n\n¿La instalo ahora?",
            alAceptar = { versionParaAvisar = ""; apps.actualizarEstaApp(); apilar(Pantalla.Apps) },
            alCancelar = { versionParaAvisar = "" })
    }
}

/** Opción de un grupo (RadioButton). */
@Composable
private fun Radio(texto: String, elegida: Boolean, alTocar: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = alTocar), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(elegida, alTocar, colors = RadioButtonDefaults.colors(selectedColor = colores.acento))
        Text(texto, color = colores.tinta)
    }
}

/** Una fila del menú lateral, con un ícono de Material (ItemMenu.qml). */
@Composable
private fun ItemMenuApp(texto: String, icono: ImageVector, destacado: Boolean = false, alMantener: (() -> Unit)? = null,
                        alTocar: () -> Unit) {
    val c = colores
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(10.dp))
            .background(if (destacado) c.naranjaSuave else Color.Transparent)
            .combinedClickableCompat(true, alTocar, alMantener)
            .padding(start = 12.dp, end = 8.dp, top = 13.dp, bottom = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icono, null, Modifier.size(22.dp), tint = if (destacado) c.naranja else c.tintaSecundaria)
        Text(texto, Modifier.weight(1f), color = if (destacado) c.naranja else c.tinta,
            fontWeight = if (destacado) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (destacado) Insignia("Nueva versión", c.naranja)
    }
}
