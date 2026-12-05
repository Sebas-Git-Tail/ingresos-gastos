// La PC de Ingresos y Gastos (Cuentas + ServidorSinc reales) manejada por la entrada estándar, una orden por renglón.
// La prueba cruzada de Kotlin (CruzadaTest) manda las mismas órdenes a esta PC y a la base en Kotlin y compara.
//   codigo | resumen | cambios n | aplicar [json] | pares | olvidar | dispositivo | secuencia | salir
//   categoria ingreso|gasto nombre | renombrarCat id nombre | color id n | eliminarCat id moverA | presupuesto id monto
//   idcat ingreso|gasto nombre | idcuenta nombre | verCuenta id | saldoInicial c
//   mov {"id","f","cat","mo","d","cu"} (id 0 = nuevo) | eliminar id | restaurar id
//   transf {"id","f","de","a","mo","d"} | cuenta saldo nombre | renombrarCuenta id nombre | saldoCuenta id c
//   eliminarCuenta id moverA | fijo {"id","cat","cu","mo","d","dia","de","ha","ac"} | eliminarFijo id | generar AAAA-MM-DD
//   importar "csv" | previsualizar "csv" | csv | informe desde|- hasta|- anio mes
// Respuestas: PUERTO n | CODIGO n | OK [id...] | NO texto | RESUMEN json | INFORME json | CAMBIOS json | CSV json
//             PARES n | DISPOSITIVO d | SECUENCIA n | EMPAREJADO nombre | SINCRONIZADO r e | FALLO texto
#include "csv.h"
#include "db.h"
#include "dinero.h"
#include "reportes.h"
#include "sincronizacion.h"

#include <QCoreApplication>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <cstdio>
#include <iostream>
#include <string>
#include <thread>

