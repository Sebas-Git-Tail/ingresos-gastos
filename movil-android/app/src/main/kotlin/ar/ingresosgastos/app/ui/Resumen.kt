// «Tu mes en cinco tarjetas»: qué subió, qué bajó, el gasto más grande, el día más caro y cuánto quedó.
package ar.ingresosgastos.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ar.ingresosgastos.app.nucleo.TarjetaMes
import ar.ingresosgastos.app.nucleo.TextosResumenMes
import com.sebastian.comun.ui.colores

/** cuenta: el nombre de la que se mira; vacío = todas. */
@Composable
fun PantallaResumen(t: TextosResumenMes, cuenta: String, alVolver: () -> Unit) {
    Pagina(t.mes, alVolver) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (cuenta.isNotEmpty()) Text("Solo la cuenta $cuenta", color = colores.tintaSecundaria)
            for (k in t.tarjetas) TarjetaResumen(k)
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

@Composable
private fun TarjetaResumen(t: TarjetaMes) {
    val forma = RoundedCornerShape(10.dp)
    Box(Modifier.fillMaxWidth().clip(forma).background(colores.superficie).border(1.dp, colores.borde, forma)) {
        // Rayita del color de la categoría, como en las tarjetas de la pantalla principal
        Box(Modifier.matchParentSize().padding(1.dp)) {
            Box(Modifier.fillMaxHeight().width(4.dp).clip(RoundedCornerShape(2.dp)).background(if (t.color >= 0) colorSerie(t.color) else Color.Transparent))
        }
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(t.titulo, fontSize = 13.sp, color = colores.tintaSecundaria)
            Text(t.valor, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, color = colorMonto(t.signoValor))
            if (t.renglon.isNotEmpty())
                Text(t.renglon, fontSize = 15.sp, color = colorMonto(t.signoRenglon), maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(t.detalle, fontSize = 13.sp, color = colores.tintaSecundaria)
        }
    }
}
