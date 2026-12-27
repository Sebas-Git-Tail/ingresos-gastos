#pragma once
#include <QDate>
#include <QList>
#include <QString>

// Los montos se guardan en CENTAVOS enteros: así las sumas son exactas (con double, 0,1 + 0,2 no da 0,3)
using Centavos = qint64;

enum class Tipo { Ingreso, Gasto };

struct Categoria {
    qint64 id = 0;
    QString nombre;
    Tipo tipo = Tipo::Gasto;
    int color = 0;              // posición en la paleta de los gráficos (0 a 7)
    int movimientos = 0;        // cuántos movimientos la usan (se completa al listar)
    Centavos presupuesto = 0;   // (gastos) cuánto se piensa gastar por mes; 0 = sin presupuesto
};

struct Movimiento {
    qint64 id = 0;
    QDate fecha;
    qint64 categoriaId = 0;
    QString categoria;          // nombre (se completa al listar)
    Tipo tipo = Tipo::Gasto;    // el de su categoría
    int color = 0;              // el de su categoría
    Centavos monto = 0;         // siempre positivo; el tipo dice si suma o resta
    QString descripcion;
    qint64 cuentaId = 0;        // en qué cuenta (efectivo, banco...); 0 = la principal
    QString cuenta;             // nombre (se completa al listar)
    // Una mitad de una transferencia entre cuentas (la salida es un «gasto» y la entrada un «ingreso», pero
    // no cuentan en los totales ni en las tortas). Se completa al listar.
    bool transferencia = false;
    qint64 cuentaContrariaId = 0;   // la otra cuenta (a dónde fue o de dónde vino); 0 si no se sabe
    QString cuentaContraria;
};

// Plata que pasa de una cuenta a otra (sacar del banco, cargar Mercado Pago...). En la base son dos
// movimientos: la salida de una cuenta y la entrada en la otra.
struct Transferencia {
    qint64 id = 0;              // id de cualquiera de las dos mitades; 0 = una nueva
    QDate fecha;
    qint64 desde = 0;           // cuenta de la que sale
    qint64 hasta = 0;           // cuenta a la que entra
    Centavos monto = 0;
    QString descripcion;
};

// Una cuenta de dinero: efectivo, banco, Mercado Pago... Siempre hay una (la principal).
struct CuentaDinero {
    qint64 id = 0;
    QString nombre;
    Centavos saldoInicial = 0;
    Centavos saldo = 0;         // saldo inicial + ingresos - gastos hasta hoy (se completa al listar)
    int movimientos = 0;
    bool principal = false;     // la que trae el programa: no se puede eliminar
};

// Un movimiento fijo que se carga solo todos los meses (sueldo, alquiler, internet...)
struct Recurrente {
    qint64 id = 0;
    qint64 categoriaId = 0;
    QString categoria;          // nombre (se completa al listar)
    Tipo tipo = Tipo::Gasto;    // el de su categoría
    qint64 cuentaId = 0;        // 0 = la principal
    QString cuenta;
    Centavos monto = 0;
    QString descripcion;
    int dia = 1;                // día del mes (si el mes es más corto, el último día)
    QDate desde;                // desde qué fecha (incluida)
    QDate hasta;                // hasta qué fecha; inválida = sin fin
    bool activo = true;
};

// Cómo va el presupuesto de una categoría de gasto en un mes
struct EstadoPresupuesto {
    qint64 categoriaId = 0;
    QString nombre;
    int color = 0;
    Centavos presupuesto = 0;
    Centavos gastado = 0;
    int porcentaje() const { return presupuesto > 0 ? int(gastado * 100 / presupuesto) : 0; }
};

// «¿Cuánto puedo gastar hoy?»: lo que queda del mes repartido entre los días que faltan.
// Con presupuestos, sale de ellos (y cuentan solo los gastos y los fijos de esas categorías); sin ninguno,
// de lo que ya entró este mes. Es de todas las cuentas, como los presupuestos.
struct GastoDiario {
    bool hay = false;               // false: ni presupuestos ni ingresos este mes (no hay de dónde sacar la cuenta)
    bool porPresupuesto = false;
    Centavos total = 0;             // la suma de los presupuestos, o lo que entró hasta hoy
    Centavos gastado = 0;           // en todo el mes (también lo de hoy y lo anotado con fecha futura)
    Centavos gastadoHoy = 0;        // hoy, sin los gastos fijos
    Centavos fijosPendientes = 0;   // gastos fijos de este mes que todavía no se cargaron
    int dias = 0;                   // los que quedan del mes, contando hoy
    Centavos libre() const { return total - gastado - fijosPendientes; }
    // Lo de cada día, como estaba al empezar el de hoy (en pesos enteros, para abajo): así lo que se gasta hoy
    // se descuenta de lo de hoy y no de lo de mañana
    Centavos porDia() const
    {
        const Centavos base = libre() + gastadoHoy;
        return base > 0 && dias > 0 ? base / dias / 100 * 100 : 0;
    }
    Centavos paraHoy() const { return porDia() - gastadoHoy; }   // negativo: hoy se gastó de más
};

// Total de una categoría en un período (para la torta y la tabla de totales)
struct TotalCategoria {
    qint64 categoriaId = 0;
    QString nombre;
    Tipo tipo = Tipo::Gasto;
    int color = 0;
    Centavos total = 0;
};

// Lo que se movió con una etiqueta (#vacaciones) en un período
struct TotalEtiqueta {
    QString nombre;             // "#vacaciones" (como se escribió la primera vez)
    Centavos ingresos = 0;
    Centavos gastos = 0;
    int movimientos = 0;
    Centavos saldo() const { return ingresos - gastos; }
};

// Ingresos y gastos de un mes o de un año
struct TotalPeriodo {
    Centavos ingresos = 0;
    Centavos gastos = 0;
    Centavos saldo() const { return ingresos - gastos; }
};

// Cuánto cambió lo gastado en una categoría contra el mes anterior
struct CambioCategoria {
    QString nombre;             // vacío: ninguna (ni subió ni bajó, o no hay contra qué comparar)
    int color = 0;
    Centavos antes = 0;
    Centavos ahora = 0;
    Centavos diferencia() const { return ahora - antes; }
};

// «Tu mes en cinco tarjetas»: qué subió, qué bajó, el gasto más grande, el día más caro y cuánto quedó.
// Solo de un mes que ya terminó y tuvo gastos. Es de la cuenta que se mira, como las tarjetas del período.
struct ResumenMes {
    bool hay = false;
    QDate mes;                  // el día 1
    bool hayAntes = false;      // el mes anterior tuvo gastos: hay contra qué comparar
    CambioCategoria subio;      // la categoría de gasto que más plata subió
    CambioCategoria bajo;       // y la que más bajó
    QDate mayorFecha;           // el gasto más grande
    QString mayorCategoria;
    QString mayorDescripcion;
    int mayorColor = 0;
    Centavos mayorMonto = 0;
    QDate diaCaro;              // el día que más se gastó
    Centavos diaTotal = 0;
    int diaGastos = 0;          // cuántos gastos hubo ese día
    TotalPeriodo total;
};

inline QString textoTipo(Tipo t) { return t == Tipo::Ingreso ? QStringLiteral("Ingreso") : QStringLiteral("Gasto"); }
