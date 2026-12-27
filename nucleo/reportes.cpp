#include "reportes.h"
#include "dinero.h"
#include <QRegularExpression>
#include <QSet>
#include <algorithm>
#include <cmath>
#include <limits>

// ====================================================================== búsqueda

std::optional<FiltroMonto> interpretarFiltroMonto(const QString& palabra)
{
    constexpr Centavos infinito = std::numeric_limits<Centavos>::max();
    Centavos a = 0, b = 0;
    FiltroMonto f;

    static const QRegularExpression comparacion(QStringLiteral(R"(^(<=|>=|<|>)(.+)$)"));
    const auto c = comparacion.match(palabra);
    if (c.hasMatch()) {
        if (!parsearPesos(c.captured(2), &a)) return std::nullopt;
        f.minimo = 0;
        f.maximo = infinito;
        const QString op = c.captured(1);
        if (op == QLatin1String("<")) f.maximo = a - 1;          // en centavos: «menos de 3000» es hasta 2999,99
        else if (op == QLatin1String("<=")) f.maximo = a;
        else if (op == QLatin1String(">")) f.minimo = a + 1;
        else f.minimo = a;
        return f;
    }

    static const QRegularExpression rango(QStringLiteral(R"(^([^-]+)-([^-]+)$)"));
    const auto r = rango.match(palabra);
    if (r.hasMatch() && parsearPesos(r.captured(1), &a) && parsearPesos(r.captured(2), &b)) {
        f.minimo = std::min(a, b);
        f.maximo = std::max(a, b);
        return f;
    }
    return std::nullopt;
}

Busqueda::Busqueda(const QString& consulta)
{
    for (const QString& p : consulta.split(QLatin1Char(' '), Qt::SkipEmptyParts)) {
        if (const auto f = interpretarFiltroMonto(p)) montos_ << *f;
        else palabras_ << normalizar(p);
    }
}

bool Busqueda::coincide(const QString& textoNormalizado, Centavos monto) const
{
    for (const FiltroMonto& f : montos_) if (!f.coincide(monto)) return false;
    for (const QString& p : palabras_) if (!textoNormalizado.contains(p)) return false;
    return true;
}

QString textoCategoria(const Movimiento& m)
{
    if (!m.transferencia) return m.categoria;
    if (m.cuentaContraria.isEmpty()) return QStringLiteral("Transferencia");
    return m.tipo == Tipo::Gasto ? QStringLiteral("Transferencia a %1").arg(m.cuentaContraria)
                                 : QStringLiteral("Transferencia desde %1").arg(m.cuentaContraria);
}

QString textoBusqueda(const Movimiento& m)
{
    return normalizar(QStringList{textoCategoria(m), m.descripcion, m.transferencia ? QStringLiteral("Transferencia") : textoTipo(m.tipo),
                                  formatearPesos(m.monto), formatearNumero(m.monto), m.fecha.toString(QStringLiteral("dd/MM/yyyy")),
                                  m.cuenta}
                          .join(QLatin1Char(' ')));
}

// ====================================================================== etiquetas

QStringList etiquetasDe(const QString& descripcion)
{
    // # seguido de letras, números, _ o - («#vacaciones», «#auto-nuevo», «#2026»)
    static const QRegularExpression etiqueta(QStringLiteral(R"((?:^|\s)#([\w\-]+))"), QRegularExpression::UseUnicodePropertiesOption);
    QStringList lista;
    QSet<QString> vistas;
    auto it = etiqueta.globalMatch(descripcion);
    while (it.hasNext()) {
        const QString e = it.next().captured(1);
        const QString clave = normalizar(e);
        if (vistas.contains(clave)) continue;
        vistas.insert(clave);
        lista << QLatin1Char('#') + e;
    }
    return lista;
}

// ====================================================================== períodos