namespace {
void decir(const QString& s)
{
    std::printf("%s\n", s.toUtf8().constData());
    std::fflush(stdout);
}

QString json(const QJsonArray& a) { return QString::fromUtf8(QJsonDocument(a).toJson(QJsonDocument::Compact)); }
QString textoJson(const QString& s) { return json(QJsonArray{s}).mid(1).chopped(1); }   // "texto" con escapes
QString leerTextoJson(const QString& s) { return QJsonDocument::fromJson(("[" + s + "]").toUtf8()).array().first().toString(); }
QString iso(const QDate& d) { return d.isValid() ? d.toString(Qt::ISODate) : QString(); }
Tipo tipoDe(const QString& s) { return s == u"ingreso" ? Tipo::Ingreso : Tipo::Gasto; }

// Lo que importa de la base, ordenado (para comparar la PC con el celular)
QJsonArray resumen(Cuentas& c)
{
    QStringList l;
    for (const Movimiento& m : c.movimientos())
        l << QStringLiteral("mov|%1|%2|%3|%4|%5|%6|%7|%8").arg(iso(m.fecha), m.categoria, textoTipo(m.tipo)).arg(m.monto)
                 .arg(m.descripcion, m.cuenta).arg(m.transferencia ? 1 : 0).arg(m.cuentaContraria);
    for (const Categoria& k : c.categorias())
        l << QStringLiteral("cat|%1|%2|%3|%4|%5").arg(k.nombre, textoTipo(k.tipo)).arg(k.color).arg(k.presupuesto).arg(k.movimientos);
    for (const CuentaDinero& k : c.cuentasDinero())
        l << QStringLiteral("cta|%1|%2|%3|%4|%5").arg(k.nombre).arg(k.saldoInicial).arg(k.principal ? 1 : 0).arg(k.movimientos).arg(k.saldo);
    for (const Recurrente& r : c.recurrentes())
        l << QStringLiteral("rec|%1|%2|%3|%4|%5|%6|%7|%8|%9").arg(r.categoria, textoTipo(r.tipo), r.cuenta).arg(r.monto).arg(r.descripcion)
                 .arg(r.dia).arg(iso(r.desde), iso(r.hasta)).arg(r.activo ? 1 : 0);
    l << QStringLiteral("saldo|%1").arg(c.saldoInicial());
    l.sort();
    QJsonArray a;
    for (const QString& x : l) a << x;
    return a;
}

// Totales, gráficos y listas tal como los arma la base, EN SU ORDEN
QJsonArray informe(Cuentas& c, const QDate& desde, const QDate& hasta, int anio, int mes)
{
    QStringList l;
    const TotalPeriodo t = c.totales(desde, hasta);
    l << QStringLiteral("tot|%1|%2").arg(t.ingresos).arg(t.gastos);
    l << QStringLiteral("saldo|%1|%2").arg(c.saldo(hasta.isValid() ? hasta : QDate(2100, 1, 1))).arg(c.saldoInicial());
    for (Tipo tipo : {Tipo::Ingreso, Tipo::Gasto})
        for (const TotalCategoria& k : c.totalesPorCategoria(desde, hasta, tipo))
            l << QStringLiteral("torta|%1|%2|%3|%4").arg(textoTipo(tipo), k.nombre).arg(k.color).arg(k.total);
    for (const TotalEtiqueta& e : c.totalesPorEtiqueta(desde, hasta))
        l << QStringLiteral("etq|%1|%2|%3|%4").arg(e.nombre).arg(e.ingresos).arg(e.gastos).arg(e.movimientos);
    const auto meses = c.totalesPorMes(anio);
    for (int i = 0; i < meses.size(); ++i) l << QStringLiteral("mes|%1|%2|%3").arg(i + 1).arg(meses[i].ingresos).arg(meses[i].gastos);
    for (const auto& a : c.totalesPorAnio()) l << QStringLiteral("anio|%1|%2|%3").arg(a.first).arg(a.second.ingresos).arg(a.second.gastos);
    for (const EstadoPresupuesto& p : c.presupuestos(anio, mes))
        l << QStringLiteral("pres|%1|%2|%3|%4|%5").arg(p.nombre).arg(p.color).arg(p.presupuesto).arg(p.gastado).arg(p.porcentaje());
    for (const CuentaDinero& k : c.cuentasDinero())
        l << QStringLiteral("cta|%1|%2|%3|%4").arg(k.nombre).arg(k.saldo).arg(k.movimientos).arg(k.principal ? 1 : 0);
    for (const Categoria& k : c.categorias()) l << QStringLiteral("orden|%1|%2").arg(textoTipo(k.tipo), k.nombre);
    l << QStringLiteral("inicial|%1|%2").arg(c.categoriaInicial(Tipo::Ingreso)).arg(c.categoriaInicial(Tipo::Gasto));
    l << QStringLiteral("fechas|%1|%2").arg(iso(c.primeraFecha()), iso(c.ultimaFecha()));
    for (const Movimiento& m : c.movimientos(desde, hasta))
        l << QStringLiteral("m|%1|%2|%3|%4|%5|%6|%7").arg(m.id).arg(iso(m.fecha), textoCategoria(m)).arg(m.monto).arg(m.descripcion, m.cuenta)
                 .arg(textoBusqueda(m));
    for (const Recurrente& r : c.recurrentes()) l << QStringLiteral("fijo|%1|%2|%3").arg(r.id).arg(r.categoria).arg(r.dia);
    QJsonArray a;
    for (const QString& x : l) a << x;
    return a;
}

void responder(const Resultado& r) { decir(r.ok ? QStringLiteral("OK %1").arg(r.id) : "NO " + r.error); }

void responderImportacion(const ResultadoImportacion& r, const LecturaCsv& l)
{
    decir(QStringLiteral("OK %1 %2 %3 %4 %5").arg(r.nuevos).arg(r.repetidos)
              .arg(textoJson(r.categoriasNuevas.join(u'|')), textoJson(r.cuentasNuevas.join(u'|')), textoJson(l.avisos.join(u'|'))));
}
}

