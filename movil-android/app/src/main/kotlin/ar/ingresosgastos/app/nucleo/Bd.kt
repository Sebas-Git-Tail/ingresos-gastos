// Acceso a SQLite con parámetros tipados. En el celular usa el SQLite de Android (BdAndroid); en las pruebas
// de la JVM, sqlite-jdbc. Así Cuentas es el mismo código en los dos lados.
package ar.ingresosgastos.app.nucleo

import android.database.Cursor
import android.database.sqlite.SQLiteCursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteQuery

class ErrorBD(mensaje: String) : Exception(mensaje)

/** Un «no» dentro de una transacción (stock insuficiente, ya no existe...): se deshace todo y se devuelve el texto. */
class Rechazo(mensaje: String) : Exception(mensaje)

interface Fila {
    fun texto(i: Int): String            // NULL = ""
    fun textoONulo(i: Int): String?
    fun entero(i: Int): Long             // NULL = 0
    fun real(i: Int): Double             // NULL = 0
    fun esNulo(i: Int): Boolean
}

interface Bd {
    fun ejecutar(sql: String, vararg params: Any?)
    fun insertar(sql: String, vararg params: Any?): Long          // devuelve el id de la fila nueva
    fun consultar(sql: String, vararg params: Any?, fila: (Fila) -> Unit)
    fun <T> transaccion(bloque: () -> T): T                       // todo o nada (se puede anidar)
    fun cerrar()

    /** El primer valor de la primera fila, o null si no hay filas o es NULL. */
    fun valorTexto(sql: String, vararg params: Any?): String? {
        var v: String? = null
        var hay = false
        consultar(sql, *params) { if (!hay) { hay = true; v = it.textoONulo(0) } }
        return v
    }

    fun valorEntero(sql: String, vararg params: Any?): Long? {
        var v: Long? = null
        var hay = false
        consultar(sql, *params) { if (!hay) { hay = true; v = if (it.esNulo(0)) null else it.entero(0) } }
        return v
    }

    fun valorReal(sql: String, vararg params: Any?): Double? {
        var v: Double? = null
        var hay = false
        consultar(sql, *params) { if (!hay) { hay = true; v = if (it.esNulo(0)) null else it.real(0) } }
        return v
    }
}

/** SQLite de Android. Los parámetros se enlazan con su tipo (String, Long/Int, Double, Boolean como 0/1, null). */
class BdAndroid(ruta: String) : Bd {
    private val db: SQLiteDatabase = try {
        // NO_LOCALIZED_COLLATORS: que Android no le agregue su tabla android_metadata a la base de siempre
        SQLiteDatabase.openDatabase(ruta, null,
            SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
    } catch (e: SQLiteException) { throw ErrorBD(e.message ?: "no se pudo abrir la base") }

    init {
        // Como QSQLITE de Qt: sin WAL (un solo archivo .db, igual que siempre) y con las claves foráneas prendidas
        runCatching { db.disableWriteAheadLogging() }
    }

    private fun enlazar(query: SQLiteQuery, params: Array<out Any?>) {
        params.forEachIndexed { i, p ->
            val n = i + 1
            when (p) {
                null -> query.bindNull(n)
                is String -> query.bindString(n, p)
                is Long -> query.bindLong(n, p)
                is Int -> query.bindLong(n, p.toLong())
                is Boolean -> query.bindLong(n, if (p) 1 else 0)
                is Double -> query.bindDouble(n, p)
                is Float -> query.bindDouble(n, p.toDouble())
                else -> query.bindString(n, p.toString())
            }
        }
    }

    private fun aArgs(params: Array<out Any?>): Array<Any?> = Array(params.size) { i ->
        when (val p = params[i]) {
            is Boolean -> if (p) 1L else 0L
            is Int -> p.toLong()
            is Float -> p.toDouble()
            else -> p
        }
    }

    override fun ejecutar(sql: String, vararg params: Any?) {
        try {
            if (params.isEmpty()) db.execSQL(sql) else db.execSQL(sql, aArgs(params))
        } catch (e: SQLiteException) { throw ErrorBD(e.message ?: sql) }
    }

    override fun insertar(sql: String, vararg params: Any?): Long {
        try {
            db.compileStatement(sql).use { st ->
                params.forEachIndexed { i, p ->
                    val n = i + 1
                    when (p) {
                        null -> st.bindNull(n)
                        is String -> st.bindString(n, p)
                        is Long -> st.bindLong(n, p)
                        is Int -> st.bindLong(n, p.toLong())
                        is Boolean -> st.bindLong(n, if (p) 1 else 0)
                        is Double -> st.bindDouble(n, p)
                        else -> st.bindString(n, p.toString())
                    }
                }
                return st.executeInsert()
            }
        } catch (e: SQLiteException) { throw ErrorBD(e.message ?: sql) }
    }

    override fun consultar(sql: String, vararg params: Any?, fila: (Fila) -> Unit) {
        val cursor: Cursor = try {
            db.rawQueryWithFactory({ _, driver, tabla, query ->
                enlazar(query, params)
                SQLiteCursor(driver, tabla, query)
            }, sql, null, "")
        } catch (e: SQLiteException) { throw ErrorBD(e.message ?: sql) }
        cursor.use { c ->
            val f = object : Fila {
                override fun texto(i: Int) = if (c.isNull(i)) "" else c.getString(i)
                override fun textoONulo(i: Int): String? = if (c.isNull(i)) null else c.getString(i)
                override fun entero(i: Int) = if (c.isNull(i)) 0L else c.getLong(i)
                override fun real(i: Int) = if (c.isNull(i)) 0.0 else c.getDouble(i)
                override fun esNulo(i: Int) = c.isNull(i)
            }
            try {
                while (c.moveToNext()) fila(f)
            } catch (e: SQLiteException) { throw ErrorBD(e.message ?: sql) }
        }
    }

    override fun <T> transaccion(bloque: () -> T): T {
        db.beginTransaction()
        try {
            val r = bloque()
            db.setTransactionSuccessful()
            return r
        } finally {
            db.endTransaction()
        }
    }

    override fun cerrar() = db.close()
}
