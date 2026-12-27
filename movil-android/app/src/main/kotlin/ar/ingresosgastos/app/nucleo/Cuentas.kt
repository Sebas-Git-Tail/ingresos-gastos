// La base de datos de ingresos y gastos: el mismo archivo cuentas.db, el mismo esquema y las mismas reglas que
// nucleo/db.cpp, db_operaciones.cpp, db_sinc.cpp y db_importacion.cpp de la PC (las pruebas cruzadas lo
// comparan con el C++).
//
// Para sincronizar, cada categoría, cuenta, movimiento y movimiento fijo tiene:
//   uuid        el mismo en todos los dispositivos
//   modificado  cuándo se cambió por última vez (milisegundos) y autor = qué dispositivo
//   cambio      número de cambio local (1, 2, 3...): «mandame lo que cambió después del 120»
//   borrado     no se borra de verdad: se marca, así el otro dispositivo se entera
// Si el mismo dato se cambió en los dos lados, gana el cambio más nuevo.
package ar.ingresosgastos.app.nucleo

import com.sebastian.comun.sinc.BaseSinc
import com.sebastian.comun.sinc.Par
import com.sebastian.comun.sinc.ResultadoAplicar
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

class Cuentas(val ruta: String, abrirBd: (String) -> Bd) : BaseSinc {
    companion object {
        const val COLORES = 8                 // colores de la paleta de los gráficos
        const val VERSION_ESQUEMA = 3         // 3: cuentas, presupuestos y movimientos fijos (2.1.0)

        private const val COLUMNAS_SINC =
            " modificado INTEGER NOT NULL DEFAULT 0, autor TEXT NOT NULL DEFAULT '', cambio INTEGER NOT NULL DEFAULT 0"

        private val ESQUEMA = listOf(
            "CREATE TABLE IF NOT EXISTS config ( clave TEXT PRIMARY KEY, valor TEXT NOT NULL,$COLUMNAS_SINC)",
            "CREATE TABLE IF NOT EXISTS categorias ( id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL UNIQUE," +
                " nombre TEXT NOT NULL, tipo TEXT NOT NULL CHECK (tipo IN ('ingreso', 'gasto')), color INTEGER NOT NULL DEFAULT 0," +
                " presupuesto INTEGER NOT NULL DEFAULT 0,$COLUMNAS_SINC, borrado INTEGER NOT NULL DEFAULT 0)",
            "CREATE UNIQUE INDEX IF NOT EXISTS idx_categorias_nombre ON categorias(nombre COLLATE NOCASE, tipo) WHERE borrado = 0",
            "CREATE INDEX IF NOT EXISTS idx_categorias_cambio ON categorias(cambio)",
            "CREATE TABLE IF NOT EXISTS movimientos ( id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL UNIQUE," +
                " fecha TEXT NOT NULL, categoria_id INTEGER NOT NULL REFERENCES categorias(id), monto INTEGER NOT NULL CHECK (monto > 0)," +
                " descripcion TEXT NOT NULL DEFAULT '', cuenta_id INTEGER NOT NULL DEFAULT 0,$COLUMNAS_SINC," +
                " borrado INTEGER NOT NULL DEFAULT 0)",
            "CREATE INDEX IF NOT EXISTS idx_movimientos_fecha ON movimientos(fecha)",
            "CREATE INDEX IF NOT EXISTS idx_movimientos_categoria ON movimientos(categoria_id)",
            "CREATE INDEX IF NOT EXISTS idx_movimientos_cambio ON movimientos(cambio)",
            "CREATE TABLE IF NOT EXISTS cuentas_dinero ( id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL UNIQUE," +
                " nombre TEXT NOT NULL, saldo_inicial INTEGER NOT NULL DEFAULT 0,$COLUMNAS_SINC, borrado INTEGER NOT NULL DEFAULT 0)",
            "CREATE UNIQUE INDEX IF NOT EXISTS idx_cuentas_nombre ON cuentas_dinero(nombre COLLATE NOCASE) WHERE borrado = 0",
            "CREATE INDEX IF NOT EXISTS idx_cuentas_cambio ON cuentas_dinero(cambio)",
            "CREATE INDEX IF NOT EXISTS idx_movimientos_cuenta ON movimientos(cuenta_id)",
            "CREATE TABLE IF NOT EXISTS recurrentes ( id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL UNIQUE," +
                " categoria_id INTEGER NOT NULL, cuenta_id INTEGER NOT NULL DEFAULT 0, monto INTEGER NOT NULL CHECK (monto > 0)," +
                " descripcion TEXT NOT NULL DEFAULT '', dia INTEGER NOT NULL CHECK (dia BETWEEN 1 AND 31), desde TEXT NOT NULL," +
                " hasta TEXT NOT NULL DEFAULT '', activo INTEGER NOT NULL DEFAULT 1,$COLUMNAS_SINC, borrado INTEGER NOT NULL DEFAULT 0)",
            "CREATE INDEX IF NOT EXISTS idx_recurrentes_cambio ON recurrentes(cambio)",
            "CREATE TABLE IF NOT EXISTS pares ( dispositivo TEXT PRIMARY KEY, nombre TEXT NOT NULL DEFAULT '', secreto TEXT NOT NULL," +
                " host TEXT NOT NULL DEFAULT '', puerto INTEGER NOT NULL DEFAULT 0, enviado INTEGER NOT NULL DEFAULT 0," +
                " recibido INTEGER NOT NULL DEFAULT 0, ultima_sinc TEXT NOT NULL DEFAULT '')",
        )

        // Claves de config que se sincronizan: desde la 2.1.0 ninguna (el saldo inicial pasó a cada cuenta)
        private val CONFIG_SINCRONIZADA = emptySet<String>()

        // La cuenta que trae el programa: mismo uuid en todos los dispositivos
        const val UUID_PRINCIPAL = "cuenta-principal"
        // Transferencias: sus dos categorías internas, con el mismo uuid en todos los dispositivos.
        // Cada transferencia son dos movimientos con uuid «tr-<grupo>-s» (salida) y «tr-<grupo>-e» (entrada).
        const val UUID_TRANSF_SALIDA = "transferencia-salida"
        const val UUID_TRANSF_ENTRADA = "transferencia-entrada"
        const val NOMBRE_TRANSFERENCIA = "Transferencia entre cuentas"
        private const val SIN_TRANSFERENCIAS = " AND c.uuid NOT IN ('transferencia-salida', 'transferencia-entrada') "

        private val GASTOS_INICIALES = listOf("Supermercado", "Transporte", "Vestimenta", "Internet", "Teléfono",
            "Servicios", "Salud", "Gastos Varios")
        private val INGRESOS_INICIALES = listOf("Sueldo", "Ingresos Varios")

        fun esUuidTransferencia(uuidCategoria: String) = uuidCategoria == UUID_TRANSF_SALIDA || uuidCategoria == UUID_TRANSF_ENTRADA

        /** La otra mitad de una transferencia: «tr-x-s» <-> «tr-x-e» (vacío si no es una armada acá). */
        fun uuidPareja(uuid: String): String {
            if (!uuid.startsWith("tr-") || uuid.length < 6) return ""
            if (uuid.endsWith("-s")) return uuid.dropLast(1) + "e"
            if (uuid.endsWith("-e")) return uuid.dropLast(1) + "s"
            return ""
        }

        /** Mismo nombre y tipo = mismo uuid en todos los dispositivos. */
        fun uuidCategoria(tipo: Tipo, nombre: String) = "cat-" + hash32("ig|" + tipo.bd + "|" + normalizar(nombre.simplificado()))

        fun carpetaRespaldos(rutaBase: String): String = File(File(rutaBase).absoluteFile.parentFile, "respaldos").path

        private fun ahora() = System.currentTimeMillis()
        private fun uuidNuevo() = UUID.randomUUID().toString()

        /** Para reconocer un movimiento repetido al importar. */
        internal fun claveMovimiento(fecha: LocalDate, tipo: Tipo, categoria: String, monto: Long, descripcion: String) =
            listOf(fecha.toString(), tipo.bd, normalizar(categoria.simplificado()), monto.toString(),
                normalizar(descripcion.simplificado())).joinToString("\u001F")

        /**
         * Para ordenar nombres en castellano: sin mayúsculas ni tildes y con la ñ entre la n y la o
         * (queda como «n{»: la llave va después de la z).
         */
        fun claveOrden(nombre: String): String {
            var t = java.text.Normalizer.normalize(nombre.simplificado(), java.text.Normalizer.Form.NFC).lowercase(java.util.Locale.ROOT)
            t = t.replace("ñ", "n{")
            return normalizar(t)
        }

        private val CLAVE_PROPINAS = claveOrden("Propinas Ariel")

        /** Ingresos primero y, dentro de cada tipo, «Propinas Ariel» (pedido del usuario) y después por orden alfabético. */
        fun ordenarCategorias(lista: List<Categoria>): List<Categoria> {
            val claves = lista.associate { it.id to claveOrden(it.nombre) }
            return lista.sortedWith { a, b ->
                if (a.tipo != b.tipo) return@sortedWith if (a.tipo == Tipo.Ingreso) -1 else 1
                val fa = a.tipo == Tipo.Ingreso && claves[a.id] == CLAVE_PROPINAS
                val fb = b.tipo == Tipo.Ingreso && claves[b.id] == CLAVE_PROPINAS
                if (fa != fb) return@sortedWith if (fa) -1 else 1
                val ka = claves[a.id]!!
                val kb = claves[b.id]!!
                if (ka != kb) return@sortedWith ka.compareTo(kb)
                if (a.nombre != b.nombre) return@sortedWith a.nombre.compareTo(b.nombre)
                a.id.compareTo(b.id)
            }
        }

        private fun errorAmigable(e: Exception): String {
            val msg = e.message ?: e.toString()
            if (msg.contains("UNIQUE", ignoreCase = true)) return "Ya existe una categoría con ese nombre."
            if (msg.contains("FOREIGN KEY", ignoreCase = true)) return "La categoría todavía tiene movimientos."
            return msg
        }

        /** ¿Gana la versión remota? La más nueva; si son del mismo milisegundo, decide el autor. */
        internal fun ganaRemota(modRemoto: Long, autorRemoto: String, modLocal: Long, autorLocal: String) =
            if (modRemoto != modLocal) modRemoto > modLocal else autorRemoto > autorLocal

        // En una transferencia también trae la otra mitad (p) y su cuenta (pc)
        private const val SELECT_MOVIMIENTO =
            "SELECT m.id, m.fecha, m.categoria_id, c.nombre, c.tipo, c.color, m.monto, m.descripcion, m.cuenta_id, COALESCE(cu.nombre, ''), " +
                "c.uuid, COALESCE(p.cuenta_id, 0), COALESCE(pc.nombre, '') " +
                "FROM movimientos m JOIN categorias c ON c.id = m.categoria_id LEFT JOIN cuentas_dinero cu ON cu.id = m.cuenta_id " +
                "LEFT JOIN movimientos p ON c.uuid IN ('transferencia-salida', 'transferencia-entrada') AND m.uuid LIKE 'tr-%' AND p.borrado = 0 " +
                "     AND p.uuid = substr(m.uuid, 1, length(m.uuid) - 1) || CASE substr(m.uuid, -1) WHEN 's' THEN 'e' ELSE 's' END " +
                "LEFT JOIN cuentas_dinero pc ON pc.id = p.cuenta_id " +
                "WHERE m.borrado = 0 "

        private fun leerMovimiento(q: Fila) = Movimiento(
            id = q.entero(0), fecha = fechaIso(q.texto(1)), categoriaId = q.entero(2), categoria = q.texto(3),
            tipo = Tipo.deBd(q.texto(4)), color = q.entero(5).toInt(), monto = q.entero(6), descripcion = q.texto(7),
            cuentaId = q.entero(8), cuenta = q.texto(9), transferencia = esUuidTransferencia(q.texto(10)),
            cuentaContrariaId = q.entero(11), cuentaContraria = q.texto(12),
        )

        private const val SELECT_RECURRENTE =
            "SELECT r.id, r.categoria_id, c.nombre, c.tipo, r.cuenta_id, COALESCE(cu.nombre, ''), r.monto, r.descripcion, r.dia, " +
                "r.desde, r.hasta, r.activo, r.uuid FROM recurrentes r JOIN categorias c ON c.id = r.categoria_id " +
                "LEFT JOIN cuentas_dinero cu ON cu.id = r.cuenta_id WHERE r.borrado = 0 "

        private fun leerRecurrente(q: Fila) = Recurrente(
            id = q.entero(0), categoriaId = q.entero(1), categoria = q.texto(2), tipo = Tipo.deBd(q.texto(3)),
            cuentaId = q.entero(4), cuenta = q.texto(5), monto = q.entero(6), descripcion = q.texto(7), dia = q.entero(8).toInt(),
            desde = fechaIso(q.texto(9)), hasta = fechaIso(q.texto(10)), activo = q.entero(11) != 0L,
        )

        /** La fecha de un movimiento fijo en un mes: su día, o el último del mes si es más corto. */
        private fun fechaEnMes(anio: Int, mes: Int, dia: Int): LocalDate {
            val primero = LocalDate.of(anio, mes, 1)
            return primero.withDayOfMonth(minOf(dia, primero.lengthOfMonth()))
        }

        // ---- filas de la sincronización (formato de db_sinc.cpp):
        //   {"t":"cat","u":uuid,"mod":ms,"aut":disp,"del":0,"n":nombre,"tp":"gasto","col":3,"pres":5000000}
        //   {"t":"cta","u":uuid,"mod":ms,"aut":disp,"del":0,"n":"Banco","si":1000000}
        //   {"t":"mov","u":uuid,"mod":ms,"aut":disp,"del":0,"f":"2026-11-01","cat":uuidCategoria,"mo":154350,"d":"...","cu":uuidCuenta}
        //   {"t":"rec","u":uuid,"mod":ms,"aut":disp,"del":0,"cat":..,"cu":..,"mo":..,"d":..,"dia":5,"de":"2026-11-05","ha":"","ac":1}
        private const val SELECT_FILA_CAT = "SELECT uuid, modificado, autor, borrado, nombre, tipo, color, presupuesto FROM categorias "
        private const val SELECT_FILA_MOV =
            "SELECT m.uuid, m.modificado, m.autor, m.borrado, m.fecha, c.uuid, m.monto, m.descripcion, COALESCE(cu.uuid, '') " +
                "FROM movimientos m JOIN categorias c ON c.id = m.categoria_id LEFT JOIN cuentas_dinero cu ON cu.id = m.cuenta_id "
        private const val SELECT_FILA_CTA = "SELECT uuid, modificado, autor, borrado, nombre, saldo_inicial FROM cuentas_dinero "
        private const val SELECT_FILA_REC =
            "SELECT r.uuid, r.modificado, r.autor, r.borrado, c.uuid, COALESCE(cu.uuid, ''), r.monto, r.descripcion, r.dia, r.desde, " +
                "r.hasta, r.activo FROM recurrentes r JOIN categorias c ON c.id = r.categoria_id LEFT JOIN cuentas_dinero cu ON cu.id = r.cuenta_id "

        private fun filaCategoria(q: Fila) = JSONObject().put("t", "cat").put("u", q.texto(0)).put("mod", q.entero(1))
            .put("aut", q.texto(2)).put("del", q.entero(3).toInt()).put("n", q.texto(4)).put("tp", q.texto(5))
            .put("col", q.entero(6).toInt()).put("pres", q.entero(7))

        private fun filaCuenta(q: Fila) = JSONObject().put("t", "cta").put("u", q.texto(0)).put("mod", q.entero(1))
            .put("aut", q.texto(2)).put("del", q.entero(3).toInt()).put("n", q.texto(4)).put("si", q.entero(5))

        private fun filaMovimiento(q: Fila) = JSONObject().put("t", "mov").put("u", q.texto(0)).put("mod", q.entero(1))
            .put("aut", q.texto(2)).put("del", q.entero(3).toInt()).put("f", q.texto(4)).put("cat", q.texto(5))
            .put("mo", q.entero(6)).put("d", q.texto(7)).put("cu", q.texto(8))

        private fun filaRecurrente(q: Fila) = JSONObject().put("t", "rec").put("u", q.texto(0)).put("mod", q.entero(1))
            .put("aut", q.texto(2)).put("del", q.entero(3).toInt()).put("cat", q.texto(4)).put("cu", q.texto(5))
            .put("mo", q.entero(6)).put("d", q.texto(7)).put("dia", q.entero(8).toInt()).put("de", q.texto(9))
            .put("ha", q.texto(10)).put("ac", q.entero(11).toInt())

        // Lectura del JSON como QJsonValue: lo que no es del tipo esperado vale "" o 0
        private fun JSONObject.txt(k: String) = opt(k) as? String ?: ""
        private fun JSONObject.ent(k: String): Long = (opt(k) as? Number)?.toLong() ?: 0L
        /** QJsonValue::toInt: 0 si el número no es entero. */
        private fun JSONObject.entero(k: String): Int {
            val n = opt(k) as? Number ?: return 0
            val d = n.toDouble()
            return if (d == Math.floor(d) && d >= Int.MIN_VALUE && d <= Int.MAX_VALUE) d.toInt() else 0
        }
    }