namespace {
bool esMesEntero(const QDate& desde, const QDate& hasta)
{
    return desde.day() == 1 && hasta == desde.addMonths(1).addDays(-1);
}
bool esAnioEntero(const QDate& desde, const QDate& hasta)
{
    return desde.month() == 1 && desde.day() == 1 && hasta == QDate(desde.year(), 12, 31);
}
QString fechaCorta(const QDate& d) { return QStringLiteral("%1/%2/%3").arg(d.day()).arg(d.month()).arg(d.year()); }
}

QPair<QDate, QDate> periodoAnterior(const QDate& desde, const QDate& hasta)
{
    if (!desde.isValid() || !hasta.isValid() || hasta < desde) return {};
    if (esMesEntero(desde, hasta)) {
        const QDate d = desde.addMonths(-1);
        return {d, d.addMonths(1).addDays(-1)};
    }
    if (esAnioEntero(desde, hasta)) return {QDate(desde.year() - 1, 1, 1), QDate(desde.year() - 1, 12, 31)};
    const qint64 dias = desde.daysTo(hasta) + 1;
    return {desde.addDays(-dias), desde.addDays(-1)};
}

QPair<QDate, QDate> rangoMovido(const QDate& desde, const QDate& hasta, int pasos)
{
    if (!desde.isValid() || !hasta.isValid() || hasta < desde) return {};
    if (desde.day() == 1 && hasta.day() == hasta.daysInMonth()) {
        const int meses = (hasta.year() - desde.year()) * 12 + hasta.month() - desde.month() + 1;
        const QDate d = desde.addMonths(pasos * meses);
        return {d, d.addMonths(meses).addDays(-1)};
    }
    const qint64 dias = desde.daysTo(hasta) + 1;
    return {desde.addDays(pasos * dias), hasta.addDays(pasos * dias)};
}

QString nombrePeriodo(const QDate& desde, const QDate& hasta)
{
    if (!desde.isValid() || !hasta.isValid()) return QStringLiteral("todo");
    if (esMesEntero(desde, hasta)) return QStringLiteral("%1 %2").arg(nombreMes(desde.month()).toLower()).arg(desde.year());
    if (esAnioEntero(desde, hasta)) return QString::number(desde.year());
    if (desde == hasta) return fechaCorta(desde);
    return QStringLiteral("%1 al %2").arg(fechaCorta(desde), fechaCorta(hasta));
}

QString textoPeriodoAnterior(const QDate& desde, const QDate& hasta)
{
    const auto [d, h] = periodoAnterior(desde, hasta);
    if (!d.isValid()) return QString();
    if (esMesEntero(desde, hasta) || esAnioEntero(desde, hasta)) return QStringLiteral("en ") + nombrePeriodo(d, h);
    const qint64 dias = d.daysTo(h) + 1;
    return dias == 1 ? QStringLiteral("el día anterior") : QStringLiteral("en los %1 días anteriores").arg(dias);
}

QString textoVariacion(Centavos actual, Centavos anterior)
{
    if (anterior <= 0) return QString();
    if (actual == anterior) return QStringLiteral("igual");
    const double pct = 100.0 * double(actual - anterior) / double(anterior);
    const long redondeado = std::lround(std::fabs(pct));
    if (redondeado == 0) return QStringLiteral("igual");
    return QStringLiteral("%1%2 %").arg(pct > 0 ? QStringLiteral("+") : QStringLiteral("−")).arg(redondeado);
}

int signoVariacion(Centavos actual, Centavos anterior)
{
    const QString t = textoVariacion(actual, anterior);
    if (t.isEmpty() || t == QLatin1String("igual")) return 0;
    return actual > anterior ? 1 : -1;
}

// ====================================================================== cuánto se puede gastar hoy

