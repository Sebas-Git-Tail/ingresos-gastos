// Ingresos y Gastos en Kotlin contra la PC de verdad: Cuentas de nucleo/ y el servidor de comun/ en C++
// (herramientas/servidor_ig). Comprueba que calculan igual (las mismas órdenes dan las mismas respuestas),
// que abren las mismas bases y que emparejan y sincronizan como hoy (las situaciones de tests/tst_sinc.cpp).
// Si no está compilado, se saltea:
//   cmake -S herramientas/servidor_ig -B build/servidor_ig -G Ninja && cmake --build build/servidor_ig
package ar.ingresosgastos.app.nucleo

import com.sebastian.comun.sinc.ClienteSinc
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.sql.DriverManager
import java.time.LocalDate
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class CruzadaTest {
    @get:Rule val dir = TemporaryFolder()

    /** La PC: un proceso servidor_ig. */
    inner class Pc(ruta: String = ":memory:", conServidor: Boolean = true) {
        private val proceso: Process
        private val lineas = LinkedBlockingQueue<String>()
        val puerto: Int

        init {
            val binario = File(System.getenv("SERVIDOR_IG") ?: "../build/servidor_ig/servidor_ig")
            assumeTrue("falta compilar ${binario.path}", binario.canExecute())
            val args = mutableListOf(binario.absolutePath, ruta)
            if (!conServidor) args += "sin-servidor"
            proceso = ProcessBuilder(args).redirectErrorStream(true).start()
            procesos += proceso
            Thread { BufferedReader(InputStreamReader(proceso.inputStream, Charsets.UTF_8)).forEachLine { lineas.put(it) } }
                .apply { isDaemon = true }.start()
            puerto = esperar("PUERTO").toInt()
        }

        fun mandar(c: String) { proceso.outputStream.write("$c\n".toByteArray()); proceso.outputStream.flush() }

        fun esperar(vararg prefijos: String): String {
            while (true) {
                val l = lineas.poll(15, TimeUnit.SECONDS) ?: throw AssertionError("la PC no dijo ${prefijos.toList()}")
                for (p in prefijos) {
                    if (l == p) return ""
                    if (l.startsWith("$p ")) return l.removePrefix("$p ")
                }
            }
        }

        /** Una orden y su respuesta (sin los avisos de la sincronización). */
        fun pedir(c: String): String {
            mandar(c)
            while (true) {
                val l = lineas.poll(15, TimeUnit.SECONDS) ?: throw AssertionError("la PC no contestó «$c»")
                if (l.startsWith("SINCRONIZADO") || l.startsWith("EMPAREJADO") || l.startsWith("FALLO")) continue
                return l
            }
        }

        fun ok(c: String): Long {
            val r = pedir(c)
            if (!r.startsWith("OK")) throw AssertionError("la PC dijo que no a «$c»: $r")
            return r.removePrefix("OK").trim().substringBefore(' ').toLongOrNull() ?: 0L
        }

        fun resumen(): List<String> { val a = JSONArray(pedir("resumen").removePrefix("RESUMEN ")); return List(a.length()) { a.getString(it) } }
        fun cambios(): JSONArray = JSONArray(pedir("cambios 0").removePrefix("CAMBIOS "))
        fun salir() { mandar("salir"); proceso.waitFor(5, TimeUnit.SECONDS) }
    }

    private val procesos = mutableListOf<Process>()
    @After fun terminar() { procesos.forEach { it.destroy() } }

    private fun cuentasEnMemoria() = Cuentas(":memory:") { BdJdbc(it) }.also { assertTrue(it.errorApertura, it.abierta) }

    /** Respuesta comparable: las listas JSON, una línea por elemento; los textos JSON, sin escapes. */
    private fun canon(r: String): String {
        for (p in listOf("RESUMEN ", "INFORME ", "MES ")) if (r.startsWith(p)) {
            val a = JSONArray(r.removePrefix(p))
            return p + List(a.length()) { a.getString(it) }.joinToString("\n")
        }
        return Regex(""""(?:[^"\\]++|\\.)*+"""").replace(r) { "«" + JSONArray("[${it.value}]").getString(0) + "»" }
    }

    /** Manda cada orden a la PC y al celular y compara la respuesta, el resumen y el número de cambio. */
    private fun guion(pc: Pc, kt: Interprete, vararg ordenes: String) {
        for (o in ordenes) {
            assertEquals(o, canon(pc.pedir(o)), canon(kt.ejecutar(o)))
            assertEquals("resumen después de «$o»", canon(pc.pedir("resumen")), canon(kt.ejecutar("resumen")))
            assertEquals("secuencia después de «$o»", pc.pedir("secuencia"), kt.ejecutar("secuencia"))
        }
    }

    private fun csv(texto: String) = JSONObject.quote(texto)

    // ---------------------------------------------------------------- las mismas órdenes, las mismas respuestas

    @Test fun lasMismasOrdenesDanLoMismo() {
        val pc = Pc(conServidor = false)
        val kt = Interprete(cuentasEnMemoria())
        guion(pc, kt,
            // categorías: orden alfabético en castellano, repetidas, vacías, colores
            "categoria gasto Farmacia", "categoria gasto farmacia", "categoria ingreso Farmacia", "categoria gasto    ",
            "categoria gasto Ñandú", "categoria gasto Árboles", "categoria gasto Zapatería", "categoria gasto aaa",
            "categoria gasto Telefono", "categoria gasto  Obra   social ", "categoria ingreso Propinas Ariel", "categoria gasto Propinas Ariel",
            "categoria gasto Transferencia entre cuentas",
            "informe - - 2026 11",
            "renombrarCat 11 Farmacia y perfumería", "renombrarCat 11 supermercado", "renombrarCat 11 FARMACIA Y PERFUMERÍA",
            "renombrarCat 999 X", "renombrarCat 11 ", "color 11 5", "color 11 8", "color 11 -1", "color 999 1",
            "presupuesto 1 5000000", "presupuesto 9 100", "presupuesto 1 -5", "presupuesto 2 120000",
            // movimientos y validaciones
            """mov {"f":"2026-11-01","cat":1,"mo":1543050,"d":"Coto #super #Casa"}""",
            """mov {"f":"2026-11-03","cat":1,"mo":120000,"d":"  Chino #super  "}""",
            """mov {"f":"2026-10-28","cat":10,"mo":80000000,"d":"Octubre"}""",
            """mov {"f":"2026-11-05","cat":2,"mo":450000,"d":"SUBE #casa"}""",
            """mov {"f":"2025-12-31","cat":9,"mo":500,"d":"Viejo"}""",
            """mov {"f":"2099-01-01","cat":9,"mo":700,"d":"Futuro"}""",
            """mov {"f":"2026-11-01","cat":1,"mo":0,"d":"Cero"}""",
            """mov {"f":"2026-02-30","cat":1,"mo":10,"d":"Fecha mala"}""",
            """mov {"f":"2026-11-01","cat":0,"mo":10,"d":"Sin categoría"}""",
            """mov {"f":"2026-11-01","cat":999,"mo":10,"d":"Categoría que no está"}""",
            """mov {"f":"2026-11-01","cat":1,"mo":10,"d":"Cuenta que no está","cu":999}""",
            """mov {"id":2,"f":"2026-11-04","cat":2,"mo":130000,"d":"Chino (editado)"}""",
            """mov {"id":999,"f":"2026-11-04","cat":2,"mo":130000,"d":"No existe"}""",
            "eliminar 4", "eliminar 4", "restaurar 4", "restaurar 4", "restaurar 999",
            // cuentas de dinero
            "cuenta 100000 Banco", "cuenta 0 banco", "cuenta 0   ", "cuenta 2500 Mercado Pago",
            "renombrarCuenta 2 Banco Nación", "renombrarCuenta 3 banco nación", "renombrarCuenta 3 ",
            "saldoCuenta 2 200000", "saldoCuenta 999 1", "saldoInicial 5000000",
            """mov {"f":"2026-11-06","cat":1,"mo":30000,"d":"Con tarjeta","cu":2}""",
            "verCuenta 2", "informe 2026-11-01 2026-11-30 2026 11", "saldoInicial 7", "verCuenta 0",
            "eliminarCuenta 1 0", "eliminarCuenta 2 0", "eliminarCuenta 2 2", "eliminarCuenta 2 999",
            // transferencias
            """transf {"f":"2026-11-10","de":1,"a":1,"mo":100,"d":"Igual"}""",
            """transf {"f":"2026-11-10","de":1,"a":3,"mo":0,"d":"Cero"}""",
            """transf {"f":"2026-11-10","de":0,"a":3,"mo":100,"d":"Sin cuenta"}""",
            """transf {"f":"2026-11-10","de":1,"a":999,"mo":100,"d":"No está"}""",
            """transf {"f":"2026-11-10","de":1,"a":3,"mo":30000,"d":"Cargar MP"}""",
            """transf {"id":13,"f":"2026-11-11","de":1,"a":3,"mo":40000,"d":"Cargar MP (editada)"}""",
            """transf {"id":1,"f":"2026-11-11","de":1,"a":3,"mo":40000,"d":"No es transferencia"}""",
            "informe - - 2026 11", "verCuenta 3", "informe - - 2026 11", "verCuenta 0",
            "eliminar 12", "informe - - 2026 11", "restaurar 13", "informe - - 2026 11",
            "eliminarCuenta 3 2", "informe - - 2026 11",
            // categorías con movimientos
            "eliminarCat 2 0", "eliminarCat 2 10", "eliminarCat 2 2", "eliminarCat 2 8", "eliminarCat 3 0", "eliminarCat 999 0",
            "categoria gasto Vestimenta", "informe - - 2026 11",
            // movimientos fijos
            """fijo {"cat":4,"mo":0,"dia":10,"de":"2026-08-15"}""",
            """fijo {"cat":4,"mo":100,"dia":32,"de":"2026-08-15"}""",
            """fijo {"cat":4,"mo":100,"dia":10,"de":""}""",
            """fijo {"cat":4,"mo":100,"dia":10,"de":"2026-08-15","ha":"2026-08-01"}""",
            """fijo {"cat":999,"mo":100,"dia":10,"de":"2026-08-15"}""",
            """fijo {"cat":4,"mo":100,"dia":10,"de":"2026-08-15","cu":999}""",
            """fijo {"cat":4,"mo":1599900,"dia":10,"de":"2026-08-15","d":"Fibra"}""",
            """fijo {"cat":10,"mo":90000000,"dia":31,"de":"2026-01-31","ha":"2026-06-30","d":"Sueldo"}""",
            """fijo {"cat":5,"mo":5000,"dia":1,"de":"2026-01-01","ac":false,"d":"Apagado"}""",
            "generar 2026-12-05", "generar 2026-12-05", "informe 2026-01-01 2026-12-31 2026 2",
            """fijo {"id":1,"cat":4,"mo":1700000,"dia":12,"de":"2026-08-15","d":"Fibra nueva"}""",
            """fijo {"id":999,"cat":4,"mo":1700000,"dia":12,"de":"2026-08-15"}""",
            "generar 2027-01-20", "eliminarFijo 2", "eliminarFijo 2", "generar 2027-03-01",
            // importar
            "previsualizar " + csv("Fecha;Tipo;Categoría;Monto;Descripción;Cuenta\n01/11/2026;Gasto;Supermercado;15430,50;Coto #super #Casa;\n" +
                "02/11/2026;Gasto;Kiosco;500;Café;Efectivo\n02/11/2026;Gasto;Kiosco;500;Café;Efectivo\n" +
                "03/11/2026;Ingreso;;1000;Changa;\n31/02/2026;Gasto;X;1;;\n04/11/2026;Gasto;Transferencia entre cuentas;300;Pasé;\n" +
                "05/11/2026;Préstamo;X;1;;\n"),
            "importar " + csv("Fecha;Tipo;Categoría;Monto;Descripción;Cuenta\n01/11/2026;Gasto;Supermercado;15430,50;Coto #super #Casa;\n" +
                "02/11/2026;Gasto;Kiosco;500;Café;Efectivo\n02/11/2026;Gasto;Kiosco;500;Café;Efectivo\n" +
                "03/11/2026;Ingreso;;1000;Changa;\n31/02/2026;Gasto;X;1;;\n04/11/2026;Gasto;Transferencia entre cuentas;300;Pasé;\n"),
            "importar " + csv("Fecha,Monto,Detalle\n2026-11-07,-1200,Panadería\n2026-11-08,\"1.500,50\",Venta\n"),
            "importar " + csv("Nombre;Apellido\nJuan;Pérez\n"),
            "importar " + csv("Account Id,Account Description,Transaction Date,Creation date,Transaction Id,Transaction Name," +
                "Transaction Description,Currency Id,Currency symbol,Expense or Income,Amount,Category Id,Category Name," +
                "Subcategory Id,Subcategory Name\n" +
                "1,1,23/10/2026,x,29,,,2,$,-1,11290.5,5,Domiciliarios,10,Gas\n" +
                "1,1,21/9/2026,x,28,Cinto, medias.,Cinto, medias.,2,$,-1,13500,10,Vestimenta,32,Vestimenta \n" +
                "1,1,1/6/2026,x,26,,,3,US$,-1,50,9,Viajes,28,Viajes General\n"),
            "csv", "informe - - 2026 11", "informe 2026-11-01 2026-11-07 2026 11", "informe 2026-09-01 2026-09-30 2026 9",
        )
        // las uuids de las filas importadas salen del contenido: iguales en los dos lados
        val impPc = (0 until pc.cambios().length()).map { pc.cambios().getJSONObject(it).getString("u") }.filter { it.startsWith("imp-") }.sorted()
        val cambiosKt = kt.c.cambiosDesde(0)
        val impKt = (0 until cambiosKt.length()).map { cambiosKt.getJSONObject(it).getString("u") }.filter { it.startsWith("imp-") }.sorted()
        assertEquals(impPc, impKt)
        assertTrue(impKt.size >= 5)
        // y las de las categorías (salen del nombre); las de los fijos salen del uuid al azar de cada fijo
        val categoriasPc = (0 until pc.cambios().length()).map { pc.cambios().getJSONObject(it).getString("u") }.filter { it.startsWith("cat-") }.toSet()
        assertTrue(categoriasPc.size >= 10)
        assertEquals(categoriasPc.size, kt.c.filasPorUuid(categoriasPc.toList()).length())
    }

    /** «¿Cuánto puedo gastar hoy?»: los mismos números y los mismos textos, día por día, sin presupuestos y con ellos. */
    @Test fun gastoDiarioDaLoMismo() {
        val pc = Pc(conServidor = false)
        val kt = Interprete(cuentasEnMemoria())
        val super_ = pc.ok("idcat gasto Supermercado")
        val servicios = pc.ok("idcat gasto Servicios")
        val sueldo = pc.ok("idcat ingreso Sueldo")
        val textos = mutableSetOf<String>()
        fun comparar() {
            var d = LocalDate.of(2026, 10, 30)
            while (d <= LocalDate.of(2026, 12, 2)) {
                val r = canon(kt.ejecutar("gasto $d"))
                assertEquals("gasto $d", canon(pc.pedir("gasto $d")), r)
                textos += r
                d = d.plusDays(1)
            }
        }
        comparar()                                                 // sin nada
        guion(pc, kt, "gasto no-es-una-fecha",
            """mov {"f":"2026-11-02","cat":$sueldo,"mo":80000050,"d":"Sueldo"}""",
            """mov {"f":"2026-11-03","cat":$super_,"mo":1234567,"d":"Coto"}""",
            """mov {"f":"2026-11-15","cat":$servicios,"mo":7000000,"d":"Arreglo"}""",
            """mov {"f":"2026-11-28","cat":$super_,"mo":2500000,"d":"Anotado para después"}""",
            "cuenta 0 Banco", """transf {"f":"2026-11-15","de":1,"a":2,"mo":3000000,"d":"Al banco"}""",
            """fijo {"cat":$servicios,"mo":1500000,"dia":10,"de":"2026-11-01","d":"Luz"}""",
            """fijo {"cat":$servicios,"mo":900000,"dia":31,"de":"2026-10-15","d":"Gas"}""",
            """fijo {"cat":$servicios,"mo":100000,"dia":20,"de":"2026-01-01","ha":"2026-11-19","d":"Terminó"}""",
            """fijo {"cat":$servicios,"mo":100000,"dia":20,"de":"2026-01-01","ac":false,"d":"Apagado"}""")
        comparar()                                                 // con lo que entró
        guion(pc, kt, "presupuesto $super_ 6000000")
        comparar()
        guion(pc, kt, "presupuesto $servicios 9000000", "generar 2026-11-12")
        comparar()                                                 // la luz ya se cargó; el gas, no
        guion(pc, kt, """mov {"f":"2026-11-14","cat":$super_,"mo":30000000,"d":"De más"}""", "verCuenta 2")
        comparar()                                                 // pasado del presupuesto, y mirando otra cuenta
        for (esperado in listOf("Quedan $ ", "Desde mañana, $ ", "Es el último día del mes", "Te pasaste del presupuesto por $ ",
                                "Gastos fijos que faltan: $ ", "Entró este mes: $ ", "Hoy ya gastaste: $ "))
            assertTrue("ningún día dijo «$esperado»", textos.any { esperado in it })
    }

    /** «Tu mes en cinco tarjetas»: los mismos números y los mismos textos, mes por mes y mirando cada cuenta. */
    @Test fun resumenDelMesDaLoMismo() {
        val pc = Pc(conServidor = false)
        val kt = Interprete(cuentasEnMemoria())
        val super_ = pc.ok("idcat gasto Supermercado")
        val transporte = pc.ok("idcat gasto Transporte")
        val salud = pc.ok("idcat gasto Salud")
        val sueldo = pc.ok("idcat ingreso Sueldo")
        val textos = mutableSetOf<String>()
        fun comparar() {
            var d = LocalDate.of(2025, 11, 1)
            while (d <= LocalDate.of(2026, 7, 1)) {
                for (hoy in listOf("2026-06-15", "2026-05-31", "2026-06-01")) {
                    val r = canon(kt.ejecutar("mes $d $hoy"))
                    assertEquals("mes $d $hoy", canon(pc.pedir("mes $d $hoy")), r)
                    textos += r
                }
                d = d.plusMonths(1)
            }
        }
        comparar()                                                 // sin nada
        guion(pc, kt, "mes no-es-una-fecha 2026-06-15", "mes 2026-05-01 tampoco", "cuenta 0 Banco",
            """mov {"f":"2025-12-10","cat":$super_,"mo":5000000,"d":"Coto"}""",          // diciembre: sin mes anterior ni ingresos
            """mov {"f":"2025-12-31","cat":$transporte,"mo":4000000}""",
            """mov {"f":"2026-01-02","cat":$sueldo,"mo":60000000,"d":"Sueldo"}""",
            """mov {"f":"2026-01-08","cat":$super_,"mo":8000050,"d":"Compra grande"}""",
            """mov {"f":"2026-01-08","cat":$salud,"mo":9000000,"d":"Consulta | dos %1 %2"}""",                        // enero: Salud es nueva; Transporte desaparece
            """mov {"f":"2026-01-20","cat":$super_,"mo":3000000}""",
            """transf {"f":"2026-01-21","de":1,"a":2,"mo":90000000,"d":"Al banco"}""",    // no es un gasto
            """mov {"f":"2026-02-02","cat":$sueldo,"mo":1000000}""",
            """mov {"f":"2026-02-03","cat":$super_,"mo":11000050}""",                      // febrero: igual, y Salud igual
            """mov {"f":"2026-02-28","cat":$salud,"mo":9000000,"cu":2}""",
            """mov {"f":"2026-03-01","cat":$sueldo,"mo":300000}""",
            """mov {"f":"2026-03-05","cat":$super_,"mo":200000}""",                        // marzo: justo lo que entró, y empate de días
            """mov {"f":"2026-03-04","cat":$transporte,"mo":100000}""",
            """mov {"f":"2026-04-04","cat":$sueldo,"mo":99999999}""",                      // abril: solo ingresos
            """mov {"f":"2026-05-04","cat":$sueldo,"mo":100000000}""",
            """mov {"f":"2026-05-31","cat":$salud,"mo":99900000}""")
        comparar()
        guion(pc, kt, "verCuenta 2")
        comparar()                                                 // solo el banco
        for (esperado in listOf("Tu enero en cinco tarjetas", "En diciembre no habías gastado en esto", "En enero no gastaste en esto",
                                "Sin comparación", "|Nada|", "Gastaste más de lo que entró", "Gastaste justo lo que entró", "En diciembre no hay ingresos anotados",
                                "Menos del 1 % de lo que entró", "en 2 gastos", "en 1 gasto|", "Salud: Consulta | dos %1 %2"))
            assertTrue("ningún mes dijo «$esperado»", textos.any { esperado in it })
    }

    @Test fun aplicarLasMismasFilasDaLoMismo() {
        val pc = Pc(conServidor = false)
        val kt = Interprete(cuentasEnMemoria())
        guion(pc, kt, "categoria gasto Farmacia", """mov {"f":"2026-11-01","cat":1,"mo":100,"d":"Local"}""", "cuenta 0 Banco")
        val catSuper = Cuentas.uuidCategoria(Tipo.Gasto, "Supermercado")
        val catFarmacia = Cuentas.uuidCategoria(Tipo.Gasto, "Farmacia")
        val filas = JSONArray()
            // categorías: nueva, renombre que choca con una de acá, color fuera de rango, sin nombre, borrada, vieja (pierde)
            .put(JSONObject("""{"t":"cat","u":"cat-nueva","mod":5000,"aut":"otro","del":0,"n":" Mascotas ","tp":"gasto","col":12,"pres":-3}"""))
            .put(JSONObject("""{"t":"cat","u":"cat-choca","mod":5000,"aut":"otro","del":0,"n":"farmacia","tp":"gasto","col":2,"pres":0}"""))
            .put(JSONObject("""{"t":"cat","u":"cat-vacia","mod":5000,"aut":"otro","del":0,"n":"  ","tp":"gasto"}"""))
            .put(JSONObject("""{"t":"cat","u":"$catSuper","mod":0,"aut":"","del":0,"n":"Súper viejo","tp":"gasto","col":1,"pres":0}"""))
            .put(JSONObject("""{"t":"cat","u":"$catFarmacia","mod":1,"aut":"","del":0,"n":"Farmacia","tp":"gasto","col":0,"pres":0}"""))
            .put(JSONObject("""{"t":"cat","u":"cat-borrada","mod":5000,"aut":"otro","del":1,"n":"Vieja","tp":"ingreso","col":1,"pres":0}"""))
            .put(JSONObject("""{"t":"cat","u":"","mod":5000,"aut":"otro","del":0,"n":"Sin uuid","tp":"gasto"}"""))
            // cuentas: «Banco» creada en los dos lados, una borrada que se usa
            .put(JSONObject("""{"t":"cta","u":"cta-banco","mod":6000,"aut":"otro","del":0,"n":"banco","si":1500}"""))
            .put(JSONObject("""{"t":"cta","u":"cta-borrada","mod":6000,"aut":"otro","del":1,"n":"Caja","si":0}"""))
            .put(JSONObject("""{"t":"cta","u":"cta-sin-nombre","mod":6000,"aut":"otro","del":0,"n":"","si":0}"""))
            // movimientos: nuevo, sin cuenta, cuenta borrada (revive), en categoría borrada (revive), malos
            .put(JSONObject("""{"t":"mov","u":"m1","mod":7000,"aut":"otro","del":0,"f":"2026-11-02","cat":"cat-nueva","mo":2500,"d":"Alimento","cu":"cta-banco"}"""))
            .put(JSONObject("""{"t":"mov","u":"m2","mod":7000,"aut":"otro","del":0,"f":"2026-11-03","cat":"$catSuper","mo":999,"d":"Sin cuenta","cu":""}"""))
            .put(JSONObject("""{"t":"mov","u":"m3","mod":7000,"aut":"otro","del":0,"f":"2026-11-04","cat":"cat-choca","mo":10,"d":"En caja","cu":"cta-borrada"}"""))
            .put(JSONObject("""{"t":"mov","u":"m4","mod":7000,"aut":"otro","del":0,"f":"2026-11-05","cat":"cat-borrada","mo":10,"d":"Revive","cu":"cuenta-que-no-esta"}"""))
            .put(JSONObject("""{"t":"mov","u":"m5","mod":7000,"aut":"otro","del":0,"f":"2026-13-01","cat":"$catSuper","mo":10}"""))
            .put(JSONObject("""{"t":"mov","u":"m6","mod":7000,"aut":"otro","del":0,"f":"2026-11-01","cat":"no-esta","mo":10}"""))
            .put(JSONObject("""{"t":"mov","u":"m7","mod":7000,"aut":"otro","del":0,"f":"2026-11-01","cat":"$catSuper","mo":0}"""))
            .put(JSONObject("""{"t":"mov","u":"m8","mod":7000,"aut":"otro","del":1,"f":"2026-11-01","cat":"$catSuper","mo":40,"d":"Borrado"}"""))
            // fijos: bueno, malos
            .put(JSONObject("""{"t":"rec","u":"r1","mod":8000,"aut":"otro","del":0,"cat":"$catSuper","cu":"cta-banco","mo":100,"d":"Fijo","dia":5,"de":"2026-11-05","ha":"","ac":1}"""))
            .put(JSONObject("""{"t":"rec","u":"r2","mod":8000,"aut":"otro","del":0,"cat":"$catSuper","cu":"","mo":100,"d":"","dia":0,"de":"2026-11-05","ha":"","ac":1}"""))
            .put(JSONObject("""{"t":"rec","u":"r3","mod":8000,"aut":"otro","del":0,"cat":"$catSuper","cu":"","mo":100,"d":"","dia":3,"de":"","ha":"","ac":0}"""))
            // config: ninguna clave se sincroniza
            .put(JSONObject("""{"t":"cfg","u":"cfg:saldo_inicial","mod":9000,"aut":"otro","k":"saldo_inicial","v":"5"}"""))
            .put(JSONObject("""{"t":"xxx","u":"raro","mod":9000,"aut":"otro"}"""))
        guion(pc, kt, "aplicar $filas", "informe - - 2026 11")
        // la misma tanda otra vez: nada nuevo
        guion(pc, kt, "aplicar $filas")
        // una más nueva para lo que ya está (gana la remota) y otra del mismo milisegundo (decide el autor)
        val segunda = JSONArray()
            .put(JSONObject("""{"t":"mov","u":"m1","mod":7000,"aut":"zzz","del":0,"f":"2026-11-02","cat":"cat-nueva","mo":2600,"d":"Mismo ms, autor mayor","cu":"cta-banco"}"""))
            .put(JSONObject("""{"t":"mov","u":"m2","mod":7000,"aut":"aaa","del":0,"f":"2026-11-03","cat":"$catSuper","mo":1,"d":"Mismo ms, autor menor","cu":""}"""))
            .put(JSONObject("""{"t":"mov","u":"m3","mod":99000,"aut":"otro","del":1,"f":"2026-11-04","cat":"cat-choca","mo":10,"d":"En caja","cu":"cta-borrada"}"""))
            .put(JSONObject("""{"t":"rec","u":"r1","mod":100,"aut":"otro","del":0,"cat":"$catSuper","cu":"","mo":5,"d":"Vieja","dia":5,"de":"2026-11-05","ha":"","ac":1}"""))
        guion(pc, kt, "aplicar $segunda", "informe - - 2026 11")
    }

    // ---------------------------------------------------------------- abrir las mismas bases

    private fun ejecutarSql(ruta: String, vararg sql: String) {
        DriverManager.getConnection("jdbc:sqlite:$ruta").use { con -> con.createStatement().use { st -> sql.forEach { st.execute(it) } } }
    }

    /** Abre la misma base (dos copias) en la PC y en Kotlin y compara todo. */
    private fun abrirEnLosDos(original: File, verificar: (Pc, Interprete) -> Unit = { _, _ -> }) {
        val copiaPc = File(dir.root, "pc-" + original.name).also { original.copyTo(it) }
        val copiaKt = File(dir.root, "kt-" + original.name).also { original.copyTo(it) }
        val pc = Pc(copiaPc.path, conServidor = false)
        val c = Cuentas(copiaKt.path) { BdJdbc(it) }
        assertTrue(c.errorApertura, c.abierta)
        val kt = Interprete(c)
        for (o in listOf("resumen", "informe - - 2026 10", "secuencia", "csv")) assertEquals(o, canon(pc.pedir(o)), canon(kt.ejecutar(o)))
        assertEquals(pc.cambios().length(), c.cambiosDesde(0).length())
        verificar(pc, kt)
        pc.salir()
        c.cerrar()
    }

    @Test fun migrarBaseVersion1IgualQueLaPc() {
        val v1 = File(dir.root, "v1.db")
        ejecutarSql(v1.path,
            "CREATE TABLE config (clave TEXT PRIMARY KEY, valor TEXT NOT NULL)",
            "CREATE TABLE categorias (id INTEGER PRIMARY KEY AUTOINCREMENT, nombre TEXT NOT NULL, " +
                "tipo TEXT NOT NULL CHECK (tipo IN ('ingreso', 'gasto')), color INTEGER NOT NULL DEFAULT 0, UNIQUE (nombre COLLATE NOCASE, tipo))",
            "CREATE TABLE movimientos (id INTEGER PRIMARY KEY AUTOINCREMENT, fecha TEXT NOT NULL, " +
                "categoria_id INTEGER NOT NULL REFERENCES categorias(id) ON DELETE RESTRICT, monto INTEGER NOT NULL CHECK (monto > 0), " +
                "descripcion TEXT NOT NULL DEFAULT '')",
            "CREATE INDEX idx_movimientos_fecha ON movimientos(fecha)",
            "INSERT INTO categorias (nombre, tipo, color) VALUES ('Supermercado', 'gasto', 0), ('Propinas', 'ingreso', 1), " +
                "('Teléfono', 'gasto', 2), ('Telefono', 'gasto', 3)",
            "INSERT INTO movimientos (fecha, categoria_id, monto, descripcion) VALUES " +
                "('2026-10-01', 1, 1543050, 'Coto'), ('2026-10-02', 2, 9700000, ''), ('2026-10-03', 3, 500, 'Claro')",
            "INSERT INTO config (clave, valor) VALUES ('saldo_inicial', '1000000')")
        abrirEnLosDos(v1) { pc, kt ->
            assertEquals(3, kt.c.movimientos().size)
            assertEquals(1000000L, kt.c.saldoInicial())
            assertTrue(kt.c.secuencia() >= 8)
            guion(pc, kt, "categoria gasto Kiosco", "idcat gasto Telefono", "eliminarCat 4 0")
        }
    }

    @Test fun migrarBaseVersion2IgualQueLaPc() {
        val v2 = File(dir.root, "v2.db")
        val sinc = " modificado INTEGER NOT NULL DEFAULT 0, autor TEXT NOT NULL DEFAULT '', cambio INTEGER NOT NULL DEFAULT 0"
        ejecutarSql(v2.path,
            "CREATE TABLE config (clave TEXT PRIMARY KEY, valor TEXT NOT NULL,$sinc)",
            "CREATE TABLE categorias (id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL UNIQUE, nombre TEXT NOT NULL, " +
                "tipo TEXT NOT NULL CHECK (tipo IN ('ingreso', 'gasto')), color INTEGER NOT NULL DEFAULT 0,$sinc, borrado INTEGER NOT NULL DEFAULT 0)",
            "CREATE TABLE movimientos (id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL UNIQUE, fecha TEXT NOT NULL, " +
                "categoria_id INTEGER NOT NULL REFERENCES categorias(id), monto INTEGER NOT NULL CHECK (monto > 0), " +
                "descripcion TEXT NOT NULL DEFAULT '',$sinc, borrado INTEGER NOT NULL DEFAULT 0)",
            "CREATE TABLE pares (dispositivo TEXT PRIMARY KEY, nombre TEXT NOT NULL DEFAULT '', secreto TEXT NOT NULL, " +
                "host TEXT NOT NULL DEFAULT '', puerto INTEGER NOT NULL DEFAULT 0, enviado INTEGER NOT NULL DEFAULT 0, " +
                "recibido INTEGER NOT NULL DEFAULT 0, ultima_sinc TEXT NOT NULL DEFAULT '')",
            "INSERT INTO config (clave, valor, modificado, autor, cambio) VALUES ('dispositivo', 'disp-v2', 0, '', 0), " +
                "('secuencia', '4', 0, '', 0), ('saldo_inicial', '250000', 1700000000000, 'disp-v2', 3)",
            "INSERT INTO categorias (uuid, nombre, tipo, color, modificado, autor, cambio) VALUES " +
                "('cat-a', 'Supermercado', 'gasto', 0, 1, '', 1), ('cat-b', 'Sueldo', 'ingreso', 0, 1, '', 2)",
            "INSERT INTO movimientos (uuid, fecha, categoria_id, monto, descripcion, modificado, autor, cambio) VALUES " +
                "('m-1', '2026-10-05', 1, 120000, 'Coto', 1700000000001, 'disp-v2', 4), ('m-2', '2026-10-01', 2, 900000, '', 1700000000002, 'disp-v2', 4)",
            "PRAGMA user_version = 2")
        abrirEnLosDos(v2) { pc, kt ->
            assertEquals("disp-v2", kt.c.dispositivo)
            assertEquals(250000L, kt.c.saldoInicial())
            assertEquals("Principal", kt.c.cuentasDinero().single().nombre)
            guion(pc, kt, "cuenta 5 Banco", """mov {"f":"2026-10-06","cat":1,"mo":1,"d":"x","cu":2}""")
        }
    }

    @Test fun laBaseDeLaPcSeAbreEnKotlinYAlReves() {
        val ruta = File(dir.root, "cuentas.db").path
        val pc = Pc(ruta, conServidor = false)
        pc.ok("categoria gasto Farmacia")
        pc.ok("cuenta 1000 Banco")
        pc.ok("""mov {"f":"2026-10-01","cat":11,"mo":1500,"d":"Remedios #salud","cu":2}""")
        pc.ok("""transf {"f":"2026-10-02","de":1,"a":2,"mo":700,"d":"Depósito"}""")
        pc.ok("""fijo {"cat":4,"mo":1599900,"dia":10,"de":"2026-08-15","d":"Fibra"}""")
        pc.ok("generar 2026-10-31")
        pc.ok("presupuesto 1 300000")
        val resumenPc = pc.resumen()
        val dispPc = pc.pedir("dispositivo")
        pc.salir()

        val c = Cuentas(ruta) { BdJdbc(it) }
        assertTrue(c.errorApertura, c.abierta)
        val kt = Interprete(c)
        assertEquals(resumenPc, kt.resumen())
        assertEquals(dispPc, kt.ejecutar("dispositivo"))           // el mismo dispositivo: no se «desempareja»
        assertTrue(kt.ejecutar("""mov {"f":"2026-10-03","cat":1,"mo":2500,"d":"Desde Kotlin"}""").startsWith("OK"))
        assertTrue(kt.ejecutar("eliminar 1").startsWith("OK"))
        val resumenKt = kt.resumen()
        c.cerrar()

        val otra = Pc(ruta, conServidor = false)
        assertEquals(resumenKt, otra.resumen())
        assertEquals(dispPc, otra.pedir("dispositivo"))
    }

    // ---------------------------------------------------------------- sincronización

    /** El celular: la base en Kotlin y su cliente, contra una PC con servidor. */
    private inner class Escenario {
        val pc = Pc()
        val cel = cuentasEnMemoria()
        val kt = Interprete(cel)
        val cliente = ClienteSinc(cel, PERFIL_IG.copy(puerto = pc.puerto))
        var dispPc = ""

        fun emparejar(): ClienteSinc.Resultado {
            pc.mandar("codigo")
            val codigo = pc.esperar("CODIGO")
            val r = cliente.emparejar("127.0.0.1", pc.puerto, codigo)
            assertTrue(r.mensaje, r.ok)
            pc.esperar("SINCRONIZADO")
            dispPc = cel.pares().single().dispositivo
            return r
        }

        fun sincronizar(): ClienteSinc.Resultado {
            val r = cliente.sincronizar(dispPc)
            if (r.ok) pc.esperar("SINCRONIZADO")
            return r
        }

        fun sincronizarBien() { val r = sincronizar(); assertTrue(r.mensaje, r.ok) }
        fun iguales() = assertEquals(pc.resumen(), kt.resumen())
        fun idCat(nombre: String, tipo: Tipo = Tipo.Gasto) = cel.buscarCategoria(nombre, tipo)!!.id
        fun idCatPc(nombre: String, tipo: String = "gasto") = pc.ok("idcat $tipo $nombre")
        fun agregar(f: String, cat: String, tipo: Tipo, monto: Long, d: String = "") =
            cel.crearMovimiento(Movimiento(fecha = LocalDate.parse(f), categoriaId = idCat(cat, tipo), monto = monto, descripcion = d)).id
        fun agregarPc(f: String, cat: String, tipo: String, monto: Long, d: String = "") =
            pc.ok("""mov {"f":"$f","cat":${idCatPc(cat, tipo)},"mo":$monto,"d":${JSONObject.quote(d)}}""")

        /** Cada fila quedó idéntica en los dos lados (mismo uuid, fecha, autor y datos). */
        fun filasIdenticas() {
            val filasPc = pc.cambios()
            val uuids = List(filasPc.length()) { filasPc.getJSONObject(it).getString("u") }
            val filasCel = cel.filasPorUuid(uuids)
            assertEquals(filasPc.length(), filasCel.length())
            for (i in 0 until filasPc.length()) assertJsonIgual(filasPc.getJSONObject(i), filasCel.getJSONObject(i))
            assertEquals(filasPc.length(), cel.cambiosDesde(0).length())
        }
    }

    @Test fun primeraSincronizacionYCambios() {
        val e = Escenario()
        e.agregarPc("2026-10-01", "Sueldo", "ingreso", 80000000, "Octubre")
        e.agregarPc("2026-10-03", "Supermercado", "gasto", 1543050, "Coto")
        e.pc.ok("saldoInicial 5000000")
        e.agregar("2026-10-05", "Transporte", Tipo.Gasto, 450000, "SUBE")
        e.emparejar()
        e.iguales()
        assertEquals(3, e.cel.movimientos().size)
        assertEquals(5000000L, e.cel.saldoInicial())
        assertEquals(10, e.cel.categorias().size)                  // las de fábrica no se duplican
        assertEquals("Celular", e.cel.nombreDispositivo)
        assertEquals("PC de prueba", e.cel.pares().single().nombre)

        var r = e.sincronizar()
        assertTrue(r.mensaje, r.ok)
        assertEquals(0, r.recibidas)
        assertEquals(0, r.enviadas)

        for (m in e.cel.movimientos()) {
            if (m.descripcion == "Coto") assertTrue(e.cel.actualizarMovimiento(m.copy(monto = 1600000)).ok)
            if (m.descripcion == "SUBE") assertTrue(e.cel.eliminarMovimiento(m.id).ok)
        }
        e.agregarPc("2026-10-09", "Internet", "gasto", 2890000, "Fibra")
        e.pc.ok("categoria gasto Mascotas")
        r = e.sincronizar()
        assertTrue(r.mensaje, r.ok)
        e.iguales()
        assertEquals(3, e.cel.movimientos().size)
        assertEquals(1600000L + 2890000L, e.cel.totales(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)).gastos)
        e.filasIdenticas()
    }

    @Test fun categoriasEnElMismoOrden() {
        val e = Escenario()
        e.emparejar()
        e.pc.ok("categoria gasto Mascotas")
        e.pc.ok("categoria gasto Farmacia")
        assertTrue(e.cel.crearCategoria("Zapatería", Tipo.Gasto).ok)
        assertTrue(e.cel.crearCategoria("Gimnasio", Tipo.Gasto).ok)
        e.sincronizarBien()
        assertEquals(listOf("Farmacia", "Gastos Varios", "Gimnasio", "Internet", "Mascotas", "Salud", "Servicios",
            "Supermercado", "Teléfono", "Transporte", "Vestimenta", "Zapatería"), e.cel.categorias(Tipo.Gasto).map { it.nombre })
        e.iguales()
    }

    @Test fun conflictoGanaElMasNuevo() {
        val e = Escenario()
        val id = e.agregarPc("2026-10-01", "Supermercado", "gasto", 100000, "Original")
        e.emparejar()
        val idCel = e.cel.movimientos().first().id
        e.pc.ok("""mov {"id":$id,"f":"2026-10-01","cat":${e.idCatPc("Supermercado")},"mo":100000,"d":"Cambiado en la PC"}""")
        Thread.sleep(5)
        assertTrue(e.cel.actualizarMovimiento(e.cel.movimiento(idCel)!!.copy(descripcion = "Cambiado en el celular")).ok)
        e.sincronizarBien()
        assertEquals("Cambiado en el celular", e.cel.movimiento(idCel)!!.descripcion)
        e.iguales()

        e.cel.fijarSaldoInicial(111)
        Thread.sleep(5)
        e.pc.ok("saldoInicial 222")
        e.sincronizarBien()
        assertEquals(222L, e.cel.saldoInicial())
        e.iguales()
        e.filasIdenticas()
    }

    @Test fun mismaCategoriaCreadaEnLosDos() {
        val e = Escenario()
        e.emparejar()
        e.pc.ok("categoria gasto Farmacia")
        assertTrue(e.cel.crearCategoria("farmacia", Tipo.Gasto).ok)
        e.agregarPc("2026-10-01", "Farmacia", "gasto", 1000, "PC")
        e.agregar("2026-10-02", "Farmacia", Tipo.Gasto, 2000, "Cel")
        e.sincronizarBien()
        assertEquals(1, e.cel.categorias(Tipo.Gasto).count { normalizar(it.nombre).startsWith("farmacia") })
        assertEquals(2, e.cel.buscarCategoria("Farmacia", Tipo.Gasto)!!.movimientos)
        e.iguales()
    }

    @Test fun nombreRepetidoPorRenombrar() {
        val e = Escenario()
        e.emparejar()
        e.pc.ok("renombrarCat ${e.idCatPc("Salud")} Mascotas")
        assertTrue(e.cel.crearCategoria("Mascotas", Tipo.Gasto).ok)
        e.sincronizarBien()
        assertTrue(e.cel.buscarCategoria("Mascotas", Tipo.Gasto) != null)
        assertTrue(e.cel.buscarCategoria("Mascotas (2)", Tipo.Gasto) != null)
        e.sincronizarBien()
        e.iguales()
        e.filasIdenticas()
    }

    @Test fun categoriaBorradaMientrasSeUsaba() {
        val e = Escenario()
        e.emparejar()
        e.pc.ok("eliminarCat ${e.idCatPc("Vestimenta")} 0")
        e.agregar("2026-10-01", "Vestimenta", Tipo.Gasto, 5000000, "Zapatillas")
        e.sincronizarBien()
        assertTrue(e.pc.ok("idcat gasto Vestimenta") > 0)
        e.sincronizarBien()
        e.iguales()
        assertTrue(e.cel.eliminarCategoria(e.idCat("Vestimenta"), e.idCat("Gastos Varios")).ok)
        e.sincronizarBien()
        assertEquals(0L, e.pc.ok("idcat gasto Vestimenta"))
        e.iguales()
    }

    @Test fun mismoCsvImportadoEnLosDos() {
        val e = Escenario()
        e.emparejar()
        val texto = "Fecha;Tipo;Categoría;Monto;Descripción\n" + "01/09/2026;Gasto;Kiosco;500;Café\n".repeat(3)
        assertTrue(e.pc.pedir("importar " + csv(texto)).startsWith("OK 3 0"))
        assertEquals(3, e.cel.importar(leerCsv(texto).filas).nuevos)
        e.sincronizarBien()
        assertEquals(3, e.cel.movimientos().size)                  // no 6
        e.iguales()
    }

    @Test fun celularQuitadoEnLaPc() {
        val e = Escenario()
        e.emparejar()
        e.pc.ok("olvidar")
        val r = e.sincronizar()
        assertFalse(r.ok)
        assertTrue(r.mensaje, r.mensaje.contains("emparejado"))
    }

    @Test fun cuentasPresupuestosYFijos() {
        val e = Escenario()
        e.emparejar()
        e.pc.ok("cuenta 1000 Banco")
        assertTrue(e.cel.crearCuentaDinero("Banco", 2000).ok)
        e.pc.ok("presupuesto ${e.idCatPc("Supermercado")} 80000")
        val desde = LocalDate.now().minusMonths(2)
        e.pc.ok("""fijo {"cat":${e.idCatPc("Internet")},"mo":15000,"dia":10,"de":"$desde"}""")
        assertTrue(e.pc.ok("generar ${LocalDate.now()}") >= 2)
        e.sincronizarBien()
        e.sincronizarBien()                                        // el nombre ajustado vuelve a la PC
        val cuentas = e.cel.cuentasDinero().map { it.nombre + "=" + it.saldoInicial }
        assertEquals(3, cuentas.size)
        assertTrue(cuentas.toString(), "Banco (2)=1000" in cuentas || "Banco (2)=2000" in cuentas)
        assertEquals(80000L, e.cel.buscarCategoria("Supermercado", Tipo.Gasto)!!.presupuesto)
        assertEquals(1, e.cel.presupuestos(LocalDate.now().year, LocalDate.now().monthValue).size)
        assertEquals(1, e.cel.recurrentes().size)
        e.iguales()
        assertEquals(canon(e.pc.pedir("gasto ${LocalDate.now()}")), canon(Interprete(e.cel).ejecutar("gasto ${LocalDate.now()}")))

        val antes = e.cel.movimientos().size
        assertEquals(0, e.cel.generarRecurrentes())                // el celular «también» los genera: no se duplican
        assertEquals(antes, e.cel.movimientos().size)

        val banco = e.cel.cuentasDinero().first { !it.principal }
        assertTrue(e.cel.crearMovimiento(Movimiento(fecha = LocalDate.now(), categoriaId = e.idCat("Sueldo", Tipo.Ingreso), monto = 777,
            cuentaId = banco.id)).ok)
        e.sincronizarBien()
        assertTrue(e.pc.resumen().any { it.contains("|777|") && it.contains("|Banco") })
        e.iguales()
        e.filasIdenticas()
    }

    @Test fun transferenciasViajan() {
        val e = Escenario()
        e.emparejar()
        e.pc.ok("cuenta 0 Banco")
        e.sincronizarBien()
        val bancoPc = e.pc.ok("idcuenta Banco")
        e.pc.ok("""transf {"f":"2026-11-10","de":1,"a":$bancoPc,"mo":30000,"d":"Depósito"}""")
        val bancoCel = e.cel.cuentasDinero().first { it.nombre == "Banco" }.id
        assertTrue(e.cel.guardarTransferencia(Transferencia(fecha = LocalDate.of(2026, 11, 10), desde = bancoCel,
            hasta = e.cel.cuentaPrincipal(), monto = 1000, descripcion = "Retiro")).ok)
        e.sincronizarBien()
        e.sincronizarBien()
        assertEquals(4, e.cel.movimientos().size)
        assertEquals(0L, e.cel.totales(null, null).ingresos)
        assertTrue(e.cel.buscarCategoria("Transferencia entre cuentas (2)", Tipo.Gasto) == null)
        for (k in e.cel.cuentasDinero()) assertEquals(if (k.principal) -29000L else 29000L, k.saldo)
        e.iguales()

        val idCel = e.cel.movimientos().first { it.descripcion == "Depósito" }.id
        assertTrue(e.cel.guardarTransferencia(e.cel.transferencia(idCel)!!.copy(monto = 40000)).ok)
        e.sincronizarBien()
        assertEquals(2, e.pc.resumen().count { it.contains("|40000|") })
        assertTrue(e.cel.eliminarMovimiento(idCel).ok)
        e.sincronizarBien()
        assertEquals(2, e.pc.resumen().count { it.startsWith("mov|") })
        e.iguales()
        e.filasIdenticas()
    }

    private fun assertJsonIgual(a: Any?, b: Any?) {
        when {
            a is JSONObject && b is JSONObject -> {
                assertEquals("$a / $b", a.keys().asSequence().toSet(), b.keys().asSequence().toSet())
                for (k in a.keys()) assertJsonIgual(a.get(k), b.get(k))
            }
            a is JSONArray && b is JSONArray -> {
                assertEquals(a.length(), b.length())
                for (i in 0 until a.length()) assertJsonIgual(a.get(i), b.get(i))
            }
            a is Number && b is Number -> assertEquals(a.toDouble(), b.toDouble(), 0.0)
            else -> assertEquals(a, b)
        }
    }
}
