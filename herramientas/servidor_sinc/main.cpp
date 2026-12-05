// Servidor de sincronización de la PC con una base de juguete (la misma idea que comun-qt/tests/tst_sinc.cpp),
// manejado por la entrada estándar. Filas {"u": uuid, "v": valor, "t": fecha}; gana la más nueva.
//   salida: PUERTO n | CODIGO nnnnnn | VALOR v | PARES n | EMPAREJADO nombre | SINCRONIZADO r e | FALLO texto | OK
//   entrada: codigo | escribir u v t | valor u | pares | olvidar | salir
#include "sincronizacion_comun.h"

#include <QCoreApplication>
#include <QHash>
#include <QJsonObject>
#include <QTimer>
#include <cstdio>
#include <iostream>
#include <string>
#include <thread>

namespace {
class BaseJuguete : public BaseSinc
{
public:
    QString dispositivo() const override { return QStringLiteral("pc-de-prueba"); }
    QString nombreDispositivo() const override { return QStringLiteral("PC de prueba"); }
    qint64 secuencia() const override { return seq_; }
    QJsonArray cambiosDesde(qint64 desde) const override
    {
        QJsonArray a;
        for (auto it = filas_.cbegin(); it != filas_.cend(); ++it)
            if (seqFila_.value(it.key()) > desde) a << it.value();
        return a;
    }
    QJsonArray filasPorUuid(const QStringList &uuids) const override
    {
        QJsonArray a;
        for (const QString &u : uuids)
            if (filas_.contains(u)) a << filas_.value(u);
        return a;
    }
    ResultadoAplicar aplicarCambios(const QJsonArray &filas) override
    {
        ResultadoAplicar r;
        for (const QJsonValue &v : filas) {
            const QJsonObject o = v.toObject();
            const QString u = o.value(QLatin1String("u")).toString();
            if (u.isEmpty()) { ++r.ignoradas; continue; }
            if (filas_.contains(u) && filas_.value(u).value(QLatin1String("t")).toInteger() >= o.value(QLatin1String("t")).toInteger()) {
                if (filas_.value(u) != o) r.ganadorasLocales << u;
                continue;
            }
            filas_.insert(u, o);
            seqFila_.insert(u, ++seq_);
            r.aceptadas << u;
            ++r.aplicadas;
        }
        return r;
    }
    std::optional<Par> par(const QString &d) const override
    {
        if (!pares_.contains(d)) return std::nullopt;
        return pares_.value(d);
    }
    void guardarPar(const Par &p) override { pares_.insert(p.dispositivo, p); }

    void escribir(const QString &u, const QString &valor, qint64 t)
    {
        filas_.insert(u, QJsonObject{{"u", u}, {"v", valor}, {"t", t}});
        seqFila_.insert(u, ++seq_);
    }
    QString valor(const QString &u) const { return filas_.value(u).value(QLatin1String("v")).toString(); }
    QHash<QString, Par> pares_;

private:
    QHash<QString, QJsonObject> filas_;
    QHash<QString, qint64> seqFila_;
    qint64 seq_ = 0;
};

void decir(const QString &s)
{
    std::printf("%s\n", s.toUtf8().constData());
    std::fflush(stdout);
}
}

int main(int argc, char *argv[])
{
    QCoreApplication app(argc, argv);
    BaseJuguete base;
    const PerfilSinc perfil{QStringLiteral("Programa de prueba"), "PP", QStringLiteral("pp"), 0, 0};
    ServidorSincBase servidor(base, perfil);
    if (!servidor.iniciar(0, false)) { decir("FALLO " + servidor.error()); return 1; }
    QObject::connect(&servidor, &ServidorSincBase::emparejado, [](const QString &n) { decir("EMPAREJADO " + n); });
    QObject::connect(&servidor, &ServidorSincBase::sincronizado, [](const QString &, int r, int e) {
        decir(QStringLiteral("SINCRONIZADO %1 %2").arg(r).arg(e));
    });
    QObject::connect(&servidor, &ServidorSincBase::fallo, [](const QString &t) { decir("FALLO " + t); });
    decir(QStringLiteral("PUERTO %1").arg(servidor.puerto()));

    auto ejecutar = [&](const QString &linea) {
        const QStringList p = linea.split(u' ');
        const QString c = p.value(0);
        if (c == u"codigo") decir("CODIGO " + servidor.nuevoCodigo());
        else if (c == u"escribir") { base.escribir(p.value(1), p.value(2), p.value(3).toLongLong()); decir("OK"); }
        else if (c == u"valor") decir("VALOR " + base.valor(p.value(1)));
        else if (c == u"pares") decir(QStringLiteral("PARES %1").arg(base.pares_.size()));
        else if (c == u"olvidar") { base.pares_.clear(); decir("OK"); }
        else if (c == u"salir") app.quit();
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