TextosGastoDiario textosGastoDiario(const GastoDiario& g)
{
    TextosGastoDiario t;
    if (!g.hay) return t;
    const Centavos libre = g.libre(), porDia = g.porDia(), paraHoy = g.paraHoy();
    t.monto = formatearPesos(std::max<Centavos>(0, paraHoy));

    if (libre + g.gastadoHoy <= 0) {                    // ya no quedaba nada antes de hoy
        if (!g.porPresupuesto) t.detalle = QStringLiteral("Ya gastaste lo que entró este mes");
        else if (libre < 0) t.detalle = QStringLiteral("Te pasaste del presupuesto por %1").arg(formatearPesos(-libre));
        else t.detalle = QStringLiteral("Ya usaste todo el presupuesto");
        t.signo = g.porPresupuesto && libre < 0 ? -1 : 0;
    } else if (paraHoy > 0) {
        t.detalle = g.dias == 1 ? QStringLiteral("Es el último día del mes")
                                : QStringLiteral("Quedan %1 para %2 días").arg(formatearPesos(libre)).arg(g.dias);
        t.signo = 1;
    } else {                                            // lo de hoy ya se gastó
        const Centavos manana = libre > 0 && g.dias > 1 ? libre / (g.dias - 1) / 100 * 100 : 0;
        if (g.dias == 1) t.detalle = QStringLiteral("Es el último día del mes");
        else if (manana > 0) t.detalle = QStringLiteral("Desde mañana, %1 por día").arg(formatearPesos(manana));
        else t.detalle = QStringLiteral("Ya no queda para el resto del mes");
        t.signo = paraHoy < 0 ? -1 : 0;
    }

    QStringList a;
    a << (g.porPresupuesto ? QStringLiteral("Presupuestos del mes: %1") : QStringLiteral("Entró este mes: %1")).arg(formatearPesos(g.total));
    a << (g.porPresupuesto ? QStringLiteral("Gastado en esas categorías: %1") : QStringLiteral("Gastado este mes: %1")).arg(formatearPesos(g.gastado));
    if (g.fijosPendientes > 0) a << QStringLiteral("Gastos fijos que faltan: %1").arg(formatearPesos(g.fijosPendientes));
    a << QStringLiteral("Para cada día, contando hoy (%1): %2").arg(g.dias == 1 ? QStringLiteral("queda 1") : QStringLiteral("quedan %1").arg(g.dias),
                                                                       formatearPesos(porDia));
    if (g.gastadoHoy > 0) a << QStringLiteral("Hoy ya gastaste: %1").arg(formatearPesos(g.gastadoHoy));
    if (!g.porPresupuesto) a << QStringLiteral("Si ponés presupuestos en Categorías, la cuenta sale de ellos.");
    t.ayuda = a.join(QLatin1Char('\n'));
    return t;
}

// ====================================================================== tu mes en cinco tarjetas

namespace {
// Parte del total, en por ciento entero para abajo: «El 28 % de…» · «Menos del 1 % de…»
QString parteDe(Centavos parte, Centavos total)
{
    const qint64 pct = total > 0 ? parte * 100 / total : 0;
    return pct > 0 ? QStringLiteral("El %1 % de").arg(pct) : QStringLiteral("Menos del 1 % de");
}

TarjetaMes tarjetaCambio(const ResumenMes& r, const CambioCategoria& c, bool subio, const QString& mes, const QString& antes)
{
    TarjetaMes t;
    t.titulo = subio ? QStringLiteral("Lo que más subió") : QStringLiteral("Lo que más bajó");
    if (!r.hayAntes) {
        t.valor = QStringLiteral("Sin comparación");
        t.detalle = QStringLiteral("En %1 no hay gastos anotados").arg(antes);
        return t;
    }
    if (c.nombre.isEmpty()) {
        t.valor = QStringLiteral("Nada");
        t.detalle = (subio ? QStringLiteral("No gastaste más que en %1 en ninguna categoría")
                           : QStringLiteral("No gastaste menos que en %1 en ninguna categoría")).arg(antes);
        return t;
    }
    t.valor = c.nombre;
    t.color = c.color;
    t.renglon = (subio ? QStringLiteral("%1 más que en %2") : QStringLiteral("%1 menos que en %2"))
                    .arg(formatearPesos(subio ? c.diferencia() : -c.diferencia()), antes);
    t.signoRenglon = subio ? -1 : 1;                            // gastar más es malo (rojo)
    if (c.antes <= 0) t.detalle = QStringLiteral("En %1 no habías gastado en esto").arg(antes);
    else if (c.ahora <= 0) t.detalle = QStringLiteral("En %1 no gastaste en esto").arg(mes);
    else {
        t.detalle = QStringLiteral("De %1 a %2").arg(formatearPesos(c.antes), formatearPesos(c.ahora));
        if (signoVariacion(c.ahora, c.antes) != 0) t.detalle += QStringLiteral(" (%1)").arg(textoVariacion(c.ahora, c.antes));
    }
    return t;
}
}

