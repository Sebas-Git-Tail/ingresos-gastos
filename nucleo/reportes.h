#pragma once
#include "modelos.h"
#include <QPair>
#include <QStringList>
#include <optional>

// Lo que comparten la PC y el celular para buscar, etiquetar y comparar períodos.

// ---- búsqueda: cada palabra tiene que aparecer (sin mayúsculas ni tildes) y los filtros por monto, cumplirse
struct FiltroMonto {
    Centavos minimo = 0, maximo = 0;    // los dos incluidos
    bool coincide(Centavos c) const { return c >= minimo && c <= maximo; }
};
// «2000-5000» · «<3000» · «<=3.000,50» · «>2000» · «>=2000» -> filtro por monto; si no es una de esas, nullopt.
// Un número suelto («15.000») no es un filtro: se sigue buscando como texto (en el monto y en la descripción).
std::optional<FiltroMonto> interpretarFiltroMonto(const QString& palabra);

class Busqueda
{
public:
    explicit Busqueda(const QString& consulta = QString());
    bool vacia() const { return palabras_.isEmpty() && montos_.isEmpty(); }
    // textoNormalizado: el de textoBusqueda(); monto: siempre positivo
    bool coincide(const QString& textoNormalizado, Centavos monto) const;

private:
    QStringList palabras_;
    QList<FiltroMonto> montos_;
};

// Todo lo que se puede buscar de un movimiento, ya normalizado: categoría, descripción (con sus #etiquetas),
// tipo, monto, fecha y cuenta
QString textoBusqueda(const Movimiento& m);

// Cómo se muestra la categoría: la suya o, en una transferencia, «Transferencia a Banco» / «Transferencia desde Efectivo»
QString textoCategoria(const Movimiento& m);

// ---- etiquetas: las palabras con # de la descripción («Pasajes #vacaciones #2026»)
QStringList etiquetasDe(const QString& descripcion);     // sin repetir (sin importar mayúsculas), como se escribieron

// ---- períodos de los reportes
// El período con el que se compara: un mes entero -> el mes anterior; un año entero -> el año anterior;
// cualquier otro rango -> la misma cantidad de días justo antes
QPair<QDate, QDate> periodoAnterior(const QDate& desde, const QDate& hasta);
// El rango corrido «pasos» veces (‹ ›): meses enteros -> los mismos meses antes o después (1/11–30/11 -> octubre);
// cualquier otro rango -> la misma cantidad de días
QPair<QDate, QDate> rangoMovido(const QDate& desde, const QDate& hasta, int pasos);
// "octubre 2026" · "2025" · "1/3/2026 al 15/4/2026"
QString nombrePeriodo(const QDate& desde, const QDate& hasta);
// Con qué se compara, para escribir «+12 % que en octubre 2026»: "en octubre 2026" · "en 2025" · "en los 10 días anteriores"
QString textoPeriodoAnterior(const QDate& desde, const QDate& hasta);
// "+12 %" · "−5 %" · "igual"; vacío si antes no hubo nada (no hay contra qué comparar)
QString textoVariacion(Centavos actual, Centavos anterior);
// Signo de la variación para pintarla: 1 si subió, -1 si bajó, 0 igual o sin comparación
int signoVariacion(Centavos actual, Centavos anterior);

// ---- «Hoy podés gastar»: lo que se muestra de Cuentas::gastoDiario()
struct TextosGastoDiario {
    QString monto;      // "$ 8.500,00" (nunca negativo)
    QString detalle;    // "Quedan $ 42.500,00 para 5 días" · "Desde mañana, $ 8.000,00 por día"
    QString ayuda;      // de dónde sale la cuenta, un renglón por dato
    int signo = 0;      // para pintar el monto: 1 se puede, -1 hoy o en el mes se gastó de más, 0 ni una ni otra
};
TextosGastoDiario textosGastoDiario(const GastoDiario& g);

// ---- «Tu mes en cinco tarjetas»: lo que se muestra de Cuentas::resumenMes()
struct TarjetaMes {
    QString titulo;         // "Lo que más subió"
    QString valor;          // en grande: "Transporte" · "$ 120.000,00" · "Domingo 8"
    int signoValor = 0;     // para pintarlo: 1 verde, -1 rojo, 0 color normal
    int color = -1;         // color de la categoría (0 a 7), o -1 si la tarjeta no es de una
    QString renglon;        // "$ 30.000,00 más que en octubre" (puede ir vacío)
    int signoRenglon = 0;
    QString detalle;        // "De $ 65.000,00 a $ 95.000,00 (+46 %)"
};
struct TextosResumenMes {
    QString titulo;             // "Tu noviembre en cinco tarjetas"; vacío si no hay resumen
    QString mes;                // "Noviembre 2026"
    QList<TarjetaMes> tarjetas; // siempre cinco: subió, bajó, gasto más grande, día más caro y lo que quedó
};
TextosResumenMes textosResumenMes(const ResumenMes& r);