    private var bd: Bd? = null
    var abierta = false
        private set
    var errorApertura = ""
        private set
    override var dispositivo = ""
        private set

    /** Qué cuenta se está mirando (0 = todas): filtra movimientos, totales, gráficos y saldo. */
    var cuentaVista: Long = 0

    init {
        try {
            if (ruta != ":memory:") File(ruta).absoluteFile.parentFile?.mkdirs()
            val b = abrirBd(ruta)
            bd = b
            val version = b.valorEntero("PRAGMA user_version") ?: 0
            val hayTablas = (b.valorEntero("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'categorias'") ?: 0) > 0
            if (version > VERSION_ESQUEMA) throw ErrorBD("La base es de una versión más nueva del programa. Actualizá Ingresos y Gastos.")
            if (hayTablas && version < 2) migrarDesdeV1()
            else if (hayTablas && version == 2L) migrarDesdeV2()
            else crearEsquema()
            b.ejecutar("PRAGMA foreign_keys = ON")

            dispositivo = config("dispositivo")
            if (dispositivo.isEmpty()) {
                dispositivo = uuidNuevo()
                fijarConfigLocal("dispositivo", dispositivo)
            }
            if ((b.valorEntero("SELECT COUNT(*) FROM categorias") ?: 0) == 0L) crearCategoriasIniciales()
            asegurarCuentaPrincipal()
            abierta = true
        } catch (e: Exception) {
            errorApertura = e.message ?: e.toString()
        }
    }

    private val db: Bd get() = bd ?: throw ErrorBD(errorApertura.ifEmpty { "La base no está abierta." })

    fun cerrar() { runCatching { bd?.cerrar() }; bd = null; abierta = false }

    // ====================================================================== esquema y migraciones

    private fun crearEsquema() {
        for (sql in ESQUEMA) db.ejecutar(sql)
        db.ejecutar("PRAGMA user_version = $VERSION_ESQUEMA")
    }

