// La misma interfaz Bd sobre sqlite-jdbc, para probar Cuentas en la JVM (sin Android).
package ar.ingresosgastos.app.nucleo

import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException

class BdJdbc(ruta: String) : Bd {
    private val con: Connection = try {
        DriverManager.getConnection("jdbc:sqlite:$ruta")
    } catch (e: SQLException) { throw ErrorBD(e.message ?: "no se pudo abrir la base") }
    private var profundidad = 0

    private fun preparar(sql: String, params: Array<out Any?>): PreparedStatement {
        val st = con.prepareStatement(sql)
        params.forEachIndexed { i, p ->
            val n = i + 1
            when (p) {
                null -> st.setNull(n, java.sql.Types.NULL)
                is String -> st.setString(n, p)
                is Long -> st.setLong(n, p)
                is Int -> st.setLong(n, p.toLong())
                is Boolean -> st.setLong(n, if (p) 1 else 0)
                is Double -> st.setDouble(n, p)
                is Float -> st.setDouble(n, p.toDouble())
                else -> st.setString(n, p.toString())
            }
        }
        return st
    }

    override fun ejecutar(sql: String, vararg params: Any?) {
        try { preparar(sql, params).use { it.execute() } } catch (e: SQLException) { throw ErrorBD(e.message ?: sql) }
    }

    override fun insertar(sql: String, vararg params: Any?): Long {
        try {
            preparar(sql, params).use { it.executeUpdate() }
            con.createStatement().use { s -> s.executeQuery("SELECT last_insert_rowid()").use { r -> r.next(); return r.getLong(1) } }
        } catch (e: SQLException) { throw ErrorBD(e.message ?: sql) }
    }

    override fun consultar(sql: String, vararg params: Any?, fila: (Fila) -> Unit) {
        try {
            preparar(sql, params).use { st ->
                st.executeQuery().use { rs: ResultSet ->
                    val f = object : Fila {
                        override fun texto(i: Int) = rs.getString(i + 1) ?: ""
                        override fun textoONulo(i: Int): String? = rs.getString(i + 1)
                        override fun entero(i: Int) = rs.getLong(i + 1)
                        override fun real(i: Int) = rs.getDouble(i + 1)
                        override fun esNulo(i: Int) = rs.getObject(i + 1) == null
                    }
                    while (rs.next()) fila(f)
                }
            }
        } catch (e: SQLException) { throw ErrorBD(e.message ?: sql) }
    }

    override fun <T> transaccion(bloque: () -> T): T {
        if (profundidad++ == 0) con.autoCommit = false
        var ok = false
        try {
            val r = bloque()
            ok = true
            return r
        } finally {
            if (--profundidad == 0) {
                if (ok) con.commit() else con.rollback()
                con.autoCommit = true
            }
        }
    }

    override fun cerrar() = con.close()
}
