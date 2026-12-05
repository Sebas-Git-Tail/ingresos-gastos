// Emparejar el celular con la PC (una vez) y sincronizar.
package ar.ingresosgastos.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ar.ingresosgastos.app.Controlador
import com.sebastian.comun.sinc.ClienteSinc
import com.sebastian.comun.ui.Dialogo
import com.sebastian.comun.ui.Seccion
import com.sebastian.comun.ui.colores

@Composable
fun PantallaSincronizacion(c: Controlador, alVolver: () -> Unit) {
    val encontradas = remember { mutableStateListOf<ClienteSinc.Encontrado>() }
    var buscando by remember { mutableStateOf(false) }
    var emparejandoOtra by remember { mutableStateOf(false) }
    var host by remember { mutableStateOf("") }
    var puerto by remember { mutableStateOf(c.puertoPorDefecto.toString()) }
    var codigo by remember { mutableStateOf("") }
    var nombre by remember { mutableStateOf(c.nombreDispositivo) }
    var olvidar by remember { mutableStateOf(false) }

    fun buscar() {
        encontradas.clear()
        buscando = true
        c.buscarPcs({ e ->
            encontradas += e
            if (host.isEmpty()) { host = e.host; puerto = e.puerto.toString() }
        }, { buscando = false })
    }
    LaunchedEffect(Unit) {
        if (!c.pcEmparejada) buscar()
        c.sincTerminadas.collect { ok -> if (ok) emparejandoOtra = false }
    }
    // El nombre se guarda al salir (como onEditingFinished)
    DisposableEffect(Unit) { onDispose { if (nombre != c.nombreDispositivo) c.fijarNombreDispositivo(nombre) } }

    Pagina("Sincronizar con la PC", alVolver) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // ---- Ya emparejado
            if (c.pcEmparejada && !emparejandoOtra) {
                Seccion {
                    Text(c.nombrePc, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colores.tinta)
                    Text(c.direccionPc, color = colores.tintaSecundaria)
                    Text(c.ultimaSincTexto, color = colores.tintaSecundaria)
                    Button({ c.sincronizar() }, Modifier.fillMaxWidth().height(48.dp), enabled = !c.sincronizando,
                        colors = ButtonDefaults.buttonColors(containerColor = colores.acento, contentColor = Color.White)) {
                        Text(if (c.sincronizando) "Sincronizando…" else "Sincronizar ahora")
                    }
                    Text("Se sincroniza solo al abrir la app y un rato después de cada cambio, si la PC está a mano.",
                        fontSize = 12.sp, color = colores.tintaApagada)
                    Row {
                        TextButton({ emparejandoOtra = true; buscar() }, colors = ButtonDefaults.textButtonColors(contentColor = colores.azul)) {
                            Text("Emparejar otra vez")
                        }
                        TextButton({ olvidar = true }, colors = ButtonDefaults.textButtonColors(contentColor = colores.azul)) {
                            Text("Olvidar esta PC")
                        }
                    }
                }
            }

            // ---- Emparejar
            if (!c.pcEmparejada || emparejandoOtra) {
                Text("1. En la PC, abrí Ingresos y Gastos → menú (las tres rayitas) → «Sincronizar con el celular…» → «Mostrar código».\n" +
                    "2. Elegí la PC acá abajo (o escribí su dirección).\n3. Escribí el código de 6 números.", color = colores.tinta)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("PCs en este Wi-Fi", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = colores.tinta)
                    if (buscando) CircularProgressIndicator(Modifier.size(24.dp), color = colores.acento, strokeWidth = 2.dp)
                    TextButton(::buscar, enabled = !buscando, colors = ButtonDefaults.textButtonColors(contentColor = colores.azul)) { Text("Buscar") }
                }
                for (e in encontradas) {
                    val elegida = host == e.host
                    Text("${e.nombre}  (${e.host})", Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .background(if (elegida) colores.acentoSuave else Color.Transparent)
                        .clickable { host = e.host; puerto = e.puerto.toString() }.padding(12.dp),
                        color = if (elegida) colores.azul else colores.tinta)
                }
                if (!buscando && encontradas.isEmpty())
                    Text("No apareció ninguna. Revisá que en la PC esté activada la sincronización, o escribí la dirección " +
                        "que muestra la PC (con Tailscale, la que empieza con 100.).", fontSize = 12.sp, color = colores.tintaApagada)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CampoTexto(host, { host = it }, Modifier.weight(1f), ayuda = "Dirección de la PC (ej. 192.168.0.10)",
                        teclado = KeyboardType.Uri, mayusculas = false)
                    CampoTexto(puerto, { puerto = it.filter(Char::isDigit) }, Modifier.width(96.dp), teclado = KeyboardType.Number, centrado = true)
                }
                CampoTexto(codigo, { if (it.length <= 7) codigo = it }, Modifier.fillMaxWidth(), ayuda = "Código de 6 números",
                    teclado = KeyboardType.Number, centrado = true, tamano = 22)
                Button({ c.emparejar(host, puerto.toIntOrNull() ?: 0, codigo) }, Modifier.fillMaxWidth().height(48.dp),
                    enabled = !c.sincronizando && host.isNotEmpty() && codigo.count(Char::isDigit) == 6,
                    colors = ButtonDefaults.buttonColors(containerColor = colores.acento, contentColor = Color.White)) {
                    Text(if (c.sincronizando) "Emparejando…" else "Emparejar")
                }
            }

            if (c.estadoSinc.isNotEmpty()) Text(c.estadoSinc, color = colores.tinta)

            Text("Nombre de este celular", Modifier.padding(top = 12.dp), color = colores.tintaSecundaria)
            CampoTexto(nombre, { nombre = it }, Modifier.fillMaxWidth())
        }
    }

    if (olvidar) {
        Dialogo("¿Olvidar «${c.nombrePc}»?",
            "Los datos del celular no se borran. Para volver a sincronizar hay que emparejar de nuevo.",
            alAceptar = { olvidar = false; c.olvidarPc() }, alCancelar = { olvidar = false })
    }
}