TextosResumenMes textosResumenMes(const ResumenMes& r)
{
    TextosResumenMes t;
    if (!r.hay) return t;
    const QString mes = nombreMes(r.mes.month()).toLower();
    const QString antes = nombreMes(r.mes.addMonths(-1).month()).toLower();
    t.titulo = QStringLiteral("Tu %1 en cinco tarjetas").arg(mes);
    t.mes = QStringLiteral("%1 %2").arg(nombreMes(r.mes.month())).arg(r.mes.year());
    t.tarjetas << tarjetaCambio(r, r.subio, true, mes, antes) << tarjetaCambio(r, r.bajo, false, mes, antes);

    TarjetaMes mayor;
    mayor.titulo = QStringLiteral("El gasto más grande");
    mayor.valor = formatearPesos(r.mayorMonto);
    mayor.signoValor = -1;
    mayor.color = r.mayorColor;
    mayor.renglon = r.mayorDescripcion.isEmpty() ? r.mayorCategoria : r.mayorCategoria + QStringLiteral(": ") + r.mayorDescripcion;
    mayor.detalle = QStringLiteral("%1 %2 de %3").arg(nombreDia(r.mayorFecha)).arg(r.mayorFecha.day()).arg(mes);
    t.tarjetas << mayor;

    TarjetaMes dia;
    dia.titulo = QStringLiteral("El día más caro");
    dia.valor = QStringLiteral("%1 %2").arg(nombreDia(r.diaCaro)).arg(r.diaCaro.day());
    dia.renglon = (r.diaGastos == 1 ? QStringLiteral("%1 en %2 gasto") : QStringLiteral("%1 en %2 gastos"))
                      .arg(formatearPesos(r.diaTotal)).arg(r.diaGastos);
    dia.signoRenglon = -1;
    dia.detalle = parteDe(r.diaTotal, r.total.gastos) + QStringLiteral(" lo que gastaste en el mes");
    t.tarjetas << dia;

    TarjetaMes quedo;
    const Centavos saldo = r.total.saldo();
    quedo.titulo = QStringLiteral("Lo que quedó");
    quedo.valor = formatearPesosConSigno(saldo);
    quedo.signoValor = saldo > 0 ? 1 : saldo < 0 ? -1 : 0;
    if (r.total.ingresos <= 0) quedo.renglon = QStringLiteral("En %1 no hay ingresos anotados").arg(mes);
    else if (saldo > 0) quedo.renglon = parteDe(saldo, r.total.ingresos) + QStringLiteral(" lo que entró");
    else if (saldo < 0) quedo.renglon = QStringLiteral("Gastaste más de lo que entró");
    else quedo.renglon = QStringLiteral("Gastaste justo lo que entró");
    quedo.detalle = r.total.ingresos > 0
        ? QStringLiteral("Entraron %1 y gastaste %2").arg(formatearPesos(r.total.ingresos), formatearPesos(r.total.gastos))
        : QStringLiteral("Gastaste %1").arg(formatearPesos(r.total.gastos));
    t.tarjetas << quedo;
    return t;
}
