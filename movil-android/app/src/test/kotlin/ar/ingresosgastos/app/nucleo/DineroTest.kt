// Los mismos casos que tests/tst_dinero.cpp de la PC, más los de reportes.cpp.
package ar.ingresosgastos.app.nucleo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DineroTest {
    @Test fun formatear() {
        assertEquals("$ 0,00", formatearPesos(0))
        assertEquals("$ 0,05", formatearPesos(5))
        assertEquals("$ 1.234,56", formatearPesos(123456))
        assertEquals("$ 1.234.567.890,12", formatearPesos(123456789012))
        assertEquals("-$ 50,00", formatearPesos(-5000))
        assertEquals("+$ 1.500,00", formatearPesosConSigno(150000))
        assertEquals("-$ 1.500,00", formatearPesosConSigno(-150000))
        assertEquals("$ 0,00", formatearPesosConSigno(0))
        assertEquals("-$ ", formatearPesos(Long.MIN_VALUE).take(3))
        assertEquals("-$ 92.233.720.368.547.758,08", formatearPesos(Long.MIN_VALUE))
    }

    @Test fun formatearCorto() {
        assertEquals("$ 0", formatearPesosCorto(0))
        assertEquals("$ 800", formatearPesosCorto(80000))
        assertEquals("$ 9.500", formatearPesosCorto(950000))
        assertEquals("$ 15 mil", formatearPesosCorto(1500000))
        assertEquals("$ 250,5 mil", formatearPesosCorto(25050000))
        assertEquals("$ 1,5 M", formatearPesosCorto(150000000))
        assertEquals("$ 2 M", formatearPesosCorto(200000000))
        assertEquals("-$ 1,5 M", formatearPesosCorto(-150000000))
        assertEquals("$ 12,3 mil", formatearPesosCorto(1225000))      // 12,25: la mitad para arriba, como Qt
    }

    @Test fun numeroParaCsv() {
        assertEquals("1234,56", formatearNumero(123456))
        assertEquals("-0,05", formatearNumero(-5))
    }

    @Test fun parsear() {
        val validos = mapOf("1234" to 123400L, "1.234" to 123400L, "1.234.567" to 123456700L, "1.234,56" to 123456L,
            "1234,5" to 123450L, "$ 1.234,56" to 123456L, "1234.56" to 123456L, ",50" to 50L, "0" to 0L, "+500" to 50000L)
        for ((t, c) in validos) assertEquals(t, c, parsearPesos(t))
        for (t in listOf("", "mil", "12,345", "-5", "1,234.56", "1,2,3", "99999999999999999999")) assertNull(t, parsearPesos(t))
    }

    @Test fun parsearConSigno() {
        assertEquals(-123456L, parsearPesos("-1.234,56", true))
        assertEquals(-5000L, parsearPesos("-$ 50", true))
        assertEquals(-5000L, parsearPesos("−50", true))
    }

    @Test fun sumasExactas() {
        assertEquals(parsearPesos("0,30"), parsearPesos("0,10")!! + parsearPesos("0,20")!!)
    }

    @Test fun fechas() {
        assertEquals(LocalDate.of(2026, 11, 1), parsearFecha("01/11/2026"))
        assertEquals(LocalDate.of(2026, 2, 1), parsearFecha("1/2/2026"))
        assertEquals(LocalDate.of(2026, 11, 1), parsearFecha("2026-11-01"))
        assertEquals(LocalDate.of(2025, 12, 31), parsearFecha("31-12-2025"))
        assertEquals(LocalDate.of(2026, 1, 31), parsearFecha("31/01/26"))
        assertNull(parsearFecha("31/02/2026"))
        assertNull(parsearFecha("ayer"))
        assertNull(parsearFecha(""))
        assertNull(parsearFecha("1/2/26 10:00"))
    }

    @Test fun meses() {
        assertEquals("Enero", nombreMes(1))
        assertEquals("Septiembre", nombreMes(9))
        assertEquals("Dic", nombreMesCorto(12))
        assertEquals("", nombreMes(13))
    }

    @Test fun normalizarYSimplificar() {
        assertEquals("telefono", normalizar("Teléfono"))
        assertEquals("ano", normalizar("AÑO"))
        assertEquals("a b c", "  a \t b  c \n".simplificado())
        assertEquals("x", " x ".recortado())
        // el mismo hash que QCryptographicHash::Sha1 (left 32)
        assertEquals("a9993e364706816aba3e25717850c26c", hash32("abc"))
    }

    @Test fun etiquetas() {
        assertEquals(listOf("#vacaciones", "#2026"), etiquetasDe("Pasajes #vacaciones #2026 #Vacaciones"))
        assertEquals(listOf("#auto-nuevo", "#año"), etiquetasDe("#auto-nuevo y #año, sin#esto"))
        assertTrue(etiquetasDe("sin etiquetas # sola").isEmpty())
        // Espacio duro y salto de línea también separan (como PCRE2 con propiedades Unicode); los dígitos de otros alfabetos son letras de la etiqueta
        assertEquals(listOf("#uno", "#dos_tres", "#ñandú", "#٣٤"), etiquetasDe("a\u00A0#uno\n#dos_tres x #ñandú #٣٤"))   // igual que la PC en C++
    }

    @Test fun filtrosDeMonto() {
        val b = Busqueda("super >1.000 <=3000")
        assertTrue(b.coincide("supermercado", 300000))
        assertTrue(!b.coincide("supermercado", 300001))
        assertTrue(!b.coincide("supermercado", 100000))
        assertTrue(!b.coincide("farmacia", 200000))
        val r = interpretarFiltroMonto("5000-2000")!!
        assertEquals(200000L, r.minimo)
        assertEquals(500000L, r.maximo)
        assertNull(interpretarFiltroMonto("15.000"))
        assertEquals(299999L, interpretarFiltroMonto("<3000")!!.maximo)
    }

    @Test fun periodos() {
        val nov1 = LocalDate.of(2026, 11, 1)
        val nov30 = LocalDate.of(2026, 11, 30)
        assertEquals(LocalDate.of(2026, 10, 1) to LocalDate.of(2026, 10, 31), periodoAnterior(nov1, nov30))
        assertEquals("noviembre 2026", nombrePeriodo(nov1, nov30))
        assertEquals("en octubre 2026", textoPeriodoAnterior(nov1, nov30))
        assertEquals("2025", nombrePeriodo(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31)))
        assertEquals("1/3/2026 al 10/3/2026", nombrePeriodo(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 10)))
        assertEquals("en los 10 días anteriores", textoPeriodoAnterior(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 10)))
        assertEquals(LocalDate.of(2026, 9, 1) to LocalDate.of(2026, 10, 31),
            rangoMovido(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 31), -1))
        assertEquals("+12 %", textoVariacion(112, 100))
        assertEquals("−5 %", textoVariacion(95, 100))
        assertEquals("igual", textoVariacion(1000, 1001))
        assertEquals("", textoVariacion(5, 0))
        assertEquals("+3 %", textoVariacion(1025, 1000))     // 2,5 -> 3 (std::lround)
        assertEquals(-1, signoVariacion(95, 100))
    }
}