int main(int argc, char* argv[])
{
    QCoreApplication app(argc, argv);
    const QString ruta = argc > 1 ? QString::fromLocal8Bit(argv[1]) : QStringLiteral(":memory:");
    Cuentas cuentas(ruta);
    if (!cuentas.abierta()) { decir("FALLO " + cuentas.errorApertura()); return 1; }
    cuentas.setNombreDispositivo(QStringLiteral("PC de prueba"));
    ServidorSinc servidor(cuentas);
    const bool conServidor = argc <= 2 || QString::fromLatin1(argv[2]) != QLatin1String("sin-servidor");
    if (conServidor) {
        if (!servidor.iniciar(0, false)) { decir("FALLO " + servidor.error()); return 1; }
        QObject::connect(&servidor, &ServidorSinc::emparejado, [](const QString& n) { decir("EMPAREJADO " + n); });
        QObject::connect(&servidor, &ServidorSinc::sincronizado, [](const QString&, int r, int e) {
            decir(QStringLiteral("SINCRONIZADO %1 %2").arg(r).arg(e));
        });
        QObject::connect(&servidor, &ServidorSinc::fallo, [](const QString& t) { decir("FALLO " + t); });
    }
    decir(QStringLiteral("PUERTO %1").arg(conServidor ? servidor.puerto() : 0));

    auto ejecutar = [&](const QString& linea) {
        const int esp = linea.indexOf(u' ');
        const QString c = esp < 0 ? linea : linea.left(esp);
        const QString resto = esp < 0 ? QString() : linea.mid(esp + 1);
        const QStringList p = resto.split(u' ');
        const QString trasPrimero = resto.mid(p.value(0).size() + 1);
        const QJsonObject o = QJsonDocument::fromJson(resto.toUtf8()).object();
        if (c == u"codigo") decir("CODIGO " + servidor.nuevoCodigo());
        else if (c == u"resumen") decir("RESUMEN " + json(resumen(cuentas)));
        else if (c == u"informe") {
            const QDate desde = QDate::fromString(p.value(0), Qt::ISODate), hasta = QDate::fromString(p.value(1), Qt::ISODate);
            decir("INFORME " + json(informe(cuentas, desde, hasta, p.value(2).toInt(), p.value(3).toInt())));
        } else if (c == u"cambios") decir("CAMBIOS " + json(cuentas.cambiosDesde(p.value(0).toLongLong())));
        else if (c == u"aplicar") {
            const ResultadoAplicar r = cuentas.aplicarCambios(QJsonDocument::fromJson(resto.toUtf8()).array());
            decir(r.ok ? QStringLiteral("OK %1 %2 %3 %4").arg(r.aplicadas).arg(r.ignoradas)
                             .arg(textoJson(r.aceptadas.join(u'|')), textoJson(r.ganadorasLocales.join(u'|')))
                       : "NO " + r.error);
        } else if (c == u"pares") decir(QStringLiteral("PARES %1").arg(cuentas.pares().size()));
        else if (c == u"olvidar") { for (const Par& x : cuentas.pares()) cuentas.eliminarPar(x.dispositivo); decir("OK"); }
        else if (c == u"dispositivo") decir("DISPOSITIVO " + cuentas.dispositivo());
        else if (c == u"secuencia") decir(QStringLiteral("SECUENCIA %1").arg(cuentas.secuencia()));
        else if (c == u"categoria") responder(cuentas.crearCategoria(trasPrimero, tipoDe(p.value(0))));
        else if (c == u"renombrarCat") responder(cuentas.renombrarCategoria(p.value(0).toLongLong(), trasPrimero));
        else if (c == u"color") responder(cuentas.cambiarColor(p.value(0).toLongLong(), p.value(1).toInt()));
        else if (c == u"eliminarCat") responder(cuentas.eliminarCategoria(p.value(0).toLongLong(), p.value(1).toLongLong()));
        else if (c == u"presupuesto") responder(cuentas.fijarPresupuesto(p.value(0).toLongLong(), p.value(1).toLongLong()));
        else if (c == u"idcat") {
            const auto k = cuentas.buscarCategoria(trasPrimero, tipoDe(p.value(0)));
            decir(QStringLiteral("OK %1").arg(k ? k->id : 0));
        } else if (c == u"idcuenta") {
            qint64 id = 0;
            for (const CuentaDinero& k : cuentas.cuentasDinero()) if (k.nombre == resto) id = k.id;
            decir(QStringLiteral("OK %1").arg(id));
        } else if (c == u"verCuenta") { cuentas.verCuenta(p.value(0).toLongLong()); decir("OK"); }
        else if (c == u"saldoInicial") { cuentas.fijarSaldoInicial(p.value(0).toLongLong()); decir("OK"); }
        else if (c == u"mov") {
            Movimiento m;
            m.id = o.value("id").toInteger();
            m.fecha = QDate::fromString(o.value("f").toString(), Qt::ISODate);
            m.categoriaId = o.value("cat").toInteger();
            m.monto = o.value("mo").toInteger();
            m.descripcion = o.value("d").toString();
            m.cuentaId = o.value("cu").toInteger();
            responder(m.id ? cuentas.actualizarMovimiento(m) : cuentas.crearMovimiento(m));
        } else if (c == u"eliminar") responder(cuentas.eliminarMovimiento(p.value(0).toLongLong()));
        else if (c == u"restaurar") responder(cuentas.restaurarMovimiento(p.value(0).toLongLong()));
        else if (c == u"transf") {
            Transferencia t;
            t.id = o.value("id").toInteger();
            t.fecha = QDate::fromString(o.value("f").toString(), Qt::ISODate);
            t.desde = o.value("de").toInteger();
            t.hasta = o.value("a").toInteger();
            t.monto = o.value("mo").toInteger();
            t.descripcion = o.value("d").toString();
            responder(cuentas.guardarTransferencia(t));
        } else if (c == u"cuenta") responder(cuentas.crearCuentaDinero(trasPrimero, p.value(0).toLongLong()));
        else if (c == u"renombrarCuenta") responder(cuentas.renombrarCuentaDinero(p.value(0).toLongLong(), trasPrimero));
        else if (c == u"saldoCuenta") responder(cuentas.fijarSaldoInicialCuenta(p.value(0).toLongLong(), p.value(1).toLongLong()));
        else if (c == u"eliminarCuenta") responder(cuentas.eliminarCuentaDinero(p.value(0).toLongLong(), p.value(1).toLongLong()));
        else if (c == u"fijo") {
            Recurrente r;
            r.id = o.value("id").toInteger();
            r.categoriaId = o.value("cat").toInteger();
            r.cuentaId = o.value("cu").toInteger();
            r.monto = o.value("mo").toInteger();
            r.descripcion = o.value("d").toString();
            r.dia = o.value("dia").toInt();
            r.desde = QDate::fromString(o.value("de").toString(), Qt::ISODate);
            r.hasta = QDate::fromString(o.value("ha").toString(), Qt::ISODate);
            r.activo = o.value("ac").toBool(true);
            responder(cuentas.guardarRecurrente(r));
        } else if (c == u"eliminarFijo") responder(cuentas.eliminarRecurrente(p.value(0).toLongLong()));
        else if (c == u"generar") decir(QStringLiteral("OK %1").arg(cuentas.generarRecurrentes(QDate::fromString(p.value(0), Qt::ISODate))));
        else if (c == u"importar" || c == u"previsualizar") {
            const LecturaCsv l = leerCsv(leerTextoJson(resto));
            if (!l.ok) decir("NO " + l.error);
            else responderImportacion(c == u"importar" ? cuentas.importar(l.filas) : cuentas.previsualizarImportacion(l.filas), l);
        } else if (c == u"csv") decir("CSV " + textoJson(movimientosACsv(cuentas.movimientos())));
        else if (c == u"salir") app.quit();
        else decir("NO orden desconocida: " + c);
    };
    std::thread lector([&] {
        std::string l;
        while (std::getline(std::cin, l)) {
            const QString linea = QString::fromStdString(l).trimmed();
            QMetaObject::invokeMethod(&app, [&ejecutar, linea] { ejecutar(linea); }, Qt::QueuedConnection);
        }
        QMetaObject::invokeMethod(&app, [&app] { app.quit(); }, Qt::QueuedConnection);
    });
    lector.detach();
    return app.exec();
}