    // La 1.0.x no tenía uuid, fechas de cambio ni borrado lógico: se rehacen las tablas con todo adentro
    private fun migrarDesdeV1() {
        db.ejecutar("PRAGMA foreign_keys = OFF")
        db.transaccion {
            db.ejecutar("ALTER TABLE categorias RENAME TO categorias_v1")
            db.ejecutar("ALTER TABLE movimientos RENAME TO movimientos_v1")
            db.ejecutar("ALTER TABLE config RENAME TO config_v1")
            db.ejecutar("DROP INDEX IF EXISTS idx_movimientos_fecha")
            db.ejecutar("DROP INDEX IF EXISTS idx_movimientos_categoria")
            for (sql in ESQUEMA) db.ejecutar(sql)

            dispositivo = uuidNuevo()
            val mod = ahora()
            var cambio = 0L
            db.ejecutar("INSERT INTO config (clave, valor, modificado, autor, cambio) SELECT clave, valor, ?, ?, 0 FROM config_v1", mod, dispositivo)
            db.ejecutar("UPDATE config SET cambio = ? WHERE clave = 'saldo_inicial'", ++cambio)

            val usados = HashSet<String>()
            val cats = mutableListOf<Array<Any?>>()
            db.consultar("SELECT id, nombre, tipo, color FROM categorias_v1 ORDER BY id") {
                cats += arrayOf(it.entero(0), it.texto(1), it.texto(2), it.entero(3))
            }
            for (c in cats) {
                var uuid = uuidCategoria(Tipo.deBd(c[2] as String), c[1] as String)
                if (uuid in usados) uuid = uuidNuevo()            // "Teléfono" y "Telefono": la segunda, al azar
                usados += uuid
                db.ejecutar("INSERT INTO categorias (id, uuid, nombre, tipo, color, modificado, autor, cambio) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    c[0], uuid, c[1], c[2], c[3], mod, dispositivo, ++cambio)
            }
            val movs = mutableListOf<Array<Any?>>()
            db.consultar("SELECT id, fecha, categoria_id, monto, descripcion FROM movimientos_v1 ORDER BY id") {
                movs += arrayOf(it.entero(0), it.texto(1), it.entero(2), it.entero(3), it.texto(4))
            }
            for (m in movs)
                db.ejecutar("INSERT INTO movimientos (id, uuid, fecha, categoria_id, monto, descripcion, modificado, autor, cambio) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", m[0], uuidNuevo(), m[1], m[2], m[3], m[4], mod, dispositivo, ++cambio)

            db.ejecutar("DROP TABLE movimientos_v1")
            db.ejecutar("DROP TABLE categorias_v1")
            db.ejecutar("DROP TABLE config_v1")
            db.ejecutar("INSERT OR REPLACE INTO config (clave, valor) VALUES ('dispositivo', ?)", dispositivo)
            db.ejecutar("INSERT OR REPLACE INTO config (clave, valor) VALUES ('secuencia', ?)", cambio.toString())
            db.ejecutar("PRAGMA user_version = $VERSION_ESQUEMA")
        }
    }

    // 2.0.x -> 2.1.0: presupuesto en las categorías, cuenta en los movimientos y las tablas nuevas
    private fun migrarDesdeV2() {
        db.transaccion {
            db.ejecutar("ALTER TABLE categorias ADD COLUMN presupuesto INTEGER NOT NULL DEFAULT 0")
            db.ejecutar("ALTER TABLE movimientos ADD COLUMN cuenta_id INTEGER NOT NULL DEFAULT 0")
            for (sql in ESQUEMA) db.ejecutar(sql)
            db.ejecutar("PRAGMA user_version = $VERSION_ESQUEMA")
        }
    }

    // La cuenta principal: si no está, se crea con el saldo inicial de antes y los movimientos sin cuenta pasan a ella
    private fun asegurarCuentaPrincipal() {
        db.transaccion {
            if (db.valorEntero("SELECT id FROM cuentas_dinero WHERE uuid = ?", UUID_PRINCIPAL) == null) {
                var mod = 1L
                var autor = ""
                var saldo = "0"
                var hay = false
                db.consultar("SELECT valor, modificado, autor FROM config WHERE clave = 'saldo_inicial'") {
                    if (!hay) { hay = true; saldo = it.texto(0); mod = maxOf(1L, it.entero(1)); autor = it.texto(2) }
                }
                db.ejecutar("INSERT INTO cuentas_dinero (uuid, nombre, saldo_inicial, modificado, autor, cambio) VALUES (?, ?, ?, ?, ?, ?)",
                    UUID_PRINCIPAL, nombreLibreCuenta("Principal", 0), saldo.toLongOrNull() ?: 0L, mod, autor, siguienteCambio())
            }
            val principal = cuentaPrincipal()
            db.ejecutar("UPDATE movimientos SET cuenta_id = ? WHERE cuenta_id = 0", principal)
            db.ejecutar("UPDATE recurrentes SET cuenta_id = ? WHERE cuenta_id = 0", principal)
        }
    }

    private fun crearCategoriasIniciales() {
        // Mismo uuid, misma fecha (1) y sin autor en todos los dispositivos: no se duplican al sincronizar
        db.transaccion {
            for (tipo in listOf(Tipo.Gasto, Tipo.Ingreso)) {
                var color = 0
                for (nombre in if (tipo == Tipo.Gasto) GASTOS_INICIALES else INGRESOS_INICIALES)
                    db.ejecutar("INSERT INTO categorias (uuid, nombre, tipo, color, modificado, autor, cambio) VALUES (?, ?, ?, ?, 1, '', ?)",
                        uuidCategoria(tipo, nombre), nombre, tipo.bd, color++ % COLORES, siguienteCambio())
            }
        }
    }

    private fun config(clave: String, porDefecto: String = ""): String =
        db.valorTexto("SELECT valor FROM config WHERE clave = ?", clave) ?: porDefecto

    private fun fijarConfigLocal(clave: String, valor: String) =
        db.ejecutar("INSERT INTO config (clave, valor) VALUES (?, ?) ON CONFLICT(clave) DO UPDATE SET valor = excluded.valor", clave, valor)

    private fun siguienteCambio(): Long {
        val n = (config("secuencia", "0").toLongOrNull() ?: 0L) + 1
        fijarConfigLocal("secuencia", n.toString())
        return n
    }

    override fun secuencia(): Long = try { config("secuencia", "0").toLongOrNull() ?: 0L } catch (_: Exception) { 0L }

    private fun marcar(tabla: String, id: Long) {
        // Nunca más viejo que la versión que reemplaza (por si el reloj del otro dispositivo estaba adelantado)
        db.ejecutar("UPDATE $tabla SET modificado = MAX(?, modificado + 1), autor = ?, cambio = ? WHERE id = ?",
            ahora(), dispositivo, siguienteCambio(), id)
    }

    override val nombreDispositivo: String
        get() = try { config("nombre_dispositivo", "Celular") } catch (_: Exception) { "" }

    fun fijarNombreDispositivo(nombre: String) {
        try { fijarConfigLocal("nombre_dispositivo", nombre.simplificado()) } catch (_: Exception) {}
    }

    /** Corre [bloque]; un error de la base se devuelve como Resultado (un Rechazo deshace lo hecho). */
    private inline fun intentar(id: Long, bloque: () -> Resultado): Resultado = try {
        bloque()
    } catch (e: Rechazo) {
        Resultado(false, e.message ?: "", id)
    } catch (e: Exception) {
        Resultado(false, errorAmigable(e), id)
    }

    private fun existeCuenta(id: Long) = db.valorEntero("SELECT id FROM cuentas_dinero WHERE id = ? AND borrado = 0", id) != null

    // ====================================================================== categorías

    private fun listarCategorias(tipo: Tipo?, conTransferencias: Boolean): List<Categoria> {
        val lista = mutableListOf<Categoria>()
        try {
            var sql = "SELECT c.id, c.nombre, c.tipo, c.color, " +
                "(SELECT COUNT(*) FROM movimientos m WHERE m.categoria_id = c.id AND m.borrado = 0), c.presupuesto " +
                "FROM categorias c WHERE c.borrado = 0 "
            if (!conTransferencias) sql += SIN_TRANSFERENCIAS
            val params = mutableListOf<Any?>()
            if (tipo != null) { sql += "AND c.tipo = ? "; params += tipo.bd }
            db.consultar(sql, *params.toTypedArray()) {
                lista += Categoria(it.entero(0), it.texto(1), Tipo.deBd(it.texto(2)), it.entero(3).toInt(), it.entero(4).toInt(), it.entero(5))
            }
        } catch (_: Exception) {
        }
        return ordenarCategorias(lista)
    }

    /** Ingresos primero, cada tipo por orden alfabético; sin las dos categorías internas de las transferencias. */
    fun categorias(tipo: Tipo? = null): List<Categoria> = listarCategorias(tipo, false)

    private fun todasLasCategorias(tipo: Tipo? = null): List<Categoria> = listarCategorias(tipo, true)

    /** Con la que arranca un movimiento nuevo (ingresos: «Propinas Ariel» si existe; si no, la más antigua); 0 si no hay. */
    fun categoriaInicial(tipo: Tipo): Long {
        if (tipo == Tipo.Ingreso) buscarCategoria("Propinas Ariel", Tipo.Ingreso)?.let { return it.id }
        return try {
            db.valorEntero("SELECT MIN(id) FROM categorias c WHERE borrado = 0 AND tipo = ?$SIN_TRANSFERENCIAS", tipo.bd) ?: 0L
        } catch (_: Exception) { 0L }
    }

    fun categoria(id: Long): Categoria? = categorias().firstOrNull { it.id == id }

    fun buscarCategoria(nombre: String, tipo: Tipo): Categoria? {
        val buscado = normalizar(nombre.simplificado())
        return todasLasCategorias(tipo).firstOrNull { normalizar(it.nombre) == buscado }
    }

    private fun colorLibre(tipo: Tipo): Int {
        val usos = IntArray(COLORES)
        for (c in categorias(tipo)) if (c.color in 0 until COLORES) usos[c.color]++
        var mejor = 0
        for (i in 1 until COLORES) if (usos[i] < usos[mejor]) mejor = i
        return mejor
    }

    // Crea (o revive, si estaba borrada) una categoría. Dentro de una transacción o sola.
    private fun insertarCategoria(nombre: String, tipo: Tipo, uuidPedido: String = ""): Long {
        var uuid = uuidPedido.ifEmpty { uuidCategoria(tipo, nombre) }
        var id = 0L
        var borrado = false
        var hay = false
        db.consultar("SELECT id, borrado FROM categorias WHERE uuid = ?", uuid) {
            if (!hay) { hay = true; id = it.entero(0); borrado = it.entero(1) == 1L }
        }
        if (hay) {
            if (borrado) {                                      // estaba borrada: vuelve
                db.ejecutar("UPDATE categorias SET nombre = ?, color = ?, borrado = 0 WHERE id = ?", nombre, colorLibre(tipo), id)
                marcar("categorias", id)
                return id
            }
            uuid = uuidNuevo()                                  // ese uuid lo usa otra que se renombró
        }
        id = db.insertar("INSERT INTO categorias (uuid, nombre, tipo, color) VALUES (?, ?, ?, ?)", uuid, nombre, tipo.bd, colorLibre(tipo))
        marcar("categorias", id)
        return id
    }

    fun crearCategoria(nombre: String, tipo: Tipo): Resultado {
        val n = nombre.simplificado()
        if (n.isEmpty()) return Resultado(false, "La categoría necesita un nombre.")
        if (buscarCategoria(n, tipo) != null) return Resultado(false, "Ya existe una categoría con ese nombre.")
        return intentar(0) { Resultado(true, id = db.transaccion { insertarCategoria(n, tipo) }) }
    }

    fun renombrarCategoria(id: Long, nombre: String): Resultado {
        val n = nombre.simplificado()
        if (n.isEmpty()) return Resultado(false, "La categoría necesita un nombre.", id)
        val actual = categoria(id) ?: return Resultado(false, "La categoría ya no existe.", id)
        val otra = buscarCategoria(n, actual.tipo)
        if (otra != null && otra.id != id) return Resultado(false, "Ya existe una categoría con ese nombre.", id)
        if (n == actual.nombre) return Resultado(true, id = id)
        return intentar(id) {
            db.transaccion {
                db.ejecutar("UPDATE categorias SET nombre = ? WHERE id = ?", n, id)
                marcar("categorias", id)
            }
            Resultado(true, id = id)
        }
    }

    fun cambiarColor(id: Long, color: Int): Resultado {
        if (color !in 0 until COLORES) return Resultado(false, "Color no válido.", id)
        if (categoria(id) == null) return Resultado(false, "La categoría ya no existe.", id)
        return intentar(id) {
            db.transaccion {
                db.ejecutar("UPDATE categorias SET color = ? WHERE id = ?", color, id)
                marcar("categorias", id)
            }
            Resultado(true, id = id)
        }
    }

    /** Si tiene movimientos, hay que decir a cuál pasarlos. */
    fun eliminarCategoria(id: Long, moverA: Long = 0): Resultado {
        val cat = categoria(id) ?: return Resultado(false, "La categoría ya no existe.", id)
        if (cat.movimientos > 0) {
            val destino = if (moverA != 0L) categoria(moverA) else null
            if (destino == null)
                return Resultado(false, "La categoría tiene ${cat.movimientos} movimientos: elegí a qué categoría pasarlos.", id)
            if (destino.id == id || destino.tipo != cat.tipo)
                return Resultado(false, "Los movimientos solo se pueden pasar a otra categoría del mismo tipo.", id)
        }
        return intentar(id) {
            db.transaccion {
                if (cat.movimientos > 0) {
                    val ids = mutableListOf<Long>()
                    db.consultar("SELECT id FROM movimientos WHERE categoria_id = ? AND borrado = 0", id) { ids += it.entero(0) }
                    for (m in ids) {
                        db.ejecutar("UPDATE movimientos SET categoria_id = ? WHERE id = ?", moverA, m)
                        marcar("movimientos", m)
                    }
                }
                db.ejecutar("UPDATE categorias SET borrado = 1 WHERE id = ?", id)
                marcar("categorias", id)
            }
            Resultado(true, id = id)
        }
    }

    // ====================================================================== movimientos

    private fun filtrarCuenta(sql: StringBuilder, params: MutableList<Any?>) {
        if (cuentaVista == 0L) return
        sql.append("AND m.cuenta_id = ? ")
        params += cuentaVista
    }

    /** Más nuevos primero. */
    fun movimientos(desde: LocalDate? = null, hasta: LocalDate? = null): List<Movimiento> {
        val lista = mutableListOf<Movimiento>()
        try {
            val sql = StringBuilder(SELECT_MOVIMIENTO)
            val params = mutableListOf<Any?>()
            if (desde != null) { sql.append("AND m.fecha >= ? "); params += desde.toString() }
            if (hasta != null) { sql.append("AND m.fecha <= ? "); params += hasta.toString() }
            filtrarCuenta(sql, params)
            sql.append("ORDER BY m.fecha DESC, m.id DESC")
            db.consultar(sql.toString(), *params.toTypedArray()) { lista += leerMovimiento(it) }
        } catch (_: Exception) {
        }
        return lista
    }

    fun movimiento(id: Long): Movimiento? = try {
        var m: Movimiento? = null
        db.consultar(SELECT_MOVIMIENTO + "AND m.id = ?", id) { if (m == null) m = leerMovimiento(it) }
        m
    } catch (_: Exception) { null }

    private fun validarMovimiento(m: Movimiento): String = when {
        m.fecha == null -> "La fecha no es válida."
        m.monto <= 0 -> "El monto tiene que ser mayor que cero."
        m.categoriaId <= 0 -> "Elegí una categoría."
        else -> ""
    }

    fun crearMovimiento(m: Movimiento): Resultado {
        validarMovimiento(m).let { if (it.isNotEmpty()) return Resultado(false, it) }
        if (categoria(m.categoriaId) == null) return Resultado(false, "La categoría ya no existe.")
        return intentar(0) {
            db.transaccion {
                val cuenta = if (m.cuentaId > 0) m.cuentaId else cuentaPrincipal()
                if (!existeCuenta(cuenta)) throw Rechazo("La cuenta ya no existe.")
                val id = db.insertar("INSERT INTO movimientos (uuid, fecha, categoria_id, monto, descripcion, cuenta_id) VALUES (?, ?, ?, ?, ?, ?)",
                    uuidNuevo(), m.fecha.toString(), m.categoriaId, m.monto, m.descripcion.recortado(), cuenta)
                marcar("movimientos", id)
                Resultado(true, id = id)
            }
        }
    }

    fun actualizarMovimiento(m: Movimiento): Resultado {
        validarMovimiento(m).let { if (it.isNotEmpty()) return Resultado(false, it, m.id) }
        if (categoria(m.categoriaId) == null) return Resultado(false, "La categoría ya no existe.", m.id)
        if (movimiento(m.id) == null) return Resultado(false, "El movimiento ya no existe.", m.id)
        return intentar(m.id) {
            db.transaccion {
                val cuenta = if (m.cuentaId > 0) m.cuentaId else cuentaPrincipal()
                if (!existeCuenta(cuenta)) throw Rechazo("La cuenta ya no existe.")
                db.ejecutar("UPDATE movimientos SET fecha = ?, categoria_id = ?, monto = ?, descripcion = ?, cuenta_id = ? WHERE id = ?",
                    m.fecha.toString(), m.categoriaId, m.monto, m.descripcion.recortado(), cuenta, m.id)
                marcar("movimientos", m.id)
            }
            Resultado(true, id = m.id)
        }
    }

    /** En una transferencia, también la otra mitad. */
    fun eliminarMovimiento(id: Long): Resultado {
        if (movimiento(id) == null) return Resultado(false, "El movimiento ya no existe.", id)
        return intentar(id) {
            db.transaccion {
                db.ejecutar("UPDATE movimientos SET borrado = 1 WHERE id = ?", id)
                marcar("movimientos", id)
                val pareja = uuidPareja(db.valorTexto("SELECT uuid FROM movimientos WHERE id = ?", id) ?: "")
                if (pareja.isNotEmpty()) {
                    val otra = db.valorEntero("SELECT id FROM movimientos WHERE uuid = ? AND borrado = 0", pareja)
                    if (otra != null) {
                        db.ejecutar("UPDATE movimientos SET borrado = 1 WHERE id = ?", otra)
                        marcar("movimientos", otra)
                    }
                }
            }
            Resultado(true, id = id)
        }
    }

    /** Deshace eliminarMovimiento (también llega a la PC). */
    fun restaurarMovimiento(id: Long): Resultado = intentar(id) {
        db.transaccion {
            if ((db.valorEntero("SELECT COUNT(*) FROM movimientos WHERE id = ? AND borrado = 1", id) ?: 0) == 0L)
                throw Rechazo("El movimiento no se puede recuperar.")
            db.ejecutar("UPDATE movimientos SET borrado = 0 WHERE id = ? AND borrado = 1", id)
            marcar("movimientos", id)
            val pareja = uuidPareja(db.valorTexto("SELECT uuid FROM movimientos WHERE id = ?", id) ?: "")
            if (pareja.isNotEmpty()) {
                val otra = db.valorEntero("SELECT id FROM movimientos WHERE uuid = ? AND borrado = 1", pareja)
                if (otra != null) {
                    db.ejecutar("UPDATE movimientos SET borrado = 0 WHERE id = ?", otra)
                    marcar("movimientos", otra)
                }
            }
        }
        Resultado(true, id = id)
    }

    // ====================================================================== transferencias

    /** (salida, entrada); dentro de una transacción. */
    private fun asegurarCategoriasTransferencia(): Pair<Long, Long> {
        val uuids = listOf(UUID_TRANSF_SALIDA, UUID_TRANSF_ENTRADA)
        val tipos = listOf(Tipo.Gasto, Tipo.Ingreso)
        val ids = LongArray(2)
        for (i in 0..1) {
            var hay = false
            var borrado = false
            db.consultar("SELECT id, borrado FROM categorias WHERE uuid = ?", uuids[i]) {
                if (!hay) { hay = true; ids[i] = it.entero(0); borrado = it.entero(1) == 1L }
            }
            if (hay) {
                if (borrado) {                                  // la borraron (en una versión vieja): vuelve
                    db.ejecutar("UPDATE categorias SET nombre = ?, borrado = 0 WHERE id = ?",
                        nombreLibre(NOMBRE_TRANSFERENCIA, tipos[i], ids[i]), ids[i])
                    marcar("categorias", ids[i])
                }
                continue
            }
            // Misma fecha (1) y sin autor en todos los dispositivos, como las categorías de fábrica
            ids[i] = db.insertar("INSERT INTO categorias (uuid, nombre, tipo, color, modificado, autor, cambio) VALUES (?, ?, ?, ?, 1, '', ?)",
                uuids[i], nombreLibre(NOMBRE_TRANSFERENCIA, tipos[i], 0), tipos[i].bd, COLORES - 1, siguienteCambio())
        }
        return ids[0] to ids[1]
    }

    /** id 0 = nueva; devuelve el id de la salida. */
    fun guardarTransferencia(t: Transferencia): Resultado {
        if (t.fecha == null) return Resultado(false, "La fecha no es válida.", t.id)
        if (t.monto <= 0) return Resultado(false, "El monto tiene que ser mayor que cero.", t.id)
        if (t.desde <= 0 || t.hasta <= 0) return Resultado(false, "Elegí de qué cuenta sale la plata y a cuál entra.", t.id)
        if (t.desde == t.hasta) return Resultado(false, "La cuenta de la que sale y a la que entra tienen que ser distintas.", t.id)
        return intentar(t.id) {
            for (c in listOf(t.desde, t.hasta)) if (!existeCuenta(c)) return@intentar Resultado(false, "La cuenta ya no existe.", t.id)
            db.transaccion {
                val (catSalida, catEntrada) = asegurarCategoriasTransferencia()
                val desc = t.descripcion.recortado()
                var idSalida = 0L
                var idEntrada = 0L
                if (t.id > 0) {
                    var uuidMov: String? = null
                    var uuidCat = ""
                    db.consultar("SELECT m.uuid, c.uuid FROM movimientos m JOIN categorias c ON c.id = m.categoria_id " +
                        "WHERE m.id = ? AND m.borrado = 0", t.id) { if (uuidMov == null) { uuidMov = it.texto(0); uuidCat = it.texto(1) } }
                    if (uuidMov == null || !esUuidTransferencia(uuidCat)) throw Rechazo("La transferencia ya no existe.")
                    val esSalida = uuidCat == UUID_TRANSF_SALIDA
                    val pareja = uuidPareja(uuidMov!!)
                    val otra = if (pareja.isEmpty()) null else db.valorEntero("SELECT id FROM movimientos WHERE uuid = ? AND borrado = 0", pareja)
                    if (otra != null) {
                        idSalida = if (esSalida) t.id else otra
                        idEntrada = if (esSalida) otra else t.id
                    } else {
                        // Una mitad sola: se borra y se arma una transferencia entera
                        db.ejecutar("UPDATE movimientos SET borrado = 1 WHERE id = ?", t.id)
                        marcar("movimientos", t.id)
                    }
                }
                if (idSalida != 0L && idEntrada != 0L) {
                    val sql = "UPDATE movimientos SET fecha = ?, categoria_id = ?, monto = ?, descripcion = ?, cuenta_id = ? WHERE id = ?"
                    db.ejecutar(sql, t.fecha.toString(), catSalida, t.monto, desc, t.desde, idSalida)
                    db.ejecutar(sql, t.fecha.toString(), catEntrada, t.monto, desc, t.hasta, idEntrada)
                } else {
                    val grupo = "tr-" + uuidNuevo()
                    val sql = "INSERT INTO movimientos (uuid, fecha, categoria_id, monto, descripcion, cuenta_id) VALUES (?, ?, ?, ?, ?, ?)"
                    idSalida = db.insertar(sql, "$grupo-s", t.fecha.toString(), catSalida, t.monto, desc, t.desde)
                    idEntrada = db.insertar(sql, "$grupo-e", t.fecha.toString(), catEntrada, t.monto, desc, t.hasta)
                }
                marcar("movimientos", idSalida)
                marcar("movimientos", idEntrada)
                Resultado(true, id = idSalida)
            }
        }
    }

    /** Desde cualquiera de las dos mitades. */
    fun transferencia(idMovimiento: Long): Transferencia? {
        val m = movimiento(idMovimiento) ?: return null
        if (!m.transferencia) return null
        return Transferencia(
            id = m.id, fecha = m.fecha, monto = m.monto, descripcion = m.descripcion,
            desde = if (m.tipo == Tipo.Gasto) m.cuentaId else m.cuentaContrariaId,     // 0 si la otra mitad no está
            hasta = if (m.tipo == Tipo.Gasto) m.cuentaContrariaId else m.cuentaId,
        )
    }

    // ====================================================================== saldo y totales

    /** De la cuenta que se mira (o de todas). */
    fun saldoInicial(): Long = try {
        if (cuentaVista != 0L) db.valorEntero("SELECT saldo_inicial FROM cuentas_dinero WHERE id = ?", cuentaVista) ?: 0L
        else db.valorEntero("SELECT COALESCE(SUM(saldo_inicial), 0) FROM cuentas_dinero WHERE borrado = 0") ?: 0L
    } catch (_: Exception) { 0L }

    /** De la cuenta que se mira (o de la principal). */
    fun fijarSaldoInicial(c: Long) { fijarSaldoInicialCuenta(if (cuentaVista != 0L) cuentaVista else cuentaPrincipal(), c) }

    fun totales(desde: LocalDate?, hasta: LocalDate?): TotalPeriodo {
        val t = TotalPeriodo()
        try {
            val sql = StringBuilder("SELECT c.tipo, SUM(m.monto) FROM movimientos m JOIN categorias c ON c.id = m.categoria_id WHERE m.borrado = 0 " +
                SIN_TRANSFERENCIAS)
            val params = mutableListOf<Any?>()
            if (desde != null) { sql.append("AND m.fecha >= ? "); params += desde.toString() }
            if (hasta != null) { sql.append("AND m.fecha <= ? "); params += hasta.toString() }
            filtrarCuenta(sql, params)
            sql.append("GROUP BY c.tipo")
            db.consultar(sql.toString(), *params.toTypedArray()) {
                if (Tipo.deBd(it.texto(0)) == Tipo.Ingreso) t.ingresos = it.entero(1) else t.gastos = it.entero(1)
            }
        } catch (_: Exception) {
        }
        return t
    }

    /** Saldo inicial + ingresos - gastos hasta esa fecha (con las transferencias, que mueven el saldo de cada cuenta). */
    fun saldo(hasta: LocalDate? = LocalDate.now()): Long = saldoInicial() + sumaHasta(hasta)

    private fun sumaHasta(hasta: LocalDate?): Long = try {
        val sql = StringBuilder("SELECT COALESCE(SUM(CASE WHEN c.tipo = 'ingreso' THEN m.monto ELSE -m.monto END), 0) " +
            "FROM movimientos m JOIN categorias c ON c.id = m.categoria_id WHERE m.borrado = 0 ")
        val params = mutableListOf<Any?>()
        if (hasta != null) { sql.append("AND m.fecha <= ? "); params += hasta.toString() }
        filtrarCuenta(sql, params)
        db.valorEntero(sql.toString(), *params.toTypedArray()) ?: 0L
    } catch (_: Exception) { 0L }

    /** 12 meses. */
    fun totalesPorMes(anio: Int): List<TotalPeriodo> {
        val meses = List(12) { TotalPeriodo() }
        try {
            val sql = StringBuilder("SELECT CAST(substr(m.fecha, 6, 2) AS INTEGER), c.tipo, SUM(m.monto) " +
                "FROM movimientos m JOIN categorias c ON c.id = m.categoria_id " +
                "WHERE m.borrado = 0 AND m.fecha >= ? AND m.fecha <= ? " + SIN_TRANSFERENCIAS)
            val params = mutableListOf<Any?>(LocalDate.of(anio, 1, 1).toString(), LocalDate.of(anio, 12, 31).toString())
            filtrarCuenta(sql, params)
            sql.append("GROUP BY 1, 2")
            db.consultar(sql.toString(), *params.toTypedArray()) {
                val mes = it.entero(0).toInt()
                if (mes in 1..12) {
                    if (Tipo.deBd(it.texto(1)) == Tipo.Ingreso) meses[mes - 1].ingresos = it.entero(2) else meses[mes - 1].gastos = it.entero(2)
                }
            }
        } catch (_: Exception) {
        }
        return meses
    }

    /** Cada año con movimientos. */
    fun totalesPorAnio(): List<Pair<Int, TotalPeriodo>> {
        val anios = mutableListOf<Pair<Int, TotalPeriodo>>()
        try {
            val sql = StringBuilder("SELECT CAST(substr(m.fecha, 1, 4) AS INTEGER), c.tipo, SUM(m.monto) " +
                "FROM movimientos m JOIN categorias c ON c.id = m.categoria_id WHERE m.borrado = 0 " + SIN_TRANSFERENCIAS)
            val params = mutableListOf<Any?>()
            filtrarCuenta(sql, params)
            sql.append("GROUP BY 1, 2 ORDER BY 1")
            db.consultar(sql.toString(), *params.toTypedArray()) {
                val anio = it.entero(0).toInt()
                if (anios.isEmpty() || anios.last().first != anio) anios += anio to TotalPeriodo()
                val t = anios.last().second
                if (Tipo.deBd(it.texto(1)) == Tipo.Ingreso) t.ingresos = it.entero(2) else t.gastos = it.entero(2)
            }
        } catch (_: Exception) {
        }
        return anios
    }

    /** De mayor a menor. */
    fun totalesPorCategoria(desde: LocalDate?, hasta: LocalDate?, tipo: Tipo): List<TotalCategoria> {
        val lista = mutableListOf<TotalCategoria>()
        try {
            val sql = StringBuilder("SELECT c.id, c.nombre, c.color, SUM(m.monto) AS total FROM movimientos m JOIN categorias c ON c.id = m.categoria_id " +
                "WHERE m.borrado = 0 AND c.tipo = ? " + SIN_TRANSFERENCIAS)
            val params = mutableListOf<Any?>(tipo.bd)
            if (desde != null) { sql.append("AND m.fecha >= ? "); params += desde.toString() }
            if (hasta != null) { sql.append("AND m.fecha <= ? "); params += hasta.toString() }
            filtrarCuenta(sql, params)
            sql.append("GROUP BY c.id ORDER BY total DESC, c.nombre COLLATE NOCASE")
            db.consultar(sql.toString(), *params.toTypedArray()) {
                lista += TotalCategoria(it.entero(0), it.texto(1), tipo, it.entero(2).toInt(), it.entero(3))
            }
        } catch (_: Exception) {
        }
        return lista
    }

    /** #etiquetas de las descripciones; de más a menos plata. */
    fun totalesPorEtiqueta(desde: LocalDate?, hasta: LocalDate?): List<TotalEtiqueta> {
        val lista = mutableListOf<TotalEtiqueta>()
        val posicion = HashMap<String, Int>()
        for (m in movimientos(desde, hasta)) {
            if (m.transferencia) continue
            for (e in etiquetasDe(m.descripcion)) {
                val clave = normalizar(e)
                val i = posicion.getOrPut(clave) { lista += TotalEtiqueta(e); lista.size - 1 }
                if (m.tipo == Tipo.Ingreso) lista[i].ingresos += m.monto else lista[i].gastos += m.monto
                lista[i].movimientos++
            }
        }
        return lista.sortedWith { a, b ->
            val ta = a.ingresos + a.gastos
            val tb = b.ingresos + b.gastos
            if (ta != tb) tb.compareTo(ta) else claveOrden(a.nombre).compareTo(claveOrden(b.nombre))
        }
    }

    fun primeraFecha(): LocalDate? = try { fechaIso(db.valorTexto("SELECT MIN(fecha) FROM movimientos WHERE borrado = 0") ?: "") } catch (_: Exception) { null }
    fun ultimaFecha(): LocalDate? = try { fechaIso(db.valorTexto("SELECT MAX(fecha) FROM movimientos WHERE borrado = 0") ?: "") } catch (_: Exception) { null }

    // ====================================================================== cuentas de dinero

    fun cuentaPrincipal(): Long = try { db.valorEntero("SELECT id FROM cuentas_dinero WHERE uuid = ?", UUID_PRINCIPAL) ?: 0L } catch (_: Exception) { 0L }

    /** La principal primero; con saldo (hasta hoy) y cantidad de movimientos. */
    fun cuentasDinero(hoy: LocalDate = LocalDate.now()): List<CuentaDinero> {
        val lista = mutableListOf<CuentaDinero>()
        try {
            db.consultar("SELECT cu.id, cu.nombre, cu.saldo_inicial, cu.uuid, " +
                "COALESCE((SELECT SUM(CASE WHEN c.tipo = 'ingreso' THEN m.monto ELSE -m.monto END) FROM movimientos m " +
                "          JOIN categorias c ON c.id = m.categoria_id WHERE m.cuenta_id = cu.id AND m.borrado = 0 AND m.fecha <= ?), 0), " +
                "(SELECT COUNT(*) FROM movimientos m WHERE m.cuenta_id = cu.id AND m.borrado = 0) " +
                "FROM cuentas_dinero cu WHERE cu.borrado = 0", hoy.toString()) {
                lista += CuentaDinero(id = it.entero(0), nombre = it.texto(1), saldoInicial = it.entero(2),
                    principal = it.texto(3) == UUID_PRINCIPAL, saldo = it.entero(2) + it.entero(4), movimientos = it.entero(5).toInt())
            }
        } catch (_: Exception) {
        }
        return lista.sortedWith { a, b ->
            if (a.principal != b.principal) (if (a.principal) -1 else 1) else claveOrden(a.nombre).compareTo(claveOrden(b.nombre))
        }
    }

    private fun nombreLibreCuenta(nombre: String, excepto: Long): String {
        fun ocupado(n: String): Boolean {
            val id = db.valorEntero("SELECT id FROM cuentas_dinero WHERE nombre = ? COLLATE NOCASE AND borrado = 0", n)
            return id != null && id != excepto
        }
        if (!ocupado(nombre)) return nombre
        var i = 2
        while (true) {
            val n = "$nombre ($i)"
            if (!ocupado(n)) return n
            i++
        }
    }

    fun crearCuentaDinero(nombre: String, saldoInicial: Long = 0): Resultado {
        val n = nombre.simplificado()
        if (n.isEmpty()) return Resultado(false, "Escribí un nombre.")
        return intentar(0) {
            if (db.valorEntero("SELECT id FROM cuentas_dinero WHERE nombre = ? COLLATE NOCASE AND borrado = 0", n) != null)
                return@intentar Resultado(false, "Ya hay una cuenta que se llama así.")
            db.transaccion {
                val id = db.insertar("INSERT INTO cuentas_dinero (uuid, nombre, saldo_inicial) VALUES (?, ?, ?)", uuidNuevo(), n, saldoInicial)
                marcar("cuentas_dinero", id)
                Resultado(true, id = id)
            }
        }
    }

    fun renombrarCuentaDinero(id: Long, nombre: String): Resultado {
        val n = nombre.simplificado()
        if (n.isEmpty()) return Resultado(false, "Escribí un nombre.", id)
        return intentar(id) {
            val otra = db.valorEntero("SELECT id FROM cuentas_dinero WHERE nombre = ? COLLATE NOCASE AND borrado = 0", n)
            if (otra != null && otra != id) return@intentar Resultado(false, "Ya hay una cuenta que se llama así.", id)
            db.transaccion {
                db.ejecutar("UPDATE cuentas_dinero SET nombre = ? WHERE id = ? AND borrado = 0", n, id)
                marcar("cuentas_dinero", id)
            }
            Resultado(true, id = id)
        }
    }

    fun fijarSaldoInicialCuenta(id: Long, c: Long): Resultado = intentar(id) {
        if (!existeCuenta(id)) return@intentar Resultado(false, "La cuenta ya no existe.", id)
        db.transaccion {
            db.ejecutar("UPDATE cuentas_dinero SET saldo_inicial = ? WHERE id = ?", c, id)
            marcar("cuentas_dinero", id)
        }
        Resultado(true, id = id)
    }

    /** La principal no; si tiene movimientos, a cuál pasarlos. */
    fun eliminarCuentaDinero(id: Long, moverA: Long = 0): Resultado = intentar(id) {
        if (id == cuentaPrincipal()) return@intentar Resultado(false, "La cuenta principal no se puede eliminar (sí renombrar).", id)
        if (!existeCuenta(id)) return@intentar Resultado(false, "La cuenta ya no existe.", id)
        val usados = (db.valorEntero("SELECT COUNT(*) FROM movimientos WHERE cuenta_id = ? AND borrado = 0", id) ?: 0) +
            (db.valorEntero("SELECT COUNT(*) FROM recurrentes WHERE cuenta_id = ? AND borrado = 0", id) ?: 0)
        if (usados > 0 && (moverA <= 0 || moverA == id || !existeCuenta(moverA)))
            return@intentar Resultado(false, "La cuenta tiene movimientos: elegí a qué cuenta pasarlos.", id)
        db.transaccion {
            val movidos = mutableListOf<Long>()
            val fijos = mutableListOf<Long>()
            db.consultar("SELECT id FROM movimientos WHERE cuenta_id = ? AND borrado = 0", id) { movidos += it.entero(0) }
            db.consultar("SELECT id FROM recurrentes WHERE cuenta_id = ? AND borrado = 0", id) { fijos += it.entero(0) }
            for (m in movidos) {
                db.ejecutar("UPDATE movimientos SET cuenta_id = ? WHERE id = ?", moverA, m)
                marcar("movimientos", m)
            }
            for (f in fijos) {
                db.ejecutar("UPDATE recurrentes SET cuenta_id = ? WHERE id = ?", moverA, f)
                marcar("recurrentes", f)
            }
            db.ejecutar("UPDATE cuentas_dinero SET borrado = 1 WHERE id = ?", id)
            marcar("cuentas_dinero", id)
        }
        if (cuentaVista == id) cuentaVista = 0
        Resultado(true, id = id)
    }

    // ====================================================================== presupuestos

    /** 0 = sin presupuesto. */
    fun fijarPresupuesto(categoriaId: Long, mensual: Long): Resultado {
        if (mensual < 0) return Resultado(false, "El presupuesto no puede ser negativo.", categoriaId)
        val c = categoria(categoriaId) ?: return Resultado(false, "La categoría ya no existe.", categoriaId)
        if (c.tipo != Tipo.Gasto) return Resultado(false, "El presupuesto es para las categorías de gastos.", categoriaId)
        return intentar(categoriaId) {
            db.transaccion {
                db.ejecutar("UPDATE categorias SET presupuesto = ? WHERE id = ?", mensual, categoriaId)
                marcar("categorias", categoriaId)
            }
            Resultado(true, id = categoriaId)
        }
    }

    /** Las que tienen presupuesto, de la más gastada a la menos (de todas las cuentas). */
    fun presupuestos(anio: Int, mes: Int): List<EstadoPresupuesto> {
        val lista = mutableListOf<EstadoPresupuesto>()
        if (mes !in 1..12) return lista
        val desde = LocalDate.of(anio, mes, 1)
        try {
            db.consultar("SELECT c.id, c.nombre, c.color, c.presupuesto, " +
                "COALESCE((SELECT SUM(m.monto) FROM movimientos m WHERE m.categoria_id = c.id AND m.borrado = 0 " +
                "          AND m.fecha >= ? AND m.fecha <= ?), 0) " +
                "FROM categorias c WHERE c.borrado = 0 AND c.tipo = 'gasto' AND c.presupuesto > 0",
                desde.toString(), desde.plusMonths(1).minusDays(1).toString()) {
                lista += EstadoPresupuesto(it.entero(0), it.texto(1), it.entero(2).toInt(), it.entero(3), it.entero(4))
            }
        } catch (_: Exception) {
        }
        return lista.sortedWith { a, b ->
            if (a.porcentaje != b.porcentaje) b.porcentaje.compareTo(a.porcentaje) else claveOrden(a.nombre).compareTo(claveOrden(b.nombre))
        }
    }

    // ====================================================================== movimientos fijos

    fun recurrentes(): List<Recurrente> {
        val lista = mutableListOf<Recurrente>()
        try {
            db.consultar(SELECT_RECURRENTE + "ORDER BY r.dia, c.nombre COLLATE NOCASE") { lista += leerRecurrente(it) }
        } catch (_: Exception) {
        }
        return lista
    }

    /** id 0 = uno nuevo. */
    fun guardarRecurrente(r: Recurrente): Resultado {
        if (r.monto <= 0) return Resultado(false, "El monto tiene que ser mayor que cero.", r.id)
        if (r.dia !in 1..31) return Resultado(false, "El día tiene que ser del 1 al 31.", r.id)
        val desde = r.desde ?: return Resultado(false, "Elegí desde qué fecha.", r.id)
        if (r.hasta != null && r.hasta < desde) return Resultado(false, "La fecha de fin es anterior a la de inicio.", r.id)
        if (categoria(r.categoriaId) == null) return Resultado(false, "Elegí una categoría.", r.id)
        val cuenta = if (r.cuentaId > 0) r.cuentaId else cuentaPrincipal()
        return intentar(r.id) {
            if (!existeCuenta(cuenta)) return@intentar Resultado(false, "La cuenta ya no existe.", r.id)
            db.transaccion {
                var id = r.id
                val datos = arrayOf<Any?>(r.categoriaId, cuenta, r.monto, r.descripcion.recortado(), r.dia, desde.toString(),
                    r.hasta?.toString() ?: "", if (r.activo) 1 else 0)
                if (id > 0) {
                    if (db.valorEntero("SELECT id FROM recurrentes WHERE id = ? AND borrado = 0", id) == null)
                        throw Rechazo("El movimiento fijo ya no existe.")
                    db.ejecutar("UPDATE recurrentes SET categoria_id = ?, cuenta_id = ?, monto = ?, descripcion = ?, dia = ?, desde = ?, " +
                        "hasta = ?, activo = ? WHERE id = ?", *datos, id)
                } else {
                    id = db.insertar("INSERT INTO recurrentes (categoria_id, cuenta_id, monto, descripcion, dia, desde, hasta, activo, uuid) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", *datos, uuidNuevo())
                }
                marcar("recurrentes", id)
                Resultado(true, id = id)
            }
        }
    }

    /** Los que ya se cargaron quedan. */
    fun eliminarRecurrente(id: Long): Resultado = intentar(id) {
        if (db.valorEntero("SELECT id FROM recurrentes WHERE id = ? AND borrado = 0", id) == null)
            return@intentar Resultado(false, "El movimiento fijo ya no existe.", id)
        db.transaccion {
            db.ejecutar("UPDATE recurrentes SET borrado = 1 WHERE id = ?", id)
            marcar("recurrentes", id)
        }
        Resultado(true, id = id)
    }

    /**
     * Carga lo que corresponda hasta hoy (incluido). Cada movimiento generado tiene un uuid que sale del fijo y
     * del mes: si la PC y el celular lo generan los dos, es el mismo; y si se borra, no vuelve. Devuelve cuántos cargó.
     */
    fun generarRecurrentes(hoy: LocalDate = LocalDate.now()): Int = try {
        db.transaccion {
            var cargados = 0
            val lista = mutableListOf<Pair<Recurrente, String>>()
            db.consultar(SELECT_RECURRENTE + "AND r.activo = 1") { lista += leerRecurrente(it) to it.texto(12) }
            for ((r, uuidFijo) in lista) {
                val desde = r.desde ?: continue
                if (desde > hoy) continue
                var mes = desde.withDayOfMonth(1)
                while (mes <= hoy) {
                    val fecha = fechaEnMes(mes.year, mes.monthValue, r.dia)
                    if (fecha < desde) { mes = mes.plusMonths(1); continue }
                    if (fecha > hoy || (r.hasta != null && fecha > r.hasta)) break
                    val uuid = uuidMovimientoFijo(uuidFijo, mes)
                    if (db.valorEntero("SELECT id FROM movimientos WHERE uuid = ?", uuid) == null) {
                        // Fecha de cambio fija (la del día que corresponde) y sin autor: si los dos lo cargan, son idénticos
                        val mod = fecha.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                        db.ejecutar("INSERT INTO movimientos (uuid, fecha, categoria_id, monto, descripcion, cuenta_id, modificado, autor, cambio) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, '', ?)", uuid, fecha.toString(), r.categoriaId, r.monto, r.descripcion, r.cuentaId,
                            mod, siguienteCambio())
                        cargados++
                    }
                    mes = mes.plusMonths(1)
                }
            }
            cargados
        }
    } catch (_: Exception) { 0 }

    /** El uuid del movimiento que carga un fijo en un mes. */
    private fun uuidMovimientoFijo(uuidRecurrente: String, mes: LocalDate) =
        "fijo-" + hash32(uuidRecurrente + "|" + "%04d-%02d".format(mes.year, mes.monthValue))

    // ====================================================================== cuánto se puede gastar hoy

    /** De todas las cuentas, aunque se esté mirando una. */
    fun gastoDiario(hoy: LocalDate? = LocalDate.now()): GastoDiario {
        if (hoy == null) return GastoDiario()
        val primero = hoy.withDayOfMonth(1)
        val ultimo = primero.plusMonths(1).minusDays(1)
        val dias = ultimo.dayOfMonth - hoy.dayOfMonth + 1
        return try {
            var total = db.valorEntero("SELECT COALESCE(SUM(presupuesto), 0) FROM categorias WHERE borrado = 0 AND tipo = 'gasto' AND presupuesto > 0") ?: 0L
            val porPresupuesto = total > 0
            if (!porPresupuesto)
                total = db.valorEntero("SELECT COALESCE(SUM(m.monto), 0) FROM movimientos m JOIN categorias c ON c.id = m.categoria_id " +
                    "WHERE m.borrado = 0 AND c.tipo = 'ingreso' AND m.fecha >= ? AND m.fecha <= ?" + SIN_TRANSFERENCIAS,
                    primero.toString(), hoy.toString()) ?: 0L
            if (total <= 0) return GastoDiario(porPresupuesto = porPresupuesto, total = total, dias = dias)

            // Con presupuestos, solo lo que se gasta en esas categorías: lo demás no estaba en la cuenta
            val filtro = if (porPresupuesto) " AND c.borrado = 0 AND c.presupuesto > 0" else ""
            var gastado = 0L
            var gastadoHoy = 0L
            db.consultar("SELECT COALESCE(SUM(m.monto), 0), COALESCE(SUM(CASE WHEN m.fecha = ? AND m.uuid NOT LIKE 'fijo-%' THEN m.monto ELSE 0 END), 0) " +
                "FROM movimientos m JOIN categorias c ON c.id = m.categoria_id " +
                "WHERE m.borrado = 0 AND c.tipo = 'gasto' AND m.fecha >= ? AND m.fecha <= ?" + SIN_TRANSFERENCIAS + filtro,
                hoy.toString(), primero.toString(), ultimo.toString()) {
                gastado = it.entero(0)
                gastadoHoy = it.entero(1)
            }

            // Los fijos de este mes que faltan (si ya se cargó, aunque después se haya borrado, no se cuenta otra vez)
            val fijos = mutableListOf<Pair<Recurrente, String>>()
            db.consultar(SELECT_RECURRENTE + "AND r.activo = 1 AND c.tipo = 'gasto'" + filtro) { fijos += leerRecurrente(it) to it.texto(12) }
            var pendientes = 0L
            for ((r, uuidRecurrente) in fijos) {
                val desde = r.desde ?: continue
                val fecha = fechaEnMes(hoy.year, hoy.monthValue, r.dia)
                if (fecha < desde || (r.hasta != null && fecha > r.hasta)) continue
                if (db.valorEntero("SELECT id FROM movimientos WHERE uuid = ?", uuidMovimientoFijo(uuidRecurrente, primero)) != null) continue
                pendientes += r.monto
            }
            GastoDiario(true, porPresupuesto, total, gastado, gastadoHoy, pendientes, dias)
        } catch (_: Exception) {
            GastoDiario()
        }
    }

    // ====================================================================== tu mes en cinco tarjetas

    /** De la cuenta que se mira; mes: cualquier día de ese mes. */
    fun resumenMes(mes: LocalDate?, hoy: LocalDate? = LocalDate.now()): ResumenMes {
        if (mes == null || hoy == null) return ResumenMes()
        val primero = mes.withDayOfMonth(1)
        val ultimo = primero.plusMonths(1).minusDays(1)
        if (ultimo >= hoy) return ResumenMes(mes = primero)             // todavía no terminó
        val total = totales(primero, ultimo)
        if (total.gastos <= 0) return ResumenMes(mes = primero, total = total)

        // Qué subió y qué bajó, en plata. Con empate, la primera (las listas vienen de mayor a menor y por nombre)
        var subio = CambioCategoria()
        var bajo = CambioCategoria()
        val antes = totalesPorCategoria(primero.minusMonths(1), primero.minusDays(1), Tipo.Gasto)
        if (antes.isNotEmpty()) {
            val cambios = LinkedHashMap<Long, CambioCategoria>()
            for (t in totalesPorCategoria(primero, ultimo, Tipo.Gasto)) cambios[t.categoriaId] = CambioCategoria(t.nombre, t.color, 0, t.total)
            for (t in antes) cambios[t.categoriaId] = cambios[t.categoriaId]?.copy(antes = t.total) ?: CambioCategoria(t.nombre, t.color, t.total, 0)
            for (c in cambios.values) {
                if (c.diferencia > subio.diferencia) subio = c
                if (c.diferencia < bajo.diferencia) bajo = c
            }
        }

        return try {
            // Con empate, el primero del mes; y dentro del día por uuid, que es el mismo en la PC y en el celular
            fun buscar(columnas: String, final: String, leer: (Fila) -> Unit) {
                val sql = StringBuilder("SELECT $columnas FROM movimientos m JOIN categorias c ON c.id = m.categoria_id " +
                    "WHERE m.borrado = 0 AND c.tipo = 'gasto' AND m.fecha >= ? AND m.fecha <= ?" + SIN_TRANSFERENCIAS)
                val params = mutableListOf<Any?>(primero.toString(), ultimo.toString())
                filtrarCuenta(sql, params)
                sql.append(final)
                db.consultar(sql.toString(), *params.toTypedArray()) { leer(it) }
            }
            var r = ResumenMes(mes = primero, hayAntes = antes.isNotEmpty(), subio = subio, bajo = bajo, total = total)
            buscar("m.fecha, c.nombre, m.descripcion, c.color, m.monto", "ORDER BY m.monto DESC, m.fecha, m.uuid LIMIT 1") {
                r = r.copy(mayorFecha = fechaIso(it.texto(0)), mayorCategoria = it.texto(1), mayorDescripcion = it.texto(2),
                    mayorColor = it.entero(3).toInt(), mayorMonto = it.entero(4))
            }
            buscar("m.fecha, SUM(m.monto) AS total, COUNT(*)", "GROUP BY m.fecha ORDER BY total DESC, m.fecha LIMIT 1") {
                r = r.copy(diaCaro = fechaIso(it.texto(0)), diaTotal = it.entero(1), diaGastos = it.entero(2).toInt())
            }
            r.copy(hay = r.mayorFecha != null && r.diaCaro != null)
        } catch (_: Exception) {
            ResumenMes()
        }
    }

    // ====================================================================== importar

    private fun procesarImportacion(filas: List<FilaImportada>, guardar: Boolean): ResultadoImportacion {
        val r = ResultadoImportacion()
        // Cuántas veces está cada movimiento en la base: cada fila igual del archivo «gasta» una
        val existentes = HashMap<String, Int>()
        for (m in movimientos()) {
            val k = claveMovimiento(m.fecha ?: continue, m.tipo, m.categoria, m.monto, m.descripcion)
            existentes[k] = (existentes[k] ?: 0) + 1
        }
        val vistasEnArchivo = HashMap<String, Int>()
        val idsCuenta = HashMap<String, Long>()
        for (c in cuentasDinero()) idsCuenta[normalizar(c.nombre)] = c.id
        val cuentaPorDefecto = if (cuentaVista != 0L) cuentaVista else cuentaPrincipal()
        // Con las de las transferencias: un CSV exportado con transferencias vuelve a entrar en ellas
        val ids = HashMap<String, Long>()
        for (c in todasLasCategorias()) ids[c.tipo.bd + "\u001F" + normalizar(c.nombre)] = c.id

        val trabajo = {
            for (f in filas) {
                val fecha = f.fecha ?: continue
                val nombreCategoria = f.categoria.simplificado().ifEmpty { if (f.tipo == Tipo.Ingreso) "Ingresos Varios" else "Gastos Varios" }
                val clave = claveMovimiento(fecha, f.tipo, nombreCategoria, f.monto, f.descripcion)
                val vez = (vistasEnArchivo[clave] ?: 0) + 1
                vistasEnArchivo[clave] = vez
                if ((existentes[clave] ?: 0) > 0) {
                    existentes[clave] = existentes[clave]!! - 1
                    r.repetidos++
                    continue
                }
                val claveCategoria = f.tipo.bd + "\u001F" + normalizar(nombreCategoria)
                var idCategoria = ids[claveCategoria] ?: 0L
                if (idCategoria == 0L && normalizar(nombreCategoria) == normalizar(NOMBRE_TRANSFERENCIA)) {
                    idCategoria = -1
                    if (guardar) {
                        val (salida, entrada) = asegurarCategoriasTransferencia()
                        idCategoria = if (f.tipo == Tipo.Gasto) salida else entrada
                    }
                    ids[claveCategoria] = idCategoria
                }
                if (idCategoria == 0L) {
                    r.categoriasNuevas += "${f.tipo.texto}: $nombreCategoria"
                    idCategoria = if (guardar) insertarCategoria(nombreCategoria, f.tipo) else -1
                    ids[claveCategoria] = idCategoria
                }
                var idCuenta = cuentaPorDefecto
                val nombreCuenta = f.cuenta.simplificado()
                if (nombreCuenta.isNotEmpty()) {
                    idCuenta = idsCuenta[normalizar(nombreCuenta)] ?: 0L
                    if (idCuenta == 0L) {
                        r.cuentasNuevas += nombreCuenta
                        if (guardar) {
                            idCuenta = db.insertar("INSERT INTO cuentas_dinero (uuid, nombre) VALUES (?, ?)", uuidNuevo(), nombreLibreCuenta(nombreCuenta, 0))
                            marcar("cuentas_dinero", idCuenta)
                        } else idCuenta = -1
                        idsCuenta[normalizar(nombreCuenta)] = idCuenta
                    }
                }
                if (guardar) {
                    // uuid sacado del contenido: el mismo archivo importado en la PC y en el celular no queda duplicado
                    val uuid = "imp-" + hash32("$clave#$vez")
                    val yaEsta = (db.valorEntero("SELECT COUNT(*) FROM movimientos WHERE uuid = ?", uuid) ?: 0) > 0
                    val id = db.insertar("INSERT INTO movimientos (uuid, fecha, categoria_id, monto, descripcion, cuenta_id) VALUES (?, ?, ?, ?, ?, ?)",
                        if (yaEsta) uuidNuevo() else uuid, fecha.toString(), idCategoria, f.monto, f.descripcion.recortado(), idCuenta)
                    marcar("movimientos", id)
                }
                r.nuevos++
            }
        }
        if (guardar) db.transaccion(trabajo) else trabajo()
        return r
    }

    /** Sin guardar: no cambia nada. */
    fun previsualizarImportacion(filas: List<FilaImportada>): ResultadoImportacion =
        try { procesarImportacion(filas, false) } catch (_: Exception) { ResultadoImportacion() }

    fun importar(filas: List<FilaImportada>): ResultadoImportacion =
        try { procesarImportacion(filas, true) } catch (_: Exception) { ResultadoImportacion() }

    // ====================================================================== copias de seguridad

    fun backup(destino: String): Resultado = try {
        val archivo = File(destino)
        archivo.absoluteFile.parentFile?.mkdirs()
        archivo.delete()                                  // VACUUM INTO no sobrescribe
        db.ejecutar("VACUUM INTO '${destino.replace("'", "''")}'")
        Resultado(true)
    } catch (e: Exception) {
        Resultado(false, e.message ?: e.toString())
    }

    /**
     * Copia automática: una por día («cuentas-AAAA-MM-DD.db») en la carpeta; quedan las últimas [cuantas].
     * Si la de hoy ya está, no hace nada. Con una base en memoria tampoco.
     */
    fun respaldoAutomatico(carpeta: String, hoy: LocalDate = LocalDate.now(), cuantas: Int = 7): ResultadoRespaldo {
        if (ruta == ":memory:") return ResultadoRespaldo()
        val dir = File(carpeta)
        dir.mkdirs()
        if (!dir.isDirectory) return ResultadoRespaldo(ok = false, error = "No se pudo crear la carpeta $carpeta")
        val destino = File(dir, "cuentas-$hoy.db")
        var hecha = false
        if (!destino.exists()) {
            // Primero a un archivo aparte y después se renombra: si se corta a la mitad, no queda una copia rota
            val temporal = File(destino.path + ".tmp")
            val b = backup(temporal.path)
            if (!b.ok || !temporal.renameTo(destino)) {
                temporal.delete()
                return ResultadoRespaldo(ok = false, ruta = destino.path,
                    error = if (b.ok) "No se pudo guardar ${destino.path}" else b.error)
            }
            hecha = true
        }
        val patron = Regex("""^cuentas-[0-9]{4}-[0-9]{2}-[0-9]{2}\.db$""")
        val copias = (dir.list() ?: emptyArray()).filter { patron.matches(it) && File(dir, it).isFile }.sorted().toMutableList()
        var borradas = 0
        while (copias.size > maxOf(1, cuantas)) if (File(dir, copias.removeAt(0)).delete()) borradas++
        return ResultadoRespaldo(ok = true, hecha = hecha, ruta = destino.path, borradas = borradas)
    }

    // ====================================================================== sincronización: filas

    override fun cambiosDesde(desde: Long): JSONArray {
        val filas = JSONArray()
        try {
            db.consultar(SELECT_FILA_CAT + "WHERE cambio > ? ORDER BY cambio", desde) { filas.put(filaCategoria(it)) }
            db.consultar(SELECT_FILA_CTA + "WHERE cambio > ? ORDER BY cambio", desde) { filas.put(filaCuenta(it)) }
            db.consultar(SELECT_FILA_MOV + "WHERE m.cambio > ? ORDER BY m.cambio", desde) { filas.put(filaMovimiento(it)) }
            db.consultar(SELECT_FILA_REC + "WHERE r.cambio > ? ORDER BY r.cambio", desde) { filas.put(filaRecurrente(it)) }
            // config: ninguna clave se sincroniza desde la 2.1.0
        } catch (_: Exception) {
        }
        return filas
    }

    override fun filasPorUuid(uuids: List<String>): JSONArray {
        val filas = JSONArray()
        try {
            for (u in uuids) {
                if (u.startsWith("cfg:")) continue
                var hay = false
                db.consultar(SELECT_FILA_CAT + "WHERE uuid = ?", u) { if (!hay) { hay = true; filas.put(filaCategoria(it)) } }
                if (hay) continue
                db.consultar(SELECT_FILA_CTA + "WHERE uuid = ?", u) { if (!hay) { hay = true; filas.put(filaCuenta(it)) } }
                if (hay) continue
                db.consultar(SELECT_FILA_MOV + "WHERE m.uuid = ?", u) { if (!hay) { hay = true; filas.put(filaMovimiento(it)) } }
                if (hay) continue
                db.consultar(SELECT_FILA_REC + "WHERE r.uuid = ?", u) { if (!hay) { hay = true; filas.put(filaRecurrente(it)) } }
            }
        } catch (_: Exception) {
        }
        return filas
    }

    private fun nombreLibre(nombre: String, tipo: Tipo, excepto: Long): String {
        fun ocupado(n: String): Boolean {
            val c = buscarCategoria(n, tipo)
            return c != null && c.id != excepto
        }
        if (!ocupado(nombre)) return nombre
        var i = 2
        while (true) {
            val n = "$nombre ($i)"
            if (!ocupado(n)) return n
            i++
        }
    }

    /** (id, modificado, autor) de la fila local con ese uuid, o null. */
    private fun versionLocal(tabla: String, uuid: String): Triple<Long, Long, String>? {
        var v: Triple<Long, Long, String>? = null
        db.consultar("SELECT id, modificado, autor FROM $tabla WHERE uuid = ?", uuid) { if (v == null) v = Triple(it.entero(0), it.entero(1), it.texto(2)) }
        return v
    }

    override fun aplicarCambios(filas: JSONArray): ResultadoAplicar {
        val r = ResultadoAplicar()
        try {
            db.transaccion {
                class Pendiente(val id: Long, val uuid: String, val nombre: String, val tipo: Tipo)
                class CuentaPendiente(val id: Long, val uuid: String, val nombre: String)
                val pendientes = mutableListOf<Pendiente>()
                val cuentasPendientes = mutableListOf<CuentaPendiente>()
                val principal = cuentaPrincipal()
                // Sin cuenta (o una que no está): la principal
                fun idCuenta(uuidCuenta: String): Long =
                    (if (uuidCuenta.isEmpty()) null else db.valorEntero("SELECT id FROM cuentas_dinero WHERE uuid = ?", uuidCuenta)) ?: principal

                // ¿Gana la local? Entonces, si no son iguales, hay que mandarla
                fun ganaLocal(uuid: String, mod: Long, aut: String, local: Triple<Long, Long, String>): Boolean {
                    if (ganaRemota(mod, aut, local.second, local.third)) return false
                    if (mod != local.second || aut != local.third) r.ganadorasLocales += uuid
                    return true
                }

                for (tipoFila in listOf("cat", "cta", "mov", "rec", "cfg")) {
                    if (tipoFila == "mov") {
                        // Nombres definitivos de las categorías recién llegadas: si otra de acá ya se llama así,
                        // la que llegó queda «Nombre (2)» y ese nombre vuelve al otro dispositivo
                        for (p in pendientes) {
                            val libre = nombreLibre(p.nombre, p.tipo, p.id)
                            db.ejecutar("UPDATE categorias SET nombre = ? WHERE id = ?", libre, p.id)
                            if (libre != p.nombre) { marcar("categorias", p.id); r.ganadorasLocales += p.uuid } else r.aceptadas += p.uuid
                        }
                        for (p in cuentasPendientes) {
                            val libre = nombreLibreCuenta(p.nombre, p.id)
                            db.ejecutar("UPDATE cuentas_dinero SET nombre = ? WHERE id = ?", libre, p.id)
                            if (libre != p.nombre) { marcar("cuentas_dinero", p.id); r.ganadorasLocales += p.uuid } else r.aceptadas += p.uuid
                        }
                    }
                    for (i in 0 until filas.length()) {
                        val o = filas.opt(i) as? JSONObject ?: JSONObject()
                        if (o.txt("t") != tipoFila) continue
                        val uuid = o.txt("u")
                        val mod = o.ent("mod")
                        val aut = o.txt("aut")
                        val del = if (o.entero("del") != 0) 1 else 0
                        if (uuid.isEmpty()) { r.ignoradas++; continue }

                        when (tipoFila) {
                            "cat" -> {
                                val tipo = Tipo.deBd(o.txt("tp"))
                                val nombre = o.txt("n").simplificado()
                                val color = o.entero("col").coerceIn(0, COLORES - 1)
                                val presupuesto = maxOf(0L, o.ent("pres"))
                                if (nombre.isEmpty()) { r.ignoradas++; continue }
                                val local = versionLocal("categorias", uuid)
                                var id = 0L
                                if (local != null) {
                                    id = local.first
                                    if (ganaLocal(uuid, mod, aut, local)) continue
                                }
                                // El nombre definitivo se pone antes de los movimientos: primero uno provisorio único
                                val provisorio = if (del != 0) nombre else "\u0001" + uuid
                                if (id != 0L) {
                                    db.ejecutar("UPDATE categorias SET nombre = ?, color = ?, presupuesto = ?, borrado = ?, modificado = ?, autor = ?, cambio = ? WHERE id = ?",
                                        provisorio, color, presupuesto, del, mod, aut, siguienteCambio(), id)
                                } else {
                                    id = db.insertar("INSERT INTO categorias (uuid, nombre, tipo, color, presupuesto, borrado, modificado, autor, cambio) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                                        uuid, provisorio, tipo.bd, color, presupuesto, del, mod, aut, siguienteCambio())
                                }
                                if (del != 0) r.aceptadas += uuid else pendientes += Pendiente(id, uuid, nombre, tipo)
                                r.aplicadas++
                            }
                            "cta" -> {
                                val nombre = o.txt("n").simplificado()
                                val saldoIni = o.ent("si")
                                if (nombre.isEmpty()) { r.ignoradas++; continue }
                                val local = versionLocal("cuentas_dinero", uuid)
                                var id = 0L
                                if (local != null) {
                                    id = local.first
                                    if (ganaLocal(uuid, mod, aut, local)) continue
                                }
                                val provisorio = if (del != 0) nombre else "\u0001" + uuid
                                if (id != 0L) {
                                    db.ejecutar("UPDATE cuentas_dinero SET nombre = ?, saldo_inicial = ?, borrado = ?, modificado = ?, autor = ?, cambio = ? WHERE id = ?",
                                        provisorio, saldoIni, del, mod, aut, siguienteCambio(), id)
                                } else {
                                    id = db.insertar("INSERT INTO cuentas_dinero (uuid, nombre, saldo_inicial, borrado, modificado, autor, cambio) VALUES (?, ?, ?, ?, ?, ?, ?)",
                                        uuid, provisorio, saldoIni, del, mod, aut, siguienteCambio())
                                }
                                if (del != 0) r.aceptadas += uuid else cuentasPendientes += CuentaPendiente(id, uuid, nombre)
                                r.aplicadas++
                            }
                            "rec" -> {
                                val idCat = db.valorEntero("SELECT id FROM categorias WHERE uuid = ?", o.txt("cat"))
                                val monto = o.ent("mo")
                                val dia = o.entero("dia")
                                val de = fechaIso(o.txt("de"))
                                if (idCat == null || monto <= 0 || dia < 1 || dia > 31 || de == null) { r.ignoradas++; continue }
                                val local = versionLocal("recurrentes", uuid)
                                // (como la PC: el número de cambio se toma aunque después gane la local)
                                val datos = arrayOf<Any?>(idCat, idCuenta(o.txt("cu")), monto, o.txt("d"), dia, de.toString(), o.txt("ha"),
                                    if (o.entero("ac") != 0) 1 else 0, del, mod, aut, siguienteCambio())
                                if (local != null && ganaLocal(uuid, mod, aut, local)) continue
                                if (local != null) {
                                    db.ejecutar("UPDATE recurrentes SET categoria_id = ?, cuenta_id = ?, monto = ?, descripcion = ?, dia = ?, desde = ?, " +
                                        "hasta = ?, activo = ?, borrado = ?, modificado = ?, autor = ?, cambio = ? WHERE id = ?", *datos, local.first)
                                } else {
                                    db.ejecutar("INSERT INTO recurrentes (categoria_id, cuenta_id, monto, descripcion, dia, desde, hasta, activo, borrado, " +
                                        "modificado, autor, cambio, uuid) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", *datos, uuid)
                                }
                                r.aceptadas += uuid
                                r.aplicadas++
                            }
                            "mov" -> {
                                val fecha = fechaIso(o.txt("f"))
                                val monto = o.ent("mo")
                                val idCat = db.valorEntero("SELECT id FROM categorias WHERE uuid = ?", o.txt("cat"))
                                if (fecha == null || monto <= 0 || idCat == null) { r.ignoradas++; continue }
                                val local = versionLocal("movimientos", uuid)
                                val desc = o.txt("d")
                                if (local != null) {
                                    if (ganaLocal(uuid, mod, aut, local)) continue
                                    db.ejecutar("UPDATE movimientos SET fecha = ?, categoria_id = ?, monto = ?, descripcion = ?, cuenta_id = ?, borrado = ?, " +
                                        "modificado = ?, autor = ?, cambio = ? WHERE id = ?",
                                        fecha.toString(), idCat, monto, desc, idCuenta(o.txt("cu")), del, mod, aut, siguienteCambio(), local.first)
                                } else {
                                    db.ejecutar("INSERT INTO movimientos (uuid, fecha, categoria_id, monto, descripcion, cuenta_id, borrado, modificado, autor, cambio) " +
                                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                                        uuid, fecha.toString(), idCat, monto, desc, idCuenta(o.txt("cu")), del, mod, aut, siguienteCambio())
                                }
                                r.aceptadas += uuid
                                r.aplicadas++
                            }
                            else -> {
                                // config: ninguna clave se sincroniza desde la 2.1.0
                                if (o.txt("k") !in CONFIG_SINCRONIZADA) { r.ignoradas++; continue }
                            }
                        }
                    }
                }
                // Un movimiento vivo en una categoría borrada: la categoría vuelve, para no perder ni esconder el movimiento
                val revivir = mutableListOf<Long>()
                db.consultar("SELECT DISTINCT c.id FROM categorias c JOIN movimientos m ON m.categoria_id = c.id " +
                    "WHERE c.borrado = 1 AND m.borrado = 0") { revivir += it.entero(0) }
                for (id in revivir) {
                    var datos: Triple<String, String, String>? = null
                    db.consultar("SELECT nombre, tipo, uuid FROM categorias WHERE id = ?", id) { if (datos == null) datos = Triple(it.texto(0), it.texto(1), it.texto(2)) }
                    val (nombre, tipo, uuid) = datos ?: continue
                    r.aceptadas.removeAll { it == uuid }
                    r.ganadorasLocales += uuid
                    db.ejecutar("UPDATE categorias SET nombre = ?, borrado = 0 WHERE id = ?", nombreLibre(nombre, Tipo.deBd(tipo), id), id)
                    marcar("categorias", id)
                }
                // Lo mismo con las cuentas: un movimiento o fijo vivo en una cuenta borrada hace que vuelva
                val revivirCuentas = mutableListOf<Long>()
                db.consultar("SELECT DISTINCT cu.id FROM cuentas_dinero cu WHERE cu.borrado = 1 AND (" +
                    "EXISTS (SELECT 1 FROM movimientos m WHERE m.cuenta_id = cu.id AND m.borrado = 0) OR " +
                    "EXISTS (SELECT 1 FROM recurrentes f WHERE f.cuenta_id = cu.id AND f.borrado = 0))") { revivirCuentas += it.entero(0) }
                for (id in revivirCuentas) {
                    var datos: Pair<String, String>? = null
                    db.consultar("SELECT nombre, uuid FROM cuentas_dinero WHERE id = ?", id) { if (datos == null) datos = it.texto(0) to it.texto(1) }
                    val (nombre, uuid) = datos ?: continue
                    r.aceptadas.removeAll { it == uuid }
                    r.ganadorasLocales += uuid
                    db.ejecutar("UPDATE cuentas_dinero SET nombre = ?, borrado = 0 WHERE id = ?", nombreLibreCuenta(nombre, id), id)
                    marcar("cuentas_dinero", id)
                }
            }
        } catch (e: Exception) {
            return ResultadoAplicar(ok = false, error = e.message ?: e.toString())
        }
        return r
    }

    // ====================================================================== sincronización: pares

    fun pares(): List<Par> {
        val lista = mutableListOf<Par>()
        try {
            db.consultar("SELECT dispositivo, nombre, secreto, host, puerto, enviado, recibido, ultima_sinc FROM pares ORDER BY nombre") {
                lista += Par(it.texto(0), it.texto(1), it.texto(2), it.texto(3), it.entero(4).toInt(), it.entero(5), it.entero(6), it.texto(7))
            }
        } catch (_: Exception) {
        }
        return lista
    }

    override fun par(dispositivo: String): Par? = pares().firstOrNull { it.dispositivo == dispositivo }

    override fun guardarPar(p: Par) {
        try {
            db.ejecutar("INSERT INTO pares (dispositivo, nombre, secreto, host, puerto, enviado, recibido, ultima_sinc) VALUES (?, ?, ?, ?, ?, ?, ?, ?) " +
                "ON CONFLICT(dispositivo) DO UPDATE SET nombre = excluded.nombre, secreto = excluded.secreto, host = excluded.host, " +
                "puerto = excluded.puerto, enviado = excluded.enviado, recibido = excluded.recibido, ultima_sinc = excluded.ultima_sinc",
                p.dispositivo, p.nombre, p.secreto, p.host, p.puerto, p.enviado, p.recibido, p.ultimaSinc)
        } catch (_: Exception) {
        }
    }

    fun eliminarPar(dispositivo: String) {
        try { db.ejecutar("DELETE FROM pares WHERE dispositivo = ?", dispositivo) } catch (_: Exception) {}
    }
}
